package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.CommitReport;
import com.contriblens.core.identity.Aliases;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.Snapshot;
import com.contriblens.process.AiDecision;
import com.contriblens.process.AiEvaluator;
import com.contriblens.process.ExceptionRequest;
import com.contriblens.process.Finding;
import com.contriblens.process.PolicyHistory;
import com.contriblens.process.PolicyTimeline;
import com.contriblens.process.ProcessChecker;
import com.contriblens.process.ProcessJson;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.RepoFacts;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.PolicyLoader;
import com.contriblens.process.policy.Presets;
import com.contriblens.process.policy.RuleSpec;
import com.contriblens.process.policy.Severity;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Lệnh {@code process} và {@code policy}, và phần kiểm tra quy trình của {@code analyze --with-process}. */
final class ProcessCommand {

    static final String USAGE = """
            Cách dùng:
              contriblens process <thư mục repo> [tùy chọn]   kiểm tra quy trình làm việc theo policy
              contriblens policy init [--preset <tên>] [--out <file>] [--force]
                                                             tạo file .contriblens.yml từ bộ quy tắc mẫu
              contriblens policy check [--policy <file>]    kiểm tra file quy tắc
              contriblens policy compile <file quy ước> --allow-llm [--out <file>] [--model <tên>]
                                                             dùng AI dịch quy ước viết bằng lời thành bản nháp
              contriblens policy dry-run [<thư mục repo>] [--policy <bản nháp>]
                                                             xem mỗi quy tắc bắt được gì trên lịch sử thật
              contriblens policy approve --by "<tên>" [--draft <bản nháp>] [--effective-from <ngày>]
                                                             duyệt bản nháp thành .contriblens.yml phiên bản mới

            Tùy chọn của process:
              --policy <file>       dùng file quy tắc này cho toàn bộ lịch sử (mặc định: đọc các phiên bản
                                    .contriblens.yml trong lịch sử repo; chưa có thì dùng bộ mẫu do-an-sinh-vien)
              --branch <nhánh>      nhánh cần kiểm tra
              --out <thư mục>       nơi ghi process.json và process.html (mặc định: contriblens-report)
              --aliases <file>      file ghép danh tính, như lệnh analyze
              --no-name-merge       không tự gộp các danh tính trùng tên
              --fail-on <mức>       thoát với mã 3 nếu còn vi phạm chưa miễn từ mức này trở lên
                                    (info, minor, major, critical), dùng trong CI
              --no-points           không chạy phân tích đóng góp cho quy tắc deadline-cramming
                                    (khi đó quy tắc đo bằng số dòng có nghĩa)
              --no-cache            không dùng kết quả phân tích đã lưu
              --quiet               không in tiến độ
            %s%s
            Bộ quy tắc mẫu: %s.
            """.formatted(GitHubArgs.USAGE, LlmArgs.USAGE, String.join(", ", Presets.NAMES));

    record Args(Path repo, Path out, Path policy, Path aliases, String branch, boolean mergeByName, Severity failOn,
                boolean points, boolean cache, boolean quiet, GitHubArgs github, LlmArgs llm) {
    }

    /**
     * Kết quả kiểm tra kèm địa chỉ web của repo (để báo cáo dẫn link tới commit) và dữ liệu GitHub đã dùng
     * ({@code null} nếu không dùng).
     */
    record Outcome(ProcessReport report, String webUrl, ForgeData forge) {

        /** Ghi bản chụp dữ liệu GitHub cạnh báo cáo, nếu có. */
        Path writeSnapshot(Path dir) throws IOException {
            if (forge == null) {
                return null;
            }
            Path f = dir.resolve(Snapshot.FILE);
            Snapshot.write(forge, f);
            return f;
        }
    }

    private ProcessCommand() {
    }

    static int process(List<String> list, PrintStream out, PrintStream err) {
        Args a;
        Aliases aliases = Aliases.empty();
        try {
            a = parse(list);
            if (a.aliases() != null) {
                aliases = Aliases.parse(Files.readString(a.aliases(), StandardCharsets.UTF_8));
            }
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.println("Gõ contriblens process --help để xem cách dùng.");
            return 2;
        } catch (IOException e) {
            err.println("Không đọc được file alias: " + e.getMessage());
            return 2;
        }
        Aliases al = aliases;
        try {
            long start = System.nanoTime();
            out.println("Đang kiểm tra quy trình " + a.repo().toAbsolutePath().normalize() + " ...");
            Supplier<Map<String, Double>> points = !a.points() ? () -> null : () -> {
                out.println("Quy tắc deadline-cramming cần điểm đóng góp: đang phân tích đóng góp (không chạy git blame) ...");
                AnalysisOptions options = AnalysisOptions.defaults().withAliases(al).withMergeByName(a.mergeByName())
                        .withBranch(a.branch()).withBlame(false)
                        .withCacheDir(a.cache() ? Path.of(System.getProperty("user.home"), ".contriblens", "cache") : null)
                        .withProgress(a.quiet() ? null : new ConsoleProgress(err, System.console() != null));
                try {
                    return points(new Analyzer(options).analyze(a.repo()));
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            };
            Outcome o = check(a.repo(), a.branch(), a.policy(), al, a.mergeByName(), points, !a.github().on() ? null
                    : () -> a.github().load(a.repo(), err, a.quiet()), a.llm().evaluator(LlmArgs.CLAUDE, err));
            Files.createDirectories(a.out());
            Path snapshot = o.writeSnapshot(a.out());
            Path json = a.out().resolve("process.json");
            Path html = a.out().resolve("process.html");
            Files.writeString(json, ProcessJson.write(o.report()), StandardCharsets.UTF_8);
            Files.writeString(html, ProcessHtml.page(o.report(), a.repo().toAbsolutePath().normalize().getFileName().toString(),
                    o.webUrl()), StandardCharsets.UTF_8);
            print(o.report(), out);
            out.printf(Locale.ROOT, "%nXong sau %.1f giây.%n", (System.nanoTime() - start) / 1e9);
            out.println("  " + html.toAbsolutePath().normalize());
            out.println("  " + json.toAbsolutePath().normalize());
            if (snapshot != null) {
                out.println("  " + snapshot.toAbsolutePath().normalize());
            }
            if (a.failOn() != null && o.report().findings().stream()
                    .anyMatch(f -> !f.waived() && f.severity().ordinal() >= a.failOn().ordinal())) {
                err.println("Còn vi phạm chưa miễn từ mức " + a.failOn().id() + " trở lên.");
                return 3;
            }
            return 0;
        } catch (PolicyException e) {
            err.println(e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Kiểm tra lỗi: " + e.getMessage());
            return 1;
        }
    }

    /** Policy không đọc được: sai cách dùng, không phải lỗi khi chạy. */
    static final class PolicyException extends RuntimeException {
        PolicyException(String message) {
            super(message);
        }
    }

    /**
     * Kiểm tra quy trình của một repo.
     *
     * @param policyFile file quy tắc dùng cho toàn bộ lịch sử; {@code null} để đọc lịch sử {@code .contriblens.yml}
     * @param points điểm đóng góp theo commit, chỉ được gọi khi policy có quy tắc {@code deadline-cramming}
     * @param github nguồn dữ liệu GitHub, {@code null} khi không dùng; chỉ được gọi sau khi policy đã đọc xong
     * @param ai phần AI đánh giá, {@code null} khi người chạy không cho phép
     */
    static Outcome check(Path repo, String branch, Path policyFile, Aliases aliases, boolean mergeByName,
                         Supplier<Map<String, Double>> points, GitHubArgs.Source github, AiEvaluator ai)
            throws IOException {
        Rules external = policyFile == null ? null : rules(null, policyFile);
        try (RepoFacts facts = RepoFacts.load(repo, branch)) {
            Rules rules = external != null ? external : rules(facts, null);
            Map<String, Double> pts = rules.needsPoints() ? points.get() : null;
            ForgeData forge = github == null ? null : github.load();
            ProcessReport report = check(facts, rules, new ProcessChecker(ai), aliases, mergeByName, pts, forge);
            return new Outcome(report, facts.webUrl().orElse(null), forge);
        }
    }

    /** Các phiên bản quy tắc sẽ dùng, kèm ghi chú về cách tìm ra chúng. */
    record Rules(PolicyTimeline timeline, List<String> notes) {
        boolean needsPoints() {
            return timeline.entries().stream().flatMap(e -> e.policy().rules().stream()).map(RuleSpec::type)
                    .anyMatch("deadline-cramming"::equals);
        }
    }

    /** Đọc quy tắc từ {@code policyFile}, hoặc từ lịch sử {@code .contriblens.yml} của repo, hoặc bộ mẫu mặc định. */
    static Rules rules(RepoFacts facts, Path policyFile) throws IOException {
        if (policyFile != null) {
            if (!Files.isRegularFile(policyFile)) {
                throw new PolicyException("Không thấy file quy tắc " + policyFile);
            }
            return new Rules(PolicyTimeline.single(load(Files.readString(policyFile, StandardCharsets.UTF_8), policyFile.toString())),
                    List.of());
        }
        PolicyHistory.Result h = PolicyHistory.read(facts, PolicyHistory.FILE);
        List<String> notes = new ArrayList<>(h.notes());
        if (h.timeline().isPresent()) {
            return new Rules(h.timeline().get(), notes);
        }
        notes.add("Repo chưa có " + PolicyHistory.FILE + " hợp lệ: dùng bộ quy tắc mẫu " + Presets.DEFAULT
                + " cho toàn bộ lịch sử.");
        return new Rules(PolicyTimeline.single(load(Presets.text(Presets.DEFAULT).orElseThrow(), Presets.DEFAULT)), notes);
    }

    static ProcessReport check(RepoFacts facts, Rules rules, ProcessChecker checker, Aliases aliases, boolean mergeByName,
                               Map<String, Double> points, ForgeData forge) {
        List<String> notes = new ArrayList<>(rules.notes());
        if (forge != null) {
            notes.addAll(GitHubArgs.describe(forge));
        }
        List<AiDecision> decisions = List.of();
        String saved = facts.readAt(facts.head(), AiDecision.FILE).orElse(null);
        if (saved != null) {
            try {
                decisions = AiDecision.parse(saved);
            } catch (com.fasterxml.jackson.core.JsonProcessingException | java.time.DateTimeException e) {
                notes.add(AiDecision.FILE + " không đọc được, bỏ qua các quyết định về kết quả AI: " + e.getMessage());
            }
        }
        return checker.withDecisions(decisions).check(facts, rules.timeline(), aliases, mergeByName, points, forge).withNotes(notes);
    }

    /** Điểm đóng góp của từng commit, trước khi chia cho đồng tác giả. */
    static Map<String, Double> points(AnalysisReport r) {
        Map<String, Double> out = new HashMap<>();
        for (CommitReport c : r.commits()) {
            out.put(c.sha(), c.contribution().total());
        }
        return out;
    }

    static Policy load(String text, String where) {
        PolicyLoader.Result r = PolicyLoader.load(text);
        if (!r.ok()) {
            throw new PolicyException("File quy tắc " + where + " không hợp lệ:\n  " + String.join("\n  ", r.problems()));
        }
        return r.policy();
    }

    static void print(ProcessReport r, PrintStream out) {
        ProcessReport.PolicyVersion latest = r.policies().get(r.policies().size() - 1);
        out.println("Nhánh " + r.branch() + " (commit " + r.fingerprint().head().substring(0, 7) + "), policy \""
                + latest.name() + "\" phiên bản " + latest.version()
                + (r.policies().size() > 1 ? " (" + r.policies().size() + " phiên bản trong lịch sử)" : "") + ".");
        r.notes().forEach(n -> out.println("* " + n));
        Map<String, String> names = new HashMap<>();
        r.members().forEach(m -> names.put(m.id(), m.name()));
        if (!r.aiReviews().isEmpty()) {
            long open = r.aiReviews().stream().filter(x -> "fail".equals(x.verdict()) && x.decision() == null).count();
            long fail = r.aiReviews().stream().filter(x -> "fail".equals(x.verdict())).count();
            out.println("* AI đánh giá " + r.aiReviews().size() + " mục, cho là chưa đạt " + fail
                    + ", trong đó " + open + " chờ người xác nhận. Mục chưa xác nhận không tính vào bảng dưới.");
        }
        long requests = r.exceptions().stream().filter(x -> x.status() == ExceptionRequest.Status.PENDING).count();
        if (requests > 0) {
            out.println("* " + requests + " đề nghị miễn trừ (Process-Exception) chờ duyệt, xem process.html.");
        }
        List<Finding> critical = r.findings().stream().filter(f -> !f.waived() && f.severity() == Severity.CRITICAL).toList();
        if (!critical.isEmpty()) {
            out.println();
            out.println("! " + critical.size() + " vi phạm nghiêm trọng chưa được miễn:");
            for (Finding f : critical) {
                out.println("  - " + names.getOrDefault(f.memberId(), f.memberId()) + ": " + f.message()
                        + (f.subject().kind() == com.contriblens.process.Subject.Kind.COMMIT
                        ? " (commit " + f.subject().id().substring(0, 7) + ")" : ""));
            }
        }
        out.println();
        out.printf(Locale.ROOT, "%-24s %-13s %8s %8s %7s %9s%n", "Quy tắc", "Mức", "Lần xét", "Vi phạm", "Miễn", "Tuân thủ");
        for (ProcessReport.RuleCompliance c : r.ruleCompliance()) {
            out.printf(Locale.ROOT, "%-24s %-13s %8d %8d %7d %9s%n", truncate(c.ruleId(), 24), c.severity().label,
                    c.opportunities(), c.findings(), c.waived(), pct(c.compliance()));
        }
        out.println();
        out.printf(Locale.ROOT, "%-24s %8s %8s %12s%n", "Thành viên", "Lần xét", "Vi phạm", "Tổng (t.khảo)");
        for (ProcessReport.MemberCompliance m : r.memberCompliance()) {
            out.printf(Locale.ROOT, "%-24s %8d %8d %12s%s%n", truncate(names.getOrDefault(m.memberId(), m.memberId()), 24),
                    m.opportunities(), m.findings(), pct(m.compliance()),
                    m.critical() > 0 ? "  ! " + m.critical() + " nghiêm trọng" : "");
        }
        out.println("(Tỉ lệ tổng của từng người chỉ để tham khảo: xem bảng theo quy tắc và bằng chứng trong process.html.)");
    }

    static String pct(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, "%.0f%%", 100 * v);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    static int policy(List<String> list, PrintStream out, PrintStream err) {
        if (!list.isEmpty() && PolicyCommand.NAMES.contains(list.get(0))) {
            return PolicyCommand.run(list, out, err, LlmArgs.CLAUDE);
        }
        if (list.isEmpty() || !(list.get(0).equals("init") || list.get(0).equals("check"))) {
            err.println("Cần lệnh con: policy init, check, compile, dry-run hoặc approve.");
            err.print(USAGE);
            return 2;
        }
        String preset = Presets.DEFAULT;
        Path file = null;
        boolean force = false;
        for (int i = 1; i < list.size(); i++) {
            String a = list.get(i);
            switch (a) {
                case "--preset" -> preset = value(list, ++i, a);
                case "--out", "--policy" -> file = Path.of(value(list, ++i, a));
                case "--force" -> force = true;
                default -> {
                    err.println("Tùy chọn không hợp lệ: " + a);
                    return 2;
                }
            }
        }
        Path target = file != null ? file : Path.of(PolicyHistory.FILE);
        try {
            if (list.get(0).equals("init")) {
                String text = Presets.text(preset).orElse(null);
                if (text == null) {
                    err.println("Không có bộ quy tắc mẫu " + preset + ". Có: " + String.join(", ", Presets.NAMES) + ".");
                    return 2;
                }
                if (Files.exists(target) && !force) {
                    err.println(target + " đã có. Thêm --force để ghi đè.");
                    return 2;
                }
                Files.writeString(target, text, StandardCharsets.UTF_8);
                out.println("Đã tạo " + target.toAbsolutePath().normalize() + " từ bộ quy tắc mẫu " + preset
                        + ". Sửa theo quy ước của nhóm rồi commit vào repo; mỗi lần đổi là một phiên bản mới.");
                return 0;
            }
            if (!Files.exists(target)) {
                err.println("Không thấy " + target + ". Tạo bằng: contriblens policy init");
                return 2;
            }
            PolicyLoader.Result r = PolicyLoader.load(Files.readString(target, StandardCharsets.UTF_8));
            if (!r.ok()) {
                err.println(target + " không hợp lệ:");
                r.problems().forEach(p -> err.println("  - " + p));
                return 1;
            }
            Policy p = r.policy();
            out.println(target + " hợp lệ: \"" + p.name() + "\" phiên bản " + p.version() + ", " + p.rules().size()
                    + " quy tắc, " + p.waivers().size() + " miễn trừ.");
            for (RuleSpec s : p.rules()) {
                out.printf(Locale.ROOT, "  %-24s %-24s %s%n", s.id(), s.type(), s.severity().label);
            }
            return 0;
        } catch (IOException e) {
            err.println("Lỗi đọc/ghi " + target + ": " + e.getMessage());
            return 1;
        }
    }

    static Args parse(List<String> args) {
        Path repo = null;
        Path out = Path.of("contriblens-report");
        Path policy = null;
        Path aliases = null;
        String branch = null;
        boolean mergeByName = true;
        Severity failOn = null;
        boolean points = true;
        boolean cache = true;
        boolean quiet = false;
        GitHubArgs.Builder github = new GitHubArgs.Builder();
        LlmArgs.Builder llm = new LlmArgs.Builder();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            int used = Math.max(github.accept(args, i), llm.accept(args, i));
            if (used >= 0) {
                i = used;
                continue;
            }
            switch (a) {
                case "--out" -> out = Path.of(value(args, ++i, a));
                case "--policy" -> policy = Path.of(value(args, ++i, a));
                case "--aliases" -> aliases = Path.of(value(args, ++i, a));
                case "--branch" -> branch = value(args, ++i, a);
                case "--no-name-merge" -> mergeByName = false;
                case "--fail-on" -> {
                    String v = value(args, ++i, a);
                    failOn = Severity.parse(v).orElseThrow(() -> new IllegalArgumentException(
                            "--fail-on cần một trong info, minor, major, critical, nhận được: " + v));
                }
                case "--no-points" -> points = false;
                case "--no-cache" -> cache = false;
                case "--quiet" -> quiet = true;
                default -> {
                    if (a.startsWith("-")) {
                        throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + a);
                    }
                    if (repo != null) {
                        throw new IllegalArgumentException("Chỉ kiểm tra một repo mỗi lần, thừa: " + a);
                    }
                    repo = Path.of(a);
                }
            }
        }
        if (repo == null) {
            throw new IllegalArgumentException("Thiếu thư mục repo cần kiểm tra");
        }
        return new Args(repo, out, policy, aliases, branch, mergeByName, failOn, points, cache, quiet, github.build(), llm.build());
    }

    static String value(List<String> args, int i, String option) {
        if (i >= args.size() || args.get(i).startsWith("--")) {
            throw new IllegalArgumentException("Thiếu giá trị cho " + option);
        }
        return args.get(i);
    }
}
