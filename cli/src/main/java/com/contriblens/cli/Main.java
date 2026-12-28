package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.MemberSummary;
import com.contriblens.core.identity.Aliases;
import com.contriblens.forge.ForgeData;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Điểm vào dòng lệnh. */
public final class Main {

    static final String VERSION = "1.0.0";
    /** Số thành viên in ra console; báo cáo HTML luôn có đủ. */
    static final int CONSOLE_ROWS = 20;

    private Main() {
    }

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        System.exit(run(args, out, err));
    }

    /** Chạy lệnh và trả về mã thoát: 0 thành công, 1 lỗi khi phân tích, 2 sai cách dùng. */
    static int run(String[] args, PrintStream out, PrintStream err) {
        List<String> list = Arrays.asList(args);
        if (list.isEmpty() || (list.contains("-h") || list.contains("--help")) && !List.of("process", "policy", "ai", "weekly", "demo").contains(list.get(0))) {
            out.print(CliArgs.USAGE);
            return list.isEmpty() ? 2 : 0;
        }
        if (list.contains("--version")) {
            out.println("contriblens " + VERSION + " (thuật toán " + AnalysisReport.ALGORITHM_VERSION + ")");
            return 0;
        }
        if (list.contains("-h") || list.contains("--help")) {
            out.print(switch (list.get(0)) {
                case "ai" -> AiCommand.USAGE;
                case "weekly" -> WeeklyCommand.USAGE;
                case "demo" -> DemoCommand.USAGE;
                default -> ProcessCommand.USAGE;
            });
            return 0;
        }
        if (list.get(0).equals("demo")) {
            return DemoCommand.run(list.subList(1, list.size()), out, err);
        }
        if (list.get(0).equals("weekly")) {
            return WeeklyCommand.run(list.subList(1, list.size()), out, err);
        }
        if (list.get(0).equals("ai")) {
            return AiCommand.run(list.subList(1, list.size()), out, err);
        }
        if (list.get(0).equals("process")) {
            return ProcessCommand.process(list.subList(1, list.size()), out, err);
        }
        if (list.get(0).equals("policy")) {
            return ProcessCommand.policy(list.subList(1, list.size()), out, err);
        }
        if (!list.get(0).equals("analyze")) {
            err.println("Lệnh không hợp lệ: " + list.get(0) + ". Có các lệnh analyze, process, policy, ai, weekly, demo.");
            err.print(CliArgs.USAGE);
            return 2;
        }

        CliArgs a;
        Aliases aliases = Aliases.empty();
        try {
            a = CliArgs.parse(list.subList(1, list.size()));
            if (a.aliases() != null) {
                aliases = Aliases.parse(Files.readString(a.aliases(), StandardCharsets.UTF_8));
            }
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.println("Gõ contriblens --help để xem cách dùng.");
            return 2;
        } catch (IOException e) {
            err.println("Không đọc được file alias: " + e.getMessage());
            return 2;
        }

        AnalysisOptions options = AnalysisOptions.defaults()
                .withAliases(aliases)
                .withIgnoreGlobs(a.ignore())
                .withWindow(a.since(), a.until())
                .withRefactorings(a.refactorings())
                .withBlame(a.blame())
                .withMergeByName(a.mergeByName())
                .withBranch(a.branch())
                .withCacheDir(a.cache() ? Path.of(System.getProperty("user.home"), ".contriblens", "cache") : null)
                .withProgress(a.quiet() ? null : new ConsoleProgress(err, System.console() != null));
        try {
            long start = System.nanoTime();
            out.println("Đang phân tích " + a.repo().toAbsolutePath().normalize() + " ...");
            ForgeData forge = a.github().on() ? a.github().load(a.repo(), err, a.quiet()) : null;
            AnalysisReport report = new Analyzer(forge == null ? options
                    : options.withSquashMerges(GitHubArgs.squashMerges(forge))).analyze(a.repo());
            List<MemberSummary> summary = MemberSummary.of(report);
            ProcessCommand.Outcome process = null;
            if (a.withProcess()) {
                out.println("Đang kiểm tra quy trình ...");
                process = ProcessCommand.check(a.repo(), a.branch(), a.policy(), aliases, a.mergeByName(),
                        () -> ProcessCommand.points(report), forge == null ? null : () -> forge,
                        a.llm().evaluator(LlmArgs.CLAUDE, err));
            }

            Files.createDirectories(a.out());
            Path json = a.out().resolve("report.json");
            Path html = a.out().resolve("report.html");
            JsonReport.write(report, summary, process == null ? null : process.report(), json);
            Files.writeString(html, HtmlReport.render(report, summary, process), StandardCharsets.UTF_8);
            Path snapshot = process == null ? null : process.writeSnapshot(a.out());

            out.println("Nhánh " + report.branch() + " (commit " + report.head().substring(0, 7) + ").");
            for (String note : report.notes()) {
                if (note.startsWith("Thư mục làm việc đang ở nhánh")) {
                    out.println("! " + note);
                }
            }
            printSummary(report, summary, out);
            if (process != null) {
                out.println();
                ProcessCommand.print(process.report(), out);
            }
            out.printf(Locale.ROOT, "%nXong sau %.1f giây.%n", (System.nanoTime() - start) / 1e9);
            out.println("  " + html.toAbsolutePath().normalize());
            out.println("  " + json.toAbsolutePath().normalize());
            if (snapshot != null) {
                out.println("  " + snapshot.toAbsolutePath().normalize());
            }
            return 0;
        } catch (ProcessCommand.PolicyException e) {
            err.println(e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Phân tích lỗi: " + e.getMessage());
            return 1;
        }
    }

    private static void printSummary(AnalysisReport r, List<MemberSummary> summary, PrintStream out) {
        long commits = r.commits().stream().filter(c -> c.inWindow() && !c.merge()).count();
        out.printf("%d commit, %d thành viên.%n%n", commits, summary.stream().filter(s -> !s.bot()).count());
        String usual = String.format(Locale.ROOT, "%-24s %7s %7s %7s", "Thành viên", "Commit", "Dòng", "Blame");
        String ours = String.format(Locale.ROOT, "%9s %9s %8s %9s %8s", "Khối lượng", "Giao diện", "Sống sót", "Kiểm thử", "Tài liệu");
        String header = usual + " | " + ours + " | " + String.format(Locale.ROOT, "%8s %8s %6s", "Dữ liệu", "Dọn dẹp", "Có AI");
        out.printf(Locale.ROOT, "%" + usual.length() + "s | %-" + ours.length() + "s | %s%n", "Cách đếm thông thường", "ContribLens", "Phụ");
        out.println(header);
        out.println("-".repeat(header.length()));
        List<MemberSummary> people = summary.stream().filter(s -> !s.bot()).toList();
        for (MemberSummary s : people.subList(0, Math.min(CONSOLE_ROWS, people.size()))) {
            out.printf(Locale.ROOT, "%-24s %6.1f%% %6.1f%% %6.1f%% | %8.1f%% %8.1f%% %7.1f%% %8.1f%% %7.1f%% | %7.1f%% %7.1f%% %5.1f%%%n",
                    truncate(s.name(), 24), s.commitsPct(), s.linesPct(), s.blamePct(),
                    s.volumePct(), s.uiPct(), s.survivalPct(), s.testsPct(), s.docsPct(),
                    s.dataPct(), s.cleanupPct(), s.aiAssistedPct());
            for (String f : s.flags()) {
                out.println("  ! " + f);
            }
        }
        if (people.size() > CONSOLE_ROWS) {
            out.println("... và " + (people.size() - CONSOLE_ROWS) + " người khác, xem đủ trong report.html");
        }
        if (!r.blameAvailable()) {
            out.println("(Không chạy git blame: cột Blame và Sống sót bằng 0.)");
        }
        out.println("(Có AI: phần điểm của người đó đến từ commit có dấu vết trợ lý AI. 0% không có nghĩa là không dùng AI.)");
        java.util.Map<String, Long> agents = r.commits().stream().filter(c -> c.inWindow())
                .flatMap(c -> c.aiAgents().stream())
                .collect(java.util.stream.Collectors.groupingBy(a -> a, java.util.TreeMap::new, java.util.stream.Collectors.counting()));
        out.println(agents.isEmpty() ? "* Không commit nào có dấu vết trợ lý AI."
                : "* Commit có dấu vết trợ lý AI: " + agents.entrySet().stream()
                        .map(e -> e.getKey() + " " + e.getValue() + " commit").collect(java.util.stream.Collectors.joining(", ")) + ".");
        for (var cfg : r.aiConfig()) {
            out.println("* File cấu hình AI " + cfg.path() + " (" + cfg.agent() + "): " + cfg.events().stream()
                    .map(e -> (e.added() ? "thêm " : "xóa ") + java.time.LocalDate.ofInstant(e.at(), java.time.ZoneId.systemDefault())
                            + " bởi " + r.member(e.memberId()).map(m -> m.member().displayName()).orElse(e.memberId())
                            + " (" + e.sha().substring(0, 7) + ")")
                    .collect(java.util.stream.Collectors.joining(", "))
                    + (cfg.changedBy().isEmpty() ? "" : "; sửa bên trong "
                            + cfg.changedBy().values().stream().mapToInt(Integer::intValue).sum() + " commit")
                    + (cfg.atHead() ? "; còn ở bản cuối." : "; đã bị xóa."));
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
