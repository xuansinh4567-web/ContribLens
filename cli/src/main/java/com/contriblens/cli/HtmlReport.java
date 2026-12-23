package com.contriblens.cli;

import com.contriblens.core.analysis.AiConfig;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.CommitReport;
import com.contriblens.core.analysis.Contribution;
import com.contriblens.core.analysis.FileReport;
import com.contriblens.core.analysis.MemberReport;
import com.contriblens.core.analysis.MemberSummary;
import com.contriblens.core.analysis.Weights;
import com.contriblens.core.ast.SyntaxLanguage;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.filter.IgnoreReason;
import com.contriblens.core.git.Person;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Báo cáo HTML một file, không cần mạng, để giảng viên và sinh viên đọc. */
final class HtmlReport {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    static final String CSS = """
            :root { --bg:#fff; --fg:#1c1c1c; --muted:#5f6368; --line:#e3e3e3; --soft:#f6f7f8; --warn-bg:#fff4e5; --warn-fg:#8a4b00; --accent:#1a56db; }
            @media (prefers-color-scheme: dark) {
              :root { --bg:#16181b; --fg:#e8e8e8; --muted:#a0a4a8; --line:#33373c; --soft:#1f2226; --warn-bg:#3a2a12; --warn-fg:#ffc66d; --accent:#7aa7ff; }
            }
            * { box-sizing: border-box; }
            body { margin:0; background:var(--bg); color:var(--fg); font:15px/1.55 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif; }
            main { max-width:1100px; margin:0 auto; padding:32px 20px 64px; }
            h1 { font-size:26px; margin:0 0 4px; }
            h2 { font-size:19px; margin:40px 0 12px; padding-bottom:6px; border-bottom:1px solid var(--line); }
            h3 { font-size:16px; margin:0; display:inline; }
            .meta { color:var(--muted); margin:0 0 20px; }
            .note { background:var(--soft); border-left:3px solid var(--accent); padding:10px 14px; margin:16px 0; }
            .warn { background:var(--warn-bg); color:var(--warn-fg); border-radius:4px; padding:2px 8px; display:inline-block; margin:2px 0; font-size:13px; }
            table { border-collapse:collapse; width:100%; margin:8px 0; font-variant-numeric:tabular-nums; }
            th, td { padding:7px 10px; border-bottom:1px solid var(--line); text-align:left; vertical-align:top; }
            th { font-weight:600; color:var(--muted); font-size:13px; }
            td.num, th.num { text-align:right; white-space:nowrap; }
            td.who { white-space:nowrap; }
            a { color:var(--accent); }
            th.group { text-align:center; border-bottom:2px solid var(--line); }
            .ours { background:var(--soft); }
            details { border:1px solid var(--line); border-radius:6px; margin:10px 0; padding:10px 14px; }
            summary { cursor:pointer; }
            .small { font-size:13px; color:var(--muted); }
            code { font-family:ui-monospace,Consolas,monospace; font-size:13px; }
            ul.reasons { margin:4px 0 0; padding-left:18px; font-size:13px; }
            dl { display:grid; grid-template-columns:max-content 1fr; gap:6px 16px; margin:0; }
            dt { font-weight:600; }
            dd { margin:0; color:var(--muted); }
            @page { margin:14mm 12mm; }
            @media print {
              body { font-size:11px; print-color-adjust:exact; -webkit-print-color-adjust:exact; }
              main { max-width:none; padding:0; }
              h2 { break-after:avoid; margin-top:24px; }
              th, td { padding:4px 6px; }
              tr, .note, .flag, svg { break-inside:avoid; }
              .wide { overflow:visible; }
              td code { overflow-wrap:anywhere; }
              td .warn { min-width:40mm; }
              td.num, th { font-size:10px; }
            }
            """;

    private HtmlReport() {
    }

    static String render(AnalysisReport r, List<MemberSummary> summary) {
        return render(r, summary, null);
    }

    /** @param process kết quả kiểm tra quy trình cho báo cáo gộp, hoặc {@code null} */
    static String render(AnalysisReport r, List<MemberSummary> summary, ProcessCommand.Outcome process) {
        StringBuilder h = new StringBuilder(64 * 1024);
        String repoName = Path.of(r.repository()).getFileName().toString();
        h.append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>ContribLens · ").append(esc(repoName)).append("</title>\n<style>").append(CSS).append(process == null ? "" : ProcessHtml.CSS).append("</style>\n</head>\n<body>\n<main>\n");

        h.append("<h1>Báo cáo đóng góp: ").append(esc(repoName)).append("</h1>\n");
        h.append("<p class=\"meta\">Nhánh <code>").append(esc(r.branch())).append("</code> tại commit <code>")
                .append(esc(r.head().substring(0, 7))).append("</code> · phân tích lúc ")
                .append(DATE.format(r.analyzedAt())).append(" · thuật toán ").append(esc(r.algorithmVersion()));
        if (r.since() != null || r.until() != null) {
            h.append(" · khoảng thời gian ").append(r.since() == null ? "đầu" : DAY.format(r.since()))
                    .append(" → ").append(r.until() == null ? "nay" : DAY.format(r.until()));
        }
        h.append("</p>\n");
        if (r.timings() != null && !r.timings().isEmpty()) {
            h.append("<p class=\"small\">Thời gian chạy: ").append(esc(r.timings().entrySet().stream()
                    .map(e -> e.getKey() + " " + ConsoleProgress.duration(e.getValue()))
                    .collect(java.util.stream.Collectors.joining(" · ")))).append("</p>\n");
        }
        h.append("<div class=\"note\">Các con số là <b>bằng chứng để đối chiếu</b>, không phải điểm tự động. ")
                .append("Mỗi chỉ số đều kèm danh sách commit và lý do bên dưới để kiểm tra lại. ")
                .append("Công việc không nằm trong git (thiết kế, họp, quản lý) không được đo ở đây.</div>\n");

        renderTable(h, r, summary);
        renderAi(h, r);
        if (process != null) {
            ProcessHtml.section(h, process.report(), process.webUrl(), true);
        }
        renderNotes(h, r);
        renderMembers(h, r, summary);
        renderIgnored(h, r);
        renderLanguages(h, r, r.weights());
        renderMethod(h, r.weights());

        h.append("</main>\n</body>\n</html>\n");
        return h.toString();
    }

    private static void renderTable(StringBuilder h, AnalysisReport r, List<MemberSummary> summary) {
        h.append("<h2>Tổng quan</h2>\n<table>\n<thead>\n<tr><th></th>")
                .append("<th class=\"group\" colspan=\"3\">Cách đếm thông thường</th>")
                .append("<th class=\"group ours\" colspan=\"5\">ContribLens</th><th class=\"group\" colspan=\"3\">Phụ</th><th></th></tr>\n")
                .append("<tr><th>Thành viên</th><th class=\"num\">Commit</th><th class=\"num\">Dòng</th><th class=\"num\">Blame</th>")
                .append("<th class=\"num ours\">Khối lượng</th><th class=\"num ours\">Giao diện</th><th class=\"num ours\">Sống sót</th>")
                .append("<th class=\"num ours\">Kiểm thử</th><th class=\"num ours\">Tài liệu</th>")
                .append("<th class=\"num\">Dữ liệu mẫu</th><th class=\"num\">Dọn dẹp</th><th class=\"num\">Có AI</th><th>Cảnh báo</th></tr>\n</thead>\n<tbody>\n");
        for (MemberSummary s : summary) {
            if (s.bot()) {
                continue;
            }
            h.append("<tr><td class=\"who\"><a href=\"#m-").append(anchor(s.id())).append("\">").append(esc(s.name())).append("</a></td>")
                    .append(pct(s.commitsPct(), false)).append(pct(s.linesPct(), false)).append(pct(s.blamePct(), false))
                    .append(pct(s.volumePct(), true)).append(pct(s.uiPct(), true)).append(pct(s.survivalPct(), true))
                    .append(pct(s.testsPct(), true)).append(pct(s.docsPct(), true))
                    .append(pct(s.dataPct(), false)).append(pct(s.cleanupPct(), false)).append(pct(s.aiAssistedPct(), false)).append("<td>");
            for (String f : s.flags()) {
                h.append("<span class=\"warn\">").append(esc(f)).append("</span> ");
            }
            h.append("</td></tr>\n");
        }
        h.append("</tbody>\n</table>\n");
        if (!r.blameAvailable()) {
            h.append("<p class=\"small\">Không chạy git blame nên cột Blame và Sống sót bằng 0.</p>\n");
        }
        h.append("""
                <dl class="small">
                <dt>Commit, Dòng</dt><dd>Số commit và số dòng thêm/xóa trên mọi file, không lọc gì (như GitHub Insights).</dd>
                <dt>Blame</dt><dd>Số dòng ở bản cuối mà git blame gán cho người đó, trên mọi file (như RepoSense).</dd>
                <dt>Khối lượng</dt><dd>Code chính, đếm theo câu lệnh và khai báo trên cây cú pháp (AST), có trọng số. Không tính đổi định dạng, comment, import, file sinh tự động, thư viện chép vào hay dữ liệu mẫu; đổi tên, di chuyển, chép lại code và revert bị trừ. Thẻ giao diện và cách trình bày được tính riêng ở cột Giao diện.</dd>
                <dt>Giao diện</dt><dd>Thẻ JSX, thuộc tính trình bày (className, style, sx…) và khai báo CSS, có trọng số thấp hơn logic. Tách riêng để một commit đổi theme không làm phình Khối lượng, nhưng công làm giao diện vẫn được ghi nhận.</dd>
                <dt>Sống sót</dt><dd>Số dòng code có nghĩa còn ở bản cuối, theo git blame bỏ qua khoảng trắng và theo dấu code di chuyển giữa các file.</dd>
                <dt>Kiểm thử</dt><dd>Như Khối lượng nhưng cho code test; test không có lời gọi assert gần như không được tính.</dd>
                <dt>Tài liệu</dt><dd>Javadoc và file tài liệu (README, *.md).</dd>
                <dt>Phụ</dt><dd>Ba cột để đối chiếu thêm, đọc cùng các cột ContribLens chứ không thay chúng.</dd>
                <dt>Dữ liệu mẫu</dt><dd>Câu lệnh INSERT trong SQL, file dịch, file dữ liệu JSON/CSV/YAML và giá trị hằng trong object, mảng ở ngoài hàm, có trọng số rất thấp. Tách riêng để một file seed nghìn dòng không làm phình Khối lượng.</dd>
                <dt>Dọn dẹp</dt><dd>Phần code và dòng bị xóa mà không viết gì thay vào, đo theo cùng trọng số như khi viết mới. Chỉ để đối chiếu: xóa không được cộng điểm ở các cột khác. Xóa file người khác vừa thêm chưa quá 7 ngày không được tính ở đây.</dd>
                <dt>Có AI</dt><dd>Phần điểm của chính người đó đến từ commit có dấu vết trợ lý AI: AI đứng tên tác giả hay Co-authored-by, hoặc dòng "Generated with …". Trợ lý AI không được chia điểm và không tính là thành viên. 0% chỉ có nghĩa là không thấy dấu vết: dấu vết bị tắt hay bị xóa thì không ai biết được.</dd>
                </dl>
                """);
    }

    private static void renderAi(StringBuilder h, AnalysisReport r) {
        h.append("<h2 id=\"ai\">Dấu vết trợ lý AI</h2>\n")
                .append("<p class=\"small\">Dấu vết là thứ công cụ AI tự ghi vào repo: AI đứng tên tác giả hay Co-authored-by, ")
                .append("dòng \"Generated with …\" trong commit message, và file cấu hình của trợ lý (CLAUDE.md, .cursor/, .agents/…). ")
                .append("Không thấy dấu vết không chứng minh nhóm không dùng AI: dấu vết có thể bị tắt hay bị xóa.</p>\n");

        Map<String, Map<String, Integer>> byAgent = new TreeMap<>();
        for (CommitReport c : r.commits()) {
            if (c.inWindow()) {
                for (String agent : c.aiAgents()) {
                    byAgent.computeIfAbsent(agent, k -> new java.util.LinkedHashMap<>()).merge(c.memberId(), 1, Integer::sum);
                }
            }
        }
        if (byAgent.isEmpty()) {
            h.append("<p>Không commit nào có dấu vết trợ lý AI.</p>\n");
        } else {
            h.append("<table>\n<thead><tr><th>Trợ lý</th><th class=\"num\">Commit</th><th>Người commit</th></tr></thead>\n<tbody>\n");
            for (var e : byAgent.entrySet()) {
                int total = e.getValue().values().stream().mapToInt(Integer::intValue).sum();
                h.append("<tr><td>").append(esc(e.getKey())).append("</td><td class=\"num\">").append(total).append("</td><td>")
                        .append(e.getValue().entrySet().stream()
                                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                                .map(m -> esc(name(r, m.getKey())) + " (" + m.getValue() + ")")
                                .collect(Collectors.joining(", ")))
                        .append("</td></tr>\n");
            }
            h.append("</tbody>\n</table>\n");
        }

        if (r.aiConfig().isEmpty()) {
            h.append("<p>Repo chưa từng có file cấu hình trợ lý AI.</p>\n");
            return;
        }
        h.append("<p>File cấu hình trợ lý AI là dấu hiệu nhóm có dùng AI khi viết code, nhưng không cho biết code nào do AI viết. ")
                .append("Mỗi lần file xuất hiện hay biến mất đều được liệt kê.</p>\n")
                .append("<table>\n<thead><tr><th>File cấu hình</th><th>Trợ lý</th><th>Thêm và xóa</th><th>Sửa bên trong (commit)</th><th>Bản cuối</th></tr></thead>\n<tbody>\n");
        for (AiConfig cfg : r.aiConfig()) {
            h.append("<tr><td><code>").append(esc(cfg.path())).append("</code></td><td>").append(esc(cfg.agent())).append("</td><td>")
                    .append(cfg.events().stream()
                            .map(e -> (e.added() ? "thêm " : "xóa ") + DAY.format(e.at()) + " bởi " + esc(name(r, e.memberId()))
                                    + " (<code>" + esc(e.sha().substring(0, 7)) + "</code>)")
                            .collect(Collectors.joining("<br>")))
                    .append("</td><td>").append(cfg.changedBy().entrySet().stream()
                            .map(e -> esc(name(r, e.getKey())) + " (" + e.getValue() + ")").collect(Collectors.joining(", ")))
                    .append("</td><td>").append(cfg.atHead() ? "còn" : "đã xóa").append("</td></tr>\n");
        }
        h.append("</tbody>\n</table>\n");
    }

    private static String name(AnalysisReport r, String memberId) {
        return r.member(memberId).map(m -> m.member().displayName()).orElse(memberId);
    }

    private static void renderNotes(StringBuilder h, AnalysisReport r) {
        boolean multi = r.members().stream().anyMatch(m -> m.identities().size() > 1);
        if (r.notes().isEmpty() && !multi) {
            return;
        }
        h.append("<h2>Danh tính và ghi chú</h2>\n");
        if (multi) {
            h.append("<p>Các danh tính git đã được gộp vào cùng một thành viên. Nếu gộp sai, hãy dùng file <code>--aliases</code>.</p>\n<ul>\n");
            for (MemberReport m : r.members()) {
                if (m.identities().size() > 1) {
                    h.append("<li><b>").append(esc(m.member().displayName())).append("</b>: ")
                            .append(m.identities().stream().map(Person::toString).map(HtmlReport::esc).collect(Collectors.joining(", ")))
                            .append("</li>\n");
                }
            }
            h.append("</ul>\n");
        }
        if (!r.notes().isEmpty()) {
            h.append("<ul class=\"small\">\n");
            for (String n : r.notes()) {
                h.append("<li>").append(esc(n)).append("</li>\n");
            }
            h.append("</ul>\n");
        }
    }

    private static void renderMembers(StringBuilder h, AnalysisReport r, List<MemberSummary> summary) {
        h.append("<h2>Bằng chứng theo thành viên</h2>\n");
        for (MemberSummary s : summary) {
            MemberReport m = r.member(s.id()).orElseThrow();
            List<CommitReport> commits = r.commits().stream()
                    .filter(c -> c.inWindow() && c.creditedIds().contains(s.id())
                            && (!c.merge() || !c.files().isEmpty()))
                    .sorted(Comparator.comparing(CommitReport::authoredAt))
                    .toList();
            Contribution c = m.contribution();
            h.append("<details id=\"m-").append(anchor(s.id())).append("\">\n<summary><h3>").append(esc(s.name()))
                    .append(m.member().ai() ? " (trợ lý AI)" : s.bot() ? " (bot)" : "").append("</h3> <span class=\"small\">· ")
                    .append(commits.size()).append(" commit · khối lượng ").append(num(c.volume()))
                    .append(" · giao diện ").append(num(c.ui()))
                    .append(" · kiểm thử ").append(num(c.tests())).append(" · tài liệu ").append(num(c.docs()))
                    .append(" · dữ liệu mẫu ").append(num(c.data()))
                    .append(" · dọn dẹp ").append(num(c.cleanup()))
                    .append(" · ").append(m.survivingLines()).append(" dòng còn sống</span></summary>\n");
            if (commits.isEmpty()) {
                h.append("<p class=\"small\">Không có commit trong khoảng thời gian được tính.</p>\n</details>\n");
                continue;
            }
            h.append("<table>\n<thead><tr><th>Ngày</th><th>Commit</th><th class=\"num\">Dòng</th>")
                    .append("<th class=\"num\">Khối lượng</th><th class=\"num\">Giao diện</th><th class=\"num\">Kiểm thử</th><th class=\"num\">Tài liệu</th><th class=\"num\">Dữ liệu mẫu</th><th class=\"num\">Dọn dẹp</th></tr></thead>\n<tbody>\n");
            for (CommitReport commit : commits) {
                Contribution cc = commit.contribution();
                h.append("<tr><td class=\"small\">").append(DAY.format(commit.authoredAt())).append("</td><td><code>")
                        .append(esc(commit.shortSha())).append("</code> ").append(esc(commit.subject()));
                if (!commit.aiAgents().isEmpty()) {
                    h.append(" <span class=\"warn\">có AI: ").append(esc(String.join(", ", commit.aiAgents()))).append("</span>");
                }
                if (!commit.shares().isEmpty()) {
                    h.append(" <span class=\"small\">(squash, được ")
                            .append(Math.round(100 * commit.shares().getOrDefault(s.id(), 0.0)))
                            .append("% điểm theo số dòng đã viết)</span>");
                } else if (!commit.coAuthorIds().isEmpty()) {
                    h.append(" <span class=\"small\">(làm cùng ").append(commit.creditedIds().size() - 1)
                            .append(" người, điểm chia đều)</span>");
                }
                List<String> reasons = new java.util.ArrayList<>(commit.reasons());
                String files = fileSummary(commit.files());
                if (!files.isEmpty()) {
                    reasons.add(files);
                }
                if (!reasons.isEmpty()) {
                    h.append("<ul class=\"reasons\">");
                    for (String reason : reasons) {
                        h.append("<li>").append(esc(reason)).append("</li>");
                    }
                    h.append("</ul>");
                }
                h.append("</td><td class=\"num\">").append(commit.linesChanged()).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.volume())).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.ui())).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.tests())).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.docs())).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.data())).append("</td>")
                        .append("<td class=\"num\">").append(num(cc.cleanup())).append("</td></tr>\n");
            }
            h.append("</tbody>\n</table>\n</details>\n");
        }
    }

    /** Một dòng tóm tắt những gì đáng chú ý ở các file của commit: file bị loại, file tính thô, loại đơn vị bị hạ. */
    static String fileSummary(List<FileReport> files) {
        List<String> parts = new java.util.ArrayList<>();
        Map<IgnoreReason, Long> ignored = files.stream().filter(f -> f.kind() == FileKind.IGNORED)
                .collect(Collectors.groupingBy(FileReport::ignoreReason, () -> new EnumMap<>(IgnoreReason.class), Collectors.counting()));
        for (var e : ignored.entrySet()) {
            long lines = files.stream().filter(f -> f.ignoreReason() == e.getKey()).mapToLong(f -> f.linesAdded() + f.linesDeleted()).sum();
            parts.add(e.getKey().label() + ": loại " + e.getValue() + " file, " + lines + " dòng");
        }
        long rough = files.stream().filter(FileReport::rough).filter(f -> f.kind() == FileKind.OTHER_CODE || f.kind() == FileKind.OTHER_TEST).count();
        if (rough > 0) {
            parts.add(rough + " file chưa có cây cú pháp, tính theo dòng (phân tích thô)");
        }
        long failed = files.stream().filter(FileReport::parseFailed).count();
        if (failed > 0) {
            parts.add(failed + " file lỗi cú pháp, tính theo dòng");
        }
        Map<UnitKind, Integer> units = new EnumMap<>(UnitKind.class);
        files.forEach(f -> f.units().forEach((k, v) -> units.merge(k, v, Integer::sum)));
        for (UnitKind k : List.of(UnitKind.BOILERPLATE, UnitKind.TEST_WITHOUT_ASSERT, UnitKind.DATA)) {
            if (units.getOrDefault(k, 0) > 0) {
                parts.add(units.get(k) + " đơn vị " + k.label() + " tính hệ số thấp");
            }
        }
        return String.join("; ", parts);
    }

    private static void renderIgnored(StringBuilder h, AnalysisReport r) {
        Map<String, IgnoreReason> paths = new TreeMap<>();
        Map<IgnoreReason, Long> lines = new EnumMap<>(IgnoreReason.class);
        for (CommitReport c : r.commits()) {
            if (!c.inWindow()) {
                continue;
            }
            for (FileReport f : c.files()) {
                if (f.kind() == FileKind.IGNORED) {
                    paths.put(f.path(), f.ignoreReason());
                    lines.merge(f.ignoreReason(), (long) f.linesAdded() + f.linesDeleted(), Long::sum);
                }
            }
        }
        if (paths.isEmpty()) {
            return;
        }
        h.append("<h2>File bị loại khỏi phép đo</h2>\n<table>\n<thead><tr><th>Lý do</th><th class=\"num\">Số file</th>")
                .append("<th class=\"num\">Dòng thêm/xóa</th><th>Ví dụ</th></tr></thead>\n<tbody>\n");
        for (var e : lines.entrySet()) {
            List<String> sample = paths.entrySet().stream().filter(p -> p.getValue() == e.getKey()).map(Map.Entry::getKey).toList();
            h.append("<tr><td>").append(esc(e.getKey().label())).append("</td><td class=\"num\">").append(sample.size())
                    .append("</td><td class=\"num\">").append(e.getValue()).append("</td><td class=\"small\">")
                    .append(sample.stream().limit(5).map(p -> "<code>" + esc(p) + "</code>").collect(Collectors.joining(", ")))
                    .append(sample.size() > 5 ? ", …" : "").append("</td></tr>\n");
        }
        h.append("</tbody>\n</table>\n<p class=\"small\">Muốn bỏ qua thêm, dùng <code>--ignore \"mẫu/**\"</code>.</p>\n");
    }

    /** Ngôn ngữ nào được so sánh trên cây cú pháp, ngôn ngữ nào vẫn đếm dòng, theo các file code đã thay đổi. */
    private static void renderLanguages(StringBuilder h, AnalysisReport r, Weights w) {
        Map<String, long[]> rows = new java.util.LinkedHashMap<>();
        Map<String, java.util.Set<String>> exts = new java.util.HashMap<>();
        for (CommitReport c : r.commits()) {
            if (!c.inWindow()) {
                continue;
            }
            for (FileReport f : c.files()) {
                if (f.kind() == FileKind.JAVA || f.kind() == FileKind.JAVA_TEST
                        || f.kind() == FileKind.OTHER_CODE || f.kind() == FileKind.OTHER_TEST) {
                    String lang = language(f.path());
                    long[] row = rows.computeIfAbsent(lang, k -> new long[3]);
                    row[0]++;
                    row[1] += f.linesAdded() + f.linesDeleted();
                    row[2] += f.parseFailed() ? 1 : 0;
                    exts.computeIfAbsent(lang, k -> new java.util.TreeSet<>()).add(extension(f.path()));
                }
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        h.append("<h2>Phân tích thô: cách đo từng ngôn ngữ</h2>\n")
                .append("<p>Java, JavaScript, TypeScript (kể cả JSX) và CSS được so sánh trên cây cú pháp: đổi định dạng, ")
                .append("đổi tên hay di chuyển code không được tính. Ngôn ngữ khác chưa có cây cú pháp nên đếm theo dòng có nghĩa ")
                .append("(bỏ dòng trống và dòng chỉ đổi khoảng trắng), mỗi dòng ").append(num(w.otherCodeLine()))
                .append(" điểm. Đó là phân tích thô: đổi cách xuống dòng hay chép code ở các file này vẫn có thể làm tăng điểm. ")
                .append("File cấu hình, tài liệu và dữ liệu luôn đếm theo dòng.</p>\n")
                .append("<table>\n<thead><tr><th>Ngôn ngữ</th><th>Đuôi file</th><th>Cách đo</th><th class=\"num\">Lần sửa file</th>")
                .append("<th class=\"num\">Dòng thêm/xóa</th><th class=\"num\">Lỗi cú pháp</th></tr></thead>\n<tbody>\n");
        rows.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, long[]> e) -> !syntax(e.getKey()))
                        .thenComparing(e -> -e.getValue()[1]))
                .forEach(e -> h.append("<tr><td>").append(esc(e.getKey())).append("</td><td class=\"small\">")
                        .append(exts.get(e.getKey()).stream().map(x -> "<code>" + esc(x) + "</code>").collect(Collectors.joining(", ")))
                        .append("</td><td>").append(syntax(e.getKey()) ? "cây cú pháp"
                                : e.getKey().equals("SQL") ? "đếm dòng, câu lệnh dữ liệu vào cột Dữ liệu mẫu" : "đếm dòng (thô)")
                        .append("</td><td class=\"num\">").append(e.getValue()[0])
                        .append("</td><td class=\"num\">").append(e.getValue()[1])
                        .append("</td><td class=\"num\">").append(e.getValue()[2] == 0 ? "" : e.getValue()[2])
                        .append("</td></tr>\n"));
        h.append("</tbody>\n</table>\n<p class=\"small\">File có cây cú pháp nhưng viết sai cú pháp thì rơi về đếm dòng; ")
                .append("số lần đó nằm ở cột Lỗi cú pháp.</p>\n");
    }

    /** Tên ngôn ngữ để gom file: theo bộ phân tích cú pháp nếu có, không thì theo đuôi file. */
    static String language(String path) {
        String ext = extension(path);
        if (ext.equals(".java")) {
            return "Java";
        }
        return SyntaxLanguage.forPath(path).map(l -> switch (l) {
            case JAVASCRIPT -> "JavaScript";
            case TYPESCRIPT, TSX -> "TypeScript";
            case CSS -> "CSS";
        }).orElse(ext.isEmpty() ? "(không có đuôi)" : LINE_COUNTED.getOrDefault(ext, ext));
    }

    /** Tên của những ngôn ngữ chưa có cây cú pháp hay gặp trong đồ án; đuôi khác hiện nguyên đuôi. */
    private static final Map<String, String> LINE_COUNTED = Map.ofEntries(
            Map.entry(".sql", "SQL"), Map.entry(".html", "HTML"), Map.entry(".htm", "HTML"), Map.entry(".jsp", "JSP"),
            Map.entry(".scss", "SCSS"), Map.entry(".sass", "Sass"), Map.entry(".less", "Less"), Map.entry(".vue", "Vue"),
            Map.entry(".py", "Python"), Map.entry(".kt", "Kotlin"), Map.entry(".cs", "C#"), Map.entry(".php", "PHP"),
            Map.entry(".go", "Go"), Map.entry(".c", "C"), Map.entry(".cpp", "C++"), Map.entry(".sh", "Shell"),
            Map.entry(".ps1", "PowerShell"), Map.entry(".bat", "Batch"));

    private static boolean syntax(String language) {
        return List.of("Java", "JavaScript", "TypeScript", "CSS").contains(language);
    }

    private static String extension(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? "" : name.substring(dot);
    }

    private static void renderMethod(StringBuilder h, Weights w) {
        h.append("<h2>Trọng số đã dùng</h2>\n<table>\n<tbody>\n");
        row(h, "Câu lệnh trong thân hàm", w.logic());
        row(h, "Khai báo class, method, field", w.structure());
        row(h, "Boilerplate (getter, setter, equals, hashCode, toString, constructor chỉ gán field)", w.boilerplate());
        row(h, "Code trong hàm test không có assert", w.testWithoutAssert());
        row(h, "Hàm chép lại thân hàm đã có (từ 3 câu lệnh)", w.duplicate());
        row(h, "Code chỉ di chuyển, import, chỗ sửa chỉ do đổi tên", 0);
        row(h, "Mỗi refactoring đổi tên hoặc di chuyển (tối đa " + num(w.refactoringCapPerCommit()) + " mỗi commit)", w.refactoring());
        row(h, "Phần tử JSX (thẻ giao diện, chiều Giao diện)", w.markup());
        row(h, "Thuộc tính trình bày JSX (className, style, sx…), khai báo CSS hoặc dòng SCSS/Less (chiều Giao diện)", w.style());
        row(h, "Dữ liệu: giá trị hằng trong object, mảng ngoài hàm; mỗi dòng file dịch, dữ liệu mẫu JSON/CSV/YAML, câu lệnh INSERT trong SQL (tối đa " + num(w.dataCapPerCommit()) + " điểm mỗi commit)", w.data());
        row(h, "Mỗi khối Javadoc/JSDoc (chiều Tài liệu)", w.javadoc());
        row(h, "Mỗi dòng code chưa có cây cú pháp (phân tích thô)", w.otherCodeLine());
        row(h, "Mỗi dòng file cấu hình", w.configLine());
        row(h, "Mỗi dòng tài liệu", w.docLine());
        row(h, "Hệ số cho phần bị xóa mà không viết gì thay vào (nhân với trọng số của loại đó; toàn bộ phần bị xóa được ghi ở cột Dọn dẹp)", w.deletion());
        h.append("</tbody>\n</table>\n<p class=\"small\">Commit và commit revert nó triệt tiêu nhau. Commit có <code>Co-authored-by</code> được chia đều.</p>\n");
    }

    private static void row(StringBuilder h, String label, double weight) {
        h.append("<tr><td>").append(esc(label)).append("</td><td class=\"num\">").append(num(weight)).append("</td></tr>\n");
    }

    private static String pct(double v, boolean ours) {
        return "<td class=\"num" + (ours ? " ours" : "") + "\">" + String.format(Locale.ROOT, "%.1f%%", v) + "</td>";
    }

    static String num(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    static String anchor(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(ch);
            }
        }
        return b.toString();
    }
}
