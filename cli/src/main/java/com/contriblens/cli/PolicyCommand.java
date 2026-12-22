package com.contriblens.cli;

import com.contriblens.core.identity.Aliases;
import com.contriblens.llm.DraftWriter;
import com.contriblens.llm.LimitedLlm;
import com.contriblens.llm.Llm;
import com.contriblens.llm.PolicyCompiler;
import com.contriblens.llm.Prices;
import com.contriblens.process.Finding;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.PolicyLoader;
import com.contriblens.process.policy.RuleSpec;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Các lệnh {@code policy compile}, {@code dry-run} và {@code approve}: từ quy ước viết bằng lời tới bộ quy tắc có hiệu lực. */
final class PolicyCommand {

    static final List<String> NAMES = List.of("compile", "dry-run", "approve");
    static final String DRAFT = ".contriblens.draft.yml";

    private PolicyCommand() {
    }

    static int run(List<String> list, PrintStream out, PrintStream err, Function<String, Llm> models) {
        List<String> args = list.subList(1, list.size());
        try {
            return switch (list.get(0)) {
                case "compile" -> compile(args, out, err, models);
                case "dry-run" -> dryRun(args, out, err);
                default -> approve(args, out, err);
            };
        } catch (IllegalArgumentException | ProcessCommand.PolicyException e) {
            err.println(e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Lỗi: " + e.getMessage());
            return 1;
        }
    }

    // ---- compile ----

    private static int compile(List<String> args, PrintStream out, PrintStream err, Function<String, Llm> models)
            throws IOException {
        Path file = null;
        Path target = Path.of(DRAFT);
        Path answer = null;
        String model = Policy.DEFAULT_MODEL;
        String name = null;
        boolean print = false;
        boolean force = false;
        LlmArgs.Builder llm = new LlmArgs.Builder();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            int used = llm.accept(args, i);
            if (used >= 0) {
                i = used;
                continue;
            }
            switch (a) {
                case "--out" -> target = Path.of(ProcessCommand.value(args, ++i, a));
                case "--model" -> model = ProcessCommand.value(args, ++i, a);
                case "--name" -> name = ProcessCommand.value(args, ++i, a);
                case "--answer" -> answer = Path.of(ProcessCommand.value(args, ++i, a));
                case "--print-prompt" -> print = true;
                case "--force" -> force = true;
                default -> file = positional(a, file);
            }
        }
        if (file == null || !Files.isRegularFile(file)) {
            throw new IllegalArgumentException(file == null ? "Thiếu file quy ước cần dịch." : "Không thấy file quy ước " + file);
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (text.isBlank() || text.length() > 60_000) {
            throw new IllegalArgumentException("File quy ước phải có nội dung và không quá 60.000 ký tự.");
        }
        Llm.Question q = PolicyCompiler.question(text);
        if (print) {
            out.println(q.system());
            out.println("Chỉ trả lời bằng một object JSON đúng schema sau:");
            out.println(q.schema().toPrettyString());
            out.println();
            out.println(q.user());
            return 0;
        }
        if (Files.exists(target) && !force) {
            throw new IllegalArgumentException(target + " đã có. Thêm --force để ghi đè.");
        }
        JsonNode json;
        if (answer != null) {
            json = PolicyCompiler.parseAnswer(Files.readString(answer, StandardCharsets.UTF_8));
        } else {
            LlmArgs allowed = llm.build();
            if (!allowed.allow()) {
                err.println("Lệnh này gửi nội dung " + file + " cho Claude API (" + model + ") và tính phí vào tài khoản của bạn. "
                        + "Không gửi gì khác từ repo.");
                err.println("Đồng ý thì chạy lại với --allow-llm. Không muốn gọi API: --print-prompt để in câu hỏi, dán vào "
                        + "công cụ AI khác rồi đưa câu trả lời vào bằng --answer <file>.");
                return 2;
            }
            LimitedLlm limited = allowed.limited(models, model);
            Llm client = LlmArgs.cached(limited);
            if (!client.cached(q)) {
                err.println("  AI: gửi " + file.getFileName() + " cho " + model + Prices.of(model).map(p -> String.format(Locale.ROOT,
                        ", tốn nhiều nhất khoảng %.2f USD", p.atMost(q))).orElse(""));
            }
            Llm.Answer a = client.ask(q);
            LlmArgs.report(limited, err);
            if (!a.ok()) {
                err.println("Không dịch được: " + a.detail() + ".");
                return 1;
            }
            json = a.json();
        }
        PolicyCompiler.Compiled c = PolicyCompiler.check(text, json);
        String yaml = DraftWriter.write(c, name != null ? name : "Quy ước nhóm", relative(target, file), text);
        Files.writeString(target, yaml, StandardCharsets.UTF_8);
        summary(c, target, yaml, out);
        return 0;
    }

    private static void summary(PolicyCompiler.Compiled c, Path target, String yaml, PrintStream out) {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (PolicyCompiler.Item i : c.items()) {
            n.merge(!i.usable() ? "bị loại vì không qua kiểm tra" : switch (i.mapping()) {
                case RULE -> "quy tắc máy kiểm tra";
                case LLM_JUDGE -> "quy tắc cần AI đọc hiểu";
                case MANUAL -> "điều người phải tự kiểm tra";
                case NOT_A_RULE -> "câu không phải quy tắc";
            }, 1, Integer::sum);
        }
        out.println("Đã ghi bản nháp " + target.toAbsolutePath().normalize());
        n.forEach((k, v) -> out.println("  " + v + " " + k));
        c.items().stream().filter(i -> !i.usable()).forEach(i -> out.println("  - loại " + i.type() + ": " + String.join("; ", i.problems())));
        if (!c.unmapped().isEmpty()) {
            out.println("  " + c.unmapped().size() + " câu AI bỏ sót:");
            c.unmapped().forEach(s -> out.println("  - " + s));
        }
        PolicyLoader.Result r = PolicyLoader.load(yaml);
        if (!r.ok()) {
            out.println("Bản nháp chưa dùng được, cần sửa: " + String.join("; ", r.problems()));
        }
        out.println("Tiếp theo: đọc bản nháp, rồi contriblens policy dry-run --policy " + target);
    }

    /** Đường dẫn file quy ước so với thư mục chứa bản nháp; ngoài thư mục đó thì chỉ lấy tên, để không ghi đường dẫn máy cá nhân. */
    private static String relative(Path target, Path file) {
        Path dir = target.toAbsolutePath().normalize().getParent();
        Path f = file.toAbsolutePath().normalize();
        return f.startsWith(dir) ? dir.relativize(f).toString().replace('\\', '/') : f.getFileName().toString();
    }

    // ---- dry-run ----

    private static int dryRun(List<String> args, PrintStream out, PrintStream err) throws IOException {
        Path repo = null;
        Path policy = Path.of(DRAFT);
        Path aliases = null;
        String branch = null;
        GitHubArgs.Builder gh = new GitHubArgs.Builder();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            int used = gh.accept(args, i);
            if (used >= 0) {
                i = used;
                continue;
            }
            switch (a) {
                case "--policy", "--draft" -> policy = Path.of(ProcessCommand.value(args, ++i, a));
                case "--aliases" -> aliases = Path.of(ProcessCommand.value(args, ++i, a));
                case "--branch" -> branch = ProcessCommand.value(args, ++i, a);
                default -> repo = positional(a, repo);
            }
        }
        Path dir = repo == null ? Path.of(".") : repo;
        GitHubArgs github = gh.build();
        Aliases al = aliases == null ? Aliases.empty() : Aliases.parse(Files.readString(aliases, StandardCharsets.UTF_8));
        ProcessReport r = ProcessCommand.check(dir, branch, policy, al, true, () -> null,
                !github.on() ? null : () -> github.load(dir, err, false), null).report();
        out.println("Chạy thử " + policy + " trên nhánh " + r.branch() + ". Chưa có gì được áp dụng.");
        for (ProcessReport.RuleCompliance c : r.ruleCompliance()) {
            out.println();
            out.println(c.ruleId() + ": " + c.findings() + "/" + c.opportunities() + " lần xét vi phạm" + warning(c));
            r.findings().stream().filter(f -> f.ruleId().equals(c.ruleId())).limit(3)
                    .forEach(f -> out.println("    " + example(f)));
        }
        out.println();
        r.notes().forEach(n -> out.println("* " + n));
        r.manualChecks().forEach(m -> out.println("* Người phải tự kiểm tra: " + m));
        return 0;
    }

    private static String example(Finding f) {
        String id = f.subject().id();
        String where = switch (f.subject().kind()) {
            case COMMIT -> "commit " + id.substring(0, Math.min(7, id.length()));
            case PULL_REQUEST, ISSUE -> "#" + id;
            case BRANCH, MEMBER -> id;
        };
        String subject = f.evidence().get("subject");
        return f.message() + " (" + where + (subject == null ? "" : ": " + subject) + ")";
    }

    /** Dấu hiệu quy tắc bị dịch sai hoặc quá chặt. */
    private static String warning(ProcessReport.RuleCompliance c) {
        if (c.opportunities() == 0) {
            return "  <- lịch sử này không có gì để xét, chưa kiểm chứng được quy tắc";
        }
        return c.findings() * 2 > c.opportunities() ? "  <- hơn một nửa vi phạm: quy tắc có thể quá chặt hoặc dịch sai" : "";
    }

    // ---- approve ----

    private static int approve(List<String> args, PrintStream out, PrintStream err) throws IOException {
        Path draft = Path.of(DRAFT);
        Path target = null;
        String from = LocalDate.now(ZoneId.of(PolicyLoader.DEFAULT_TIMEZONE)).toString();
        List<String> by = new ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            switch (a) {
                case "--draft", "--policy" -> draft = Path.of(ProcessCommand.value(args, ++i, a));
                case "--out" -> target = Path.of(ProcessCommand.value(args, ++i, a));
                case "--by" -> by.add(ProcessCommand.value(args, ++i, a));
                case "--effective-from" -> from = ProcessCommand.value(args, ++i, a);
                default -> throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + a);
            }
        }
        if (by.isEmpty()) {
            throw new IllegalArgumentException("Cần --by \"Tên người duyệt\". Nhiều người duyệt thì lặp lại --by.");
        }
        if (!Files.isRegularFile(draft)) {
            throw new IllegalArgumentException("Không thấy bản nháp " + draft);
        }
        Path dir = draft.toAbsolutePath().normalize().getParent();
        target = target != null ? target : dir.resolve(PolicyLoader.FILE);
        if (target.toAbsolutePath().normalize().equals(draft.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Bản nháp và file đích phải khác nhau.");
        }
        String text = Files.readString(draft, StandardCharsets.UTF_8);
        Policy p = ProcessCommand.load(text, draft.toString());
        if (p.source() != null && p.sourceSha256() != null) {
            Path source = dir.resolve(p.source());
            if (!Files.isRegularFile(source)) {
                err.println("! Không thấy " + p.source() + " nên không kiểm tra được quy ước gốc có đổi sau khi dịch không.");
            } else if (!PolicyLoader.sha256(Files.readString(source, StandardCharsets.UTF_8)).equalsIgnoreCase(p.sourceSha256())) {
                throw new ProcessCommand.PolicyException(p.source() + " đã đổi sau khi tạo bản nháp. Dịch lại trước khi duyệt.");
            }
        }
        Policy old = Files.isRegularFile(target) ? ProcessCommand.load(Files.readString(target, StandardCharsets.UTF_8),
                target.toString()) : null;
        int version = old == null ? p.version() : old.version() + 1;
        String approved = stamp(text, version, by, from);
        Policy now = ProcessCommand.load(approved, "sau khi duyệt");
        if (now.version() != version || !now.approvedBy().equals(by) || !now.rules().equals(p.rules())) {
            throw new ProcessCommand.PolicyException("Khối policy của bản nháp có định dạng lạ. Tự sửa version, approved_by, "
                    + "effective_from rồi lưu thành " + target + ".");
        }
        diff(old, now, out);
        Files.writeString(target, approved, StandardCharsets.UTF_8);
        out.println("Đã duyệt: " + target.toAbsolutePath().normalize() + " phiên bản " + version + ", người duyệt "
                + String.join(", ", by) + ", hiệu lực từ " + from + ".");
        out.println("Commit file này vào repo để có hiệu lực. " + (old == null ? "Commit trước ngày hiệu lực không bị xét."
                : "Commit cũ vẫn được xét theo phiên bản cũ."));
        return 0;
    }

    /** Ghi số phiên bản, người duyệt và ngày hiệu lực vào khối {@code policy}, bỏ phần hướng dẫn của bản nháp. */
    static String stamp(String draft, int version, List<String> by, String from) {
        StringBuilder y = new StringBuilder();
        boolean inPolicy = false;
        boolean started = false;
        for (String line : draft.split("\\R", -1)) {
            if (!started && (line.startsWith("#") || line.isBlank())) {
                continue;
            }
            started = true;
            if (line.strip().startsWith("# CẦN XEM KỸ")) {
                continue; // người duyệt đã xem
            }
            if (!line.isBlank() && !line.startsWith(" ") && !line.startsWith("#")) {
                inPolicy = line.strip().equals("policy:");
                y.append(line).append('\n');
                if (inPolicy) {
                    y.append("  version: ").append(version).append("\n  effective_from: ").append(quote(from))
                            .append("\n  approved_by: ").append(quote(by)).append('\n');
                }
                continue;
            }
            if (!(inPolicy && line.matches("  (version|effective_from|approved_by):.*"))) {
                y.append(line).append('\n');
            }
        }
        return y.toString().stripTrailing() + "\n";
    }

    private static void diff(Policy old, Policy now, PrintStream out) {
        if (old == null) {
            out.println("Phiên bản đầu tiên, " + now.rules().size() + " quy tắc:");
            now.rules().forEach(r -> out.println("  + " + describe(r)));
            return;
        }
        out.println("So với phiên bản " + old.version() + ":");
        Map<String, RuleSpec> before = new LinkedHashMap<>();
        old.rules().forEach(r -> before.put(r.id(), r));
        int changes = 0;
        for (RuleSpec r : now.rules()) {
            RuleSpec b = before.remove(r.id());
            if (b == null) {
                out.println("  + " + describe(r));
                changes++;
            } else if (!b.equals(r)) {
                out.println("  ~ " + describe(b));
                out.println("    thành " + describe(r));
                changes++;
            }
        }
        for (RuleSpec b : before.values()) {
            out.println("  - " + describe(b));
            changes++;
        }
        if (!old.protectedBranches().equals(now.protectedBranches())) {
            out.println("  ~ nhánh được bảo vệ: " + old.protectedBranches() + " thành " + now.protectedBranches());
            changes++;
        }
        if (!old.llm().equals(now.llm())) {
            out.println("  ~ AI đánh giá: " + (now.llm().enabled() ? "bật, model " + now.llm().model() : "tắt"));
            changes++;
        }
        long lost = old.waivers().stream().filter(w -> !now.waivers().contains(w)).count();
        if (lost > 0) {
            out.println("  ! " + lost + " miễn trừ của phiên bản cũ không có trong bản mới. Còn dùng thì chép khối waivers sang.");
            changes++;
        }
        if (changes == 0) {
            out.println("  không có thay đổi về quy tắc");
        }
    }

    private static String describe(RuleSpec r) {
        return r.id() + " (" + r.type() + ", " + r.severity().id() + ") " + new TreeMap<>(r.params());
    }

    private static Path positional(String a, Path current) {
        if (a.startsWith("-")) {
            throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + a);
        }
        if (current != null) {
            throw new IllegalArgumentException("Thừa tham số: " + a);
        }
        return Path.of(a);
    }

    private static String quote(Object v) {
        try {
            return new ObjectMapper().writeValueAsString(v);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
