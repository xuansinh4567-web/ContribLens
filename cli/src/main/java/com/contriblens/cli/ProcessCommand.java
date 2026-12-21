package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.CommitReport;
import com.contriblens.core.identity.Aliases;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.GitHubClient;
import com.contriblens.forge.GitHubFetcher;
import com.contriblens.forge.RepoRef;
import com.contriblens.forge.Snapshot;
import com.contriblens.forge.Tokens;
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
import com.contriblens.process.policy.RuleType;
import com.contriblens.process.policy.RuleTypes;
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
            %s
            Bộ quy tắc mẫu: %s.
            """.formatted(GitHubArgs.USAGE, String.join(", ", Presets.NAMES));

    record Args(Path repo, Path out, Path policy, Path aliases, String branch, boolean mergeByName, Severity failOn,
                boolean points, boolean cache, boolean quiet, GitHubArgs github) {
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
            Outcome o = check(a.repo(), a.branch(), a.policy(), al, a.mergeByName(), points, a.github(),
                    a.quiet() ? null : err);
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
     * @param github nguồn dữ liệu GitHub; chỉ được dùng khi policy có quy tắc cần GitHub
     * @param progress nơi in tiến độ lấy dữ liệu GitHub, {@code null} để im lặng
     */
    static Outcome check(Path repo, String branch, Path policyFile, Aliases aliases, boolean mergeByName,
                         Supplier<Map<String, Double>> points, GitHubArgs github, PrintStream progress)
            throws IOException {
        PolicyTimeline external = null;
        if (policyFile != null) {
            if (!Files.isRegularFile(policyFile)) {
                throw new PolicyException("Không thấy file quy tắc " + policyFile);
            }
            external = PolicyTimeline.single(load(Files.readString(policyFile, StandardCharsets.UTF_8), policyFile.toString()));
        }
        try (RepoFacts facts = RepoFacts.load(repo, branch)) {
            List<String> notes = new ArrayList<>();
            PolicyTimeline timeline;
            if (external != null) {
                timeline = external;
            } else {
                PolicyHistory.Result h = PolicyHistory.read(facts, PolicyHistory.FILE);
                notes.addAll(h.notes());
                if (h.timeline().isPresent()) {
                    timeline = h.timeline().get();
                } else {
                    timeline = PolicyTimeline.single(load(Presets.text(Presets.DEFAULT).orElseThrow(), Presets.DEFAULT));
                    notes.add("Repo chưa có " + PolicyHistory.FILE + " hợp lệ: dùng bộ quy tắc mẫu " + Presets.DEFAULT
                            + " cho toàn bộ lịch sử.");
                }
            }
            boolean needsPoints = timeline.entries().stream().flatMap(e -> e.policy().rules().stream())
                    .map(RuleSpec::type).anyMatch("deadline-cramming"::equals);
            Map<String, Double> pts = needsPoints ? points.get() : null;
            boolean needsGitHub = timeline.entries().stream().flatMap(e -> e.policy().rules().stream())
                    .anyMatch(s -> RuleTypes.find(s.type()).map(RuleType::github).orElse(false));
            ForgeData forge = null;
            if (github.on() && !needsGitHub) {
                notes.add("Policy không có quy tắc cần GitHub nên không lấy dữ liệu GitHub.");
            } else if (github.on()) {
                List<String> branches = timeline.entries().stream().flatMap(e -> e.policy().protectedBranches().stream())
                        .distinct().toList();
                forge = forge(github, facts, branches, notes, progress);
            }
            ProcessReport report = new ProcessChecker().check(facts, timeline, aliases, mergeByName, pts, forge)
                    .withNotes(notes);
            return new Outcome(report, facts.webUrl().orElse(null), forge);
        }
    }

    /** Lấy dữ liệu GitHub theo tùy chọn: bản chụp, cache (ngoại tuyến) hoặc gọi API. */
    static ForgeData forge(GitHubArgs gh, RepoFacts facts, List<String> protectedBranches, List<String> notes,
                           PrintStream progress) throws IOException {
        if (gh.snapshot() != null) {
            if (!Files.isRegularFile(gh.snapshot())) {
                throw new PolicyException("Không thấy bản chụp " + gh.snapshot());
            }
            ForgeData d = Snapshot.read(gh.snapshot());
            notes.add("Dữ liệu GitHub của " + d.repo() + " đọc từ bản chụp " + gh.snapshot().getFileName()
                    + " (lấy lúc " + d.fetchedAt() + "): " + d.pulls().size() + " pull request, " + d.issues().size()
                    + " issue.");
            notes.addAll(d.notes());
            return d;
        }
        RepoRef ref = (gh.repo() != null ? RepoRef.parse(gh.repo()) : facts.webUrl().flatMap(RepoRef::parse))
                .orElseThrow(() -> new PolicyException("Không xác định được repo GitHub từ remote origin. "
                        + "Dùng --github-repo chủ/tên."));
        String token = Tokens.find(System.getenv(), gh.useGh()).orElse(null);
        if (token == null && !gh.offline()) {
            notes.add("Không có token GitHub (GITHUB_TOKEN, GH_TOKEN hoặc --use-gh): gọi API không xác thực, hạn mức "
                    + "60 lần mỗi giờ và không đọc được repo riêng tư.");
        }
        GitHubClient client = new GitHubClient(GitHubClient.Options.defaults(token,
                Path.of(System.getProperty("user.home"), ".contriblens", "github")).offline(gh.offline()));
        java.util.function.Consumer<String> report = progress == null ? null : new java.util.function.Consumer<>() {
            private long last;

            public void accept(String s) {
                long now = System.nanoTime();
                if (now - last > 2_000_000_000L) {
                    last = now;
                    progress.println("  GitHub: " + s);
                }
            }
        };
        ForgeData d = new GitHubFetcher(client, report).fetch(ref, protectedBranches);
        GitHubClient.Stats st = client.stats();
        notes.add("Dữ liệu GitHub của " + ref + ": " + d.pulls().size() + " pull request, " + d.issues().size() + " issue; "
                + (gh.offline() ? "đọc từ cache, không gọi mạng."
                : st.requests() + " lần gọi API, " + st.notModified() + " lần không đổi so với cache."));
        notes.add("Trạng thái CI là trạng thái hiện tại trên GitHub: chạy lại CI sau khi merge sẽ đổi kết quả của merge-on-red.");
        notes.addAll(d.notes());
        return d;
    }

    /** Điểm đóng góp của từng commit, trước khi chia cho đồng tác giả. */
    static Map<String, Double> points(AnalysisReport r) {
        Map<String, Double> out = new HashMap<>();
        for (CommitReport c : r.commits()) {
            out.put(c.sha(), c.contribution().total());
        }
        return out;
    }

    private static Policy load(String text, String where) {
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

    private static String pct(Double v) {
        return v == null ? "–" : String.format(Locale.ROOT, "%.0f%%", 100 * v);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    static int policy(List<String> list, PrintStream out, PrintStream err) {
        if (list.isEmpty() || !(list.get(0).equals("init") || list.get(0).equals("check"))) {
            err.println("Cần lệnh con: policy init hoặc policy check.");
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
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            int used = github.accept(args, i);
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
        return new Args(repo, out, policy, aliases, branch, mergeByName, failOn, points, cache, quiet, github.build());
    }

    private static String value(List<String> args, int i, String option) {
        if (i >= args.size() || args.get(i).startsWith("--")) {
            throw new IllegalArgumentException("Thiếu giá trị cho " + option);
        }
        return args.get(i);
    }
}
