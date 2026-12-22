package com.contriblens.cli;

import com.contriblens.core.analysis.Contribution;
import com.contriblens.process.AiReview;
import com.contriblens.process.Finding;
import com.contriblens.process.weekly.WeeklyReport;
import com.contriblens.process.weekly.WeeklyReport.Flag;
import com.contriblens.process.weekly.WeeklyReport.MemberWeek;
import com.contriblens.process.weekly.WeeklyReport.WeekStats;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.contriblens.cli.HtmlReport.esc;

/** Bản tin tuần dạng trang HTML và dạng chữ (Markdown) để dán vào email hay nhóm chat. */
final class WeeklyHtml {

    private static final String CSS = """
            .flag { border:1px solid var(--line); border-left:4px solid var(--accent); border-radius:6px; padding:8px 12px; margin:8px 0; }
            .flag.urgent { border-left-color:#c0392b; }
            .flag p { margin:2px 0; }
            .spark rect { fill:var(--accent); } .spark rect.old { opacity:.45; }
            """;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");

    private WeeklyHtml() {
    }

    static String page(WeeklyReport r, String repo, String webUrl) {
        Map<String, String> names = new LinkedHashMap<>();
        r.members().forEach(m -> names.put(m.id(), m.name()));
        StringBuilder h = new StringBuilder(16 * 1024);
        h.append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>ContribLens · tuần ")
                .append(esc(r.week())).append(" · ").append(esc(repo)).append("</title>\n<style>").append(HtmlReport.CSS)
                .append(ProcessHtml.CSS).append(CSS).append("</style>\n</head>\n<body>\n<main>\n<h1>Bản tin tuần: ").append(esc(repo))
                .append("</h1>\n<p class=\"meta\">Tuần ").append(esc(r.week())).append(" (").append(day(r.from())).append(" đến ")
                .append(day(r.to())).append(") · nhánh <code>").append(esc(r.branch())).append("</code> tại commit <code>")
                .append(esc(r.head().substring(0, 7))).append("</code></p>\n");
        h.append("<h2>Cần xem lại (").append(r.flags().size()).append(")</h2>\n");
        if (r.flags().isEmpty()) {
            h.append("<p>Không có cờ nào trong tuần.</p>\n");
        } else {
            h.append("<p class=\"small\">Cờ là gợi ý để hỏi nhóm, không phải kết luận.</p>\n");
        }
        for (Flag f : r.flags()) {
            h.append("<div class=\"flag").append(f.urgent() ? " urgent" : "").append("\"><p><b>").append(esc(f.type().label))
                    .append(f.memberId() == null ? "" : ": " + esc(r.name(f.memberId()))).append("</b>")
                    .append(f.urgent() ? " <span class=\"warn\">cần xử lý ngay</span>" : "").append("</p><p>").append(esc(f.message()))
                    .append("</p><p class=\"small\">").append(esc(f.type().suggestion)).append("</p></div>\n");
        }
        members(h, r);
        findings(h, r, webUrl);
        ProcessHtml.exceptions(h, r.exceptions(), names, webUrl);
        if (!r.notes().isEmpty()) {
            h.append("<h2>Ghi chú</h2>\n<ul class=\"reasons\">\n");
            r.notes().forEach(n -> h.append("<li>").append(esc(n)).append("</li>\n"));
            h.append("</ul>\n");
        }
        return h.append("</main>\n</body>\n</html>\n").toString();
    }

    private static void members(StringBuilder h, WeeklyReport r) {
        List<WeekStats> weeks = r.weeks();
        WeekStats now = weeks.get(weeks.size() - 1);
        h.append("<h2>Từng thành viên</h2>\n<div class=\"wide\"><table>\n<thead><tr><th>Thành viên</th><th class=\"num\">Commit</th>")
                .append("<th class=\"num\">Dòng</th><th class=\"num\">Đóng góp trong tuần</th><th>").append(weeks.size())
                .append(" tuần gần đây</th><th class=\"num\">Tuân thủ</th><th class=\"num\">Vi phạm</th></tr></thead>\n<tbody>\n");
        double max = weeks.stream().flatMap(w -> w.members().stream()).mapToDouble(m -> m.contribution().total()).max().orElse(0);
        for (MemberWeek m : byWork(now)) {
            h.append("<tr><td>").append(esc(r.name(m.memberId()))).append("</td><td class=\"num\">").append(m.commits())
                    .append("</td><td class=\"num\">").append(m.lines()).append("</td><td class=\"num\">")
                    .append(share(m, now)).append("</td><td>");
            spark(h, weeks, m.memberId(), max);
            h.append("</td>").append(ProcessHtml.cell(m.compliance(), null)).append("<td class=\"num\">").append(m.findings())
                    .append("</td></tr>\n");
        }
        h.append("</tbody>\n</table></div>\n<p class=\"small\">Đóng góp gồm code, giao diện, kiểm thử, tài liệu và dữ liệu, tính bằng phần ")
                .append("trăm của cả nhóm trong tuần. Cột các tuần gần đây dùng chung một thang cho mọi người.");
        if (now.pullsMerged() != null) {
            h.append(" Tuần này merge ").append(now.pullsMerged()).append(" pull request, ").append(now.pullsUnreviewed())
                    .append(" không có ai khác review.");
        }
        h.append("</p>\n");
    }

    private static void spark(StringBuilder h, List<WeekStats> weeks, String member, double max) {
        int w = weeks.size() * 16;
        StringBuilder label = new StringBuilder();
        StringBuilder bars = new StringBuilder();
        for (int i = 0; i < weeks.size(); i++) {
            WeekStats s = weeks.get(i);
            double v = s.members().stream().filter(m -> m.memberId().equals(member)).mapToDouble(m -> m.contribution().total()).sum();
            double height = max <= 0 || v <= 0 ? 0 : Math.max(1.5, 24 * v / max);
            String text = s.week() + ": " + String.format(Locale.ROOT, "%.0f điểm", v);
            label.append(i == 0 ? "" : ", ").append(text);
            bars.append(String.format(Locale.ROOT, "<rect%s x=\"%d\" y=\"%.1f\" width=\"12\" height=\"%.1f\" rx=\"2\"><title>%s</title></rect>",
                    i < weeks.size() - 1 ? " class=\"old\"" : "", i * 16, 26 - height, height, esc(text)));
        }
        h.append("<svg class=\"spark\" width=\"").append(w).append("\" height=\"26\" role=\"img\" aria-label=\"").append(esc(label.toString()))
                .append("\">").append(bars).append("</svg>");
    }

    private static void findings(StringBuilder h, WeeklyReport r, String webUrl) {
        h.append("<h2>Vi phạm quy ước trong tuần (").append(r.findings().size()).append(")</h2>\n");
        if (!r.findings().isEmpty()) {
            h.append("<div class=\"wide\"><table>\n<thead><tr><th>Mức</th><th>Thành viên</th><th>Đối tượng</th><th>Vi phạm</th></tr></thead>\n<tbody>\n");
            for (Finding f : r.findings()) {
                h.append("<tr><td>").append(esc(f.severity().label)).append("</td><td>").append(esc(r.name(f.memberId()))).append("</td><td>")
                        .append(ProcessHtml.subject(f.subject(), webUrl)).append("</td><td>").append(esc(f.message())).append(" <code>")
                        .append(esc(f.ruleId())).append("</code></td></tr>\n");
            }
            h.append("</tbody>\n</table></div>\n");
        }
        if (!r.aiReviews().isEmpty()) {
            h.append("<h3>AI đánh giá, chờ người xác nhận</h3>\n<ul class=\"reasons\">\n");
            for (AiReview a : r.aiReviews()) {
                h.append("<li>").append(ProcessHtml.subject(a.subject(), webUrl)).append(": ").append(esc(a.reason())).append("</li>\n");
            }
            h.append("</ul>\n");
        }
    }

    /** Bản chữ ngắn gọn: cờ trước, rồi mỗi người một dòng. */
    static String markdown(WeeklyReport r, String repo) {
        StringBuilder m = new StringBuilder("# ").append(line(repo)).append(": tuần ").append(r.week()).append(" (").append(day(r.from()))
                .append(" đến ").append(day(r.to())).append(")\n\n");
        if (r.flags().isEmpty()) {
            m.append("Không có cờ nào trong tuần.\n");
        } else {
            m.append("**Cần xem lại**\n\n");
            for (Flag f : r.flags()) {
                m.append("- ").append(f.urgent() ? "**[Ngay]** " : "").append(f.type().label)
                        .append(f.memberId() == null ? "" : ", " + line(r.name(f.memberId()))).append(": ").append(line(f.message())).append('\n');
            }
        }
        WeekStats now = r.weeks().get(r.weeks().size() - 1);
        m.append("\n**Từng thành viên**\n\n");
        for (MemberWeek w : byWork(now)) {
            m.append("- ").append(line(r.name(w.memberId()))).append(": ").append(w.commits()).append(" commit, ").append(share(w, now))
                    .append(" đóng góp");
            if (w.compliance() != null) {
                m.append(String.format(Locale.ROOT, ", tuân thủ %.0f%%", 100 * w.compliance()));
            }
            m.append('\n');
        }
        m.append("\nCờ là gợi ý để hỏi nhóm, không phải kết luận.\n");
        return m.toString();
    }

    private static List<MemberWeek> byWork(WeekStats w) {
        return w.members().stream().sorted(java.util.Comparator.comparingDouble((MemberWeek m) -> -m.contribution().total())
                .thenComparing(MemberWeek::memberId)).toList();
    }

    private static String share(MemberWeek m, WeekStats w) {
        double total = w.members().stream().map(MemberWeek::contribution).mapToDouble(Contribution::total).sum();
        return total <= 0 ? "0%" : String.format(Locale.ROOT, "%.0f%%", 100 * m.contribution().total() / total);
    }

    private static String day(String iso) {
        return DAY.format(LocalDate.parse(iso));
    }

    private static String line(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }
}
