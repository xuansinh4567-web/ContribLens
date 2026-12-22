package com.contriblens.cli;

import com.contriblens.process.AiReview;
import com.contriblens.process.Collaboration;
import com.contriblens.process.ExceptionRequest;
import com.contriblens.process.Finding;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.Severity;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.contriblens.cli.HtmlReport.esc;

/** Mục "Quy trình làm việc" của báo cáo HTML, dùng trong báo cáo gộp hoặc thành trang riêng. */
final class ProcessHtml {

    static final String CSS = """
            :root { --ok-bg:#e3f2e8; --mid-bg:#fff1d6; --bad-bg:#fbe1e1; }
            @media (prefers-color-scheme: dark) { :root { --ok-bg:#1d3a28; --mid-bg:#3d2e12; --bad-bg:#4a2020; } }
            .wide { overflow-x:auto; }
            td.c-ok { background:var(--ok-bg); } td.c-mid { background:var(--mid-bg); } td.c-bad { background:var(--bad-bg); }
            td.c-na { color:var(--muted); }
            .swatch { display:inline-block; width:12px; height:12px; border-radius:3px; vertical-align:-1px; margin:0 4px 0 10px; }
            .filters select { margin:0 12px 8px 4px; font:inherit; padding:2px 4px; background:var(--bg); color:var(--fg); border:1px solid var(--line); border-radius:4px; }
            .sev-critical { font-weight:700; }
            svg.weeks { width:100%; height:auto; max-height:200px; }
            svg.weeks text { fill:var(--muted); font-size:11px; }
            svg.weeks .bar { fill:var(--accent); }
            svg.weeks .bar:hover { opacity:.75; }
            svg.weeks line { stroke:var(--line); }
            .print-only { display:none; }
            @media print { .filters, tr.more { display:none; } .print-only { display:block; } }
            """;

    /** Số vi phạm có trong bản in; đủ danh sách thì in ra hàng trăm trang. */
    static final int PRINTED = 50;

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZONE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ProcessHtml() {
    }

    /** Trang riêng cho lệnh {@code process}. */
    static String page(ProcessReport r, String repoName, String webUrl) {
        StringBuilder h = new StringBuilder(32 * 1024);
        h.append("<!DOCTYPE html>\n<html lang=\"vi\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>ContribLens · quy trình · ").append(esc(repoName)).append("</title>\n<style>")
                .append(HtmlReport.CSS).append(CSS).append("</style>\n</head>\n<body>\n<main>\n")
                .append("<h1>Báo cáo quy trình: ").append(esc(repoName)).append("</h1>\n");
        section(h, r, webUrl, false);
        h.append("</main>\n</body>\n</html>\n");
        return h.toString();
    }

    static void section(StringBuilder h, ProcessReport r, String webUrl, boolean heading) {
        Map<String, String> names = new LinkedHashMap<>();
        r.members().forEach(m -> names.put(m.id(), m.name()));
        if (heading) {
            h.append("<h2 id=\"process\">Quy trình làm việc</h2>\n");
        }
        ProcessReport.PolicyVersion latest = r.policies().get(r.policies().size() - 1);
        h.append("<p class=\"meta\">Nhánh <code>").append(esc(r.branch())).append("</code> tại commit <code>")
                .append(esc(r.fingerprint().head().substring(0, 7))).append("</code> · policy <b>")
                .append(esc(latest.name())).append("</b> phiên bản ").append(latest.version());
        if (r.policies().size() > 1) {
            h.append(" (").append(r.policies().size()).append(" phiên bản trong lịch sử)");
        }
        h.append(" · SHA-256 <code>").append(esc(r.fingerprint().policySha256().substring(0, 12)))
                .append(r.fingerprint().forgeSha256() == null ? "" : "</code> · dữ liệu GitHub <code>"
                        + esc(r.fingerprint().forgeSha256().substring(0, 12)))
                .append("</code> · bộ kiểm tra ").append(esc(r.fingerprint().engineVersion())).append("</p>\n");
        h.append("<div class=\"note\">Mỗi vi phạm kèm bằng chứng để đối chiếu. <b>Bảng theo quy tắc là kết quả chính</b>; ")
                .append("tỉ lệ tổng của từng người chỉ để tham khảo (trọng số theo mức: thông tin 0, nhẹ 1, nặng 3, ")
                .append("nghiêm trọng 5). Vi phạm đã được miễn không tính vào tỉ lệ.</div>\n");

        List<Finding> critical = r.findings().stream().filter(f -> !f.waived() && f.severity() == Severity.CRITICAL).toList();
        if (!critical.isEmpty()) {
            h.append("<p><span class=\"warn\">").append(critical.size()).append(" vi phạm nghiêm trọng chưa được miễn</span></p>\n<ul class=\"reasons\">\n");
            for (Finding f : critical) {
                h.append("<li>").append(esc(names.getOrDefault(f.memberId(), f.memberId()))).append(": ")
                        .append(esc(f.message())).append(" · ").append(subject(f.subject(), webUrl)).append("</li>\n");
            }
            h.append("</ul>\n");
        }

        h.append("<h3>Theo quy tắc</h3>\n<table>\n<thead><tr><th>Quy tắc</th><th>Mô tả</th><th>Mức</th>")
                .append("<th class=\"num\">Lần xét</th><th class=\"num\">Vi phạm</th><th class=\"num\">Đã miễn</th>")
                .append("<th class=\"num\">Tuân thủ</th></tr></thead>\n<tbody>\n");
        Map<String, ProcessReport.RuleInfo> info = new LinkedHashMap<>();
        r.rules().forEach(x -> info.put(x.id(), x));
        for (ProcessReport.RuleCompliance c : r.ruleCompliance()) {
            ProcessReport.RuleInfo ri = info.get(c.ruleId());
            h.append("<tr><td><code>").append(esc(c.ruleId())).append("</code></td><td>")
                    .append(esc(ri == null ? "" : ri.description())).append(" <span class=\"small\">")
                    .append(esc(ri == null ? "" : ri.type())).append("</span></td><td>").append(esc(c.severity().label))
                    .append("</td><td class=\"num\">").append(c.opportunities()).append("</td><td class=\"num\">")
                    .append(c.findings()).append("</td><td class=\"num\">").append(c.waived()).append("</td>")
                    .append(cell(c.compliance(), null)).append("</tr>\n");
        }
        h.append("</tbody>\n</table>\n");

        List<String> ruleIds = r.ruleCompliance().stream().filter(c -> c.opportunities() > 0)
                .map(ProcessReport.RuleCompliance::ruleId).toList();
        h.append("<h3>Theo người và quy tắc</h3>\n<p class=\"small\">Mỗi ô: tỉ lệ tuân thủ (vi phạm / lần xét).")
                .append("<span class=\"swatch\" style=\"background:var(--ok-bg)\"></span>từ 90%")
                .append("<span class=\"swatch\" style=\"background:var(--mid-bg)\"></span>70–90%")
                .append("<span class=\"swatch\" style=\"background:var(--bad-bg)\"></span>dưới 70%</p>\n")
                .append("<div class=\"wide\"><table>\n<thead><tr><th>Thành viên</th>");
        for (String id : ruleIds) {
            h.append("<th class=\"num\"><code>").append(esc(id)).append("</code></th>");
        }
        h.append("<th class=\"num\">Tổng (tham khảo)</th></tr></thead>\n<tbody>\n");
        Map<String, ProcessReport.Tally> tallies = new TreeMap<>();
        r.tallies().forEach(t -> tallies.put(t.memberId() + "\u0000" + t.ruleId(), t));
        for (ProcessReport.MemberCompliance m : r.memberCompliance()) {
            h.append("<tr><td>").append(esc(names.getOrDefault(m.memberId(), m.memberId())));
            if (m.critical() > 0) {
                h.append(" <span class=\"warn\">").append(m.critical()).append(" nghiêm trọng</span>");
            }
            h.append("</td>");
            for (String id : ruleIds) {
                ProcessReport.Tally t = tallies.get(m.memberId() + "\u0000" + id);
                h.append(t == null ? "<td class=\"num c-na\">–</td>"
                        : cell(t.compliance(), t.findings() + " / " + t.opportunities()
                        + (t.waived() > 0 ? ", " + t.waived() + " đã miễn" : "")));
            }
            h.append(cell(m.compliance(), null)).append("</tr>\n");
        }
        h.append("</tbody>\n</table></div>\n");

        collaboration(h, r, names);
        aiReviews(h, r, names, webUrl);
        exceptions(h, r.exceptions(), names, webUrl);
        if (!r.manualChecks().isEmpty()) {
            h.append("<h3>Cần người kiểm tra</h3>\n<p class=\"small\">Quy ước của nhóm mà công cụ không kiểm tra được từ lịch sử git.</p>\n<ul class=\"reasons\">\n");
            r.manualChecks().forEach(c -> h.append("<li>☐ ").append(esc(c)).append("</li>\n"));
            h.append("</ul>\n");
        }
        weeks(h, r);
        findings(h, r, names, webUrl);

        h.append("<h3>Phiên bản policy</h3>\n<table>\n<thead><tr><th class=\"num\">Phiên bản</th><th>Tên</th>")
                .append("<th>Hiệu lực từ</th><th>Commit</th><th>SHA-256</th></tr></thead>\n<tbody>\n");
        for (ProcessReport.PolicyVersion v : r.policies()) {
            h.append("<tr><td class=\"num\">").append(v.version()).append("</td><td>").append(esc(v.name()))
                    .append("</td><td>").append(v.from() == null ? "đầu lịch sử" : DATE.format(Instant.parse(v.from())))
                    .append("</td><td>").append(v.commit() == null ? "file ngoài repo" : subject(Subject.commit(v.commit()), webUrl))
                    .append("</td><td><code>").append(esc(v.sha256().substring(0, 12))).append("</code></td></tr>\n");
        }
        h.append("</tbody>\n</table>\n");
        if (!r.notes().isEmpty()) {
            h.append("<ul class=\"reasons\">\n");
            r.notes().forEach(n -> h.append("<li>").append(esc(n)).append("</li>\n"));
            h.append("</ul>\n");
        }
    }

    /** Đề nghị miễn trừ, kèm đoạn YAML để người duyệt chép vào file quy tắc. */
    static void exceptions(StringBuilder h, List<ExceptionRequest> list, Map<String, String> names, String webUrl) {
        if (list.isEmpty()) {
            return;
        }
        h.append("<h3>Đề nghị miễn trừ</h3>\n<p class=\"small\">Người viết commit ghi <code>Process-Exception</code>. Vi phạm vẫn tính ")
                .append("cho tới khi người duyệt chép dòng miễn trừ vào khối <code>waivers</code> của file quy tắc.</p>\n")
                .append("<div class=\"wide\"><table>\n<thead><tr><th>Quy tắc</th><th>Thành viên</th><th>Commit</th><th>Lý do</th>")
                .append("<th>Trạng thái</th><th>Dòng miễn trừ</th></tr></thead>\n<tbody>\n");
        for (ExceptionRequest x : list) {
            h.append("<tr><td><code>").append(esc(x.ruleId())).append("</code></td><td>")
                    .append(esc(names.getOrDefault(x.memberId(), x.memberId()))).append("</td><td>")
                    .append(subject(com.contriblens.process.Subject.commit(x.commit()), webUrl)).append("</td><td>").append(esc(x.reason()))
                    .append("</td><td>").append(esc(x.status().label)).append("</td><td>");
            if (x.status() == ExceptionRequest.Status.PENDING) {
                h.append("<code>- {rule: ").append(esc(x.ruleId())).append(", commit: ").append(esc(yaml(x.commit().substring(0, 10))))
                        .append(", reason: ").append(esc(yaml(x.reason()))).append(", approved_by: \"\"}</code>");
            }
            h.append("</td></tr>\n");
        }
        h.append("</tbody>\n</table></div>\n");
    }

    /** Chuỗi trong nháy kép, hợp lệ cả trong JSON lẫn YAML. */
    private static String yaml(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void aiReviews(StringBuilder h, ProcessReport r, Map<String, String> names, String webUrl) {
        if (r.aiReviews().isEmpty()) {
            return;
        }
        List<AiReview> shown = r.aiReviews().stream().filter(a -> !"pass".equals(a.verdict())).toList();
        h.append("<h3>AI đánh giá, cần người xác nhận</h3>\n<div class=\"note\">Đây là gợi ý của AI (")
                .append(esc(r.aiReviews().get(0).model())).append("), <b>không tính là vi phạm và không vào tỉ lệ tuân thủ</b> cho tới khi có người xác nhận. ")
                .append("Đã đánh giá ").append(r.aiReviews().size()).append(" mục, ").append(r.aiReviews().size() - shown.size())
                .append(" mục AI cho là đạt.");
        long decided = r.aiReviews().stream().filter(a -> a.decision() != null).count();
        if (decided > 0) {
            long agreed = r.aiReviews().stream().filter(a -> a.decision() != null && a.decision().confirmed()).count();
            h.append(" Người duyệt đã xem ").append(decided).append(" mục và đồng ý với AI ").append(agreed).append(" mục.");
        }
        h.append("</div>\n");
        if (shown.isEmpty()) {
            return;
        }
        h.append("<div class=\"wide\"><table>\n<thead><tr><th>Quy tắc</th><th>Thành viên</th><th>Đối tượng</th>")
                .append("<th>Kết luận</th><th>Lý do và trích dẫn</th></tr></thead>\n<tbody>\n");
        for (AiReview a : shown) {
            h.append("<tr><td><code>").append(esc(a.ruleId())).append("</code></td><td>")
                    .append(esc(names.getOrDefault(a.memberId(), a.memberId()))).append("</td><td>")
                    .append(subject(a.subject(), webUrl)).append("</td><td>")
                    .append("fail".equals(a.verdict()) ? "Chưa đạt" : "Không chắc")
                    .append(a.decision() == null ? "" : "<br><span class=\"small\">" + esc(a.decision().by())
                            + (a.decision().confirmed() ? " đã xác nhận" : " đã bác bỏ") + "</span>").append("</td><td>").append(esc(a.reason()));
            a.quotes().forEach(q -> h.append("<br><span class=\"small\">“").append(esc(q)).append("”</span>"));
            h.append("</td></tr>\n");
        }
        h.append("</tbody>\n</table></div>\n");
    }

    private static void collaboration(StringBuilder h, ProcessReport r, Map<String, String> names) {
        if (r.collaboration().isEmpty()) {
            return;
        }
        h.append("<h3>Phối hợp trên GitHub</h3>\n<p class=\"small\">Số đếm để đọc cùng điểm đóng góp, không quy ra điểm và ")
                .append("không cộng vào tổng. \"Có nhận xét\" không tính lượt chỉ bấm duyệt hay \"LGTM\".</p>\n")
                .append("<div class=\"wide\"><table>\n<thead><tr><th>Thành viên</th><th class=\"num\">PR đã mở</th>")
                .append("<th class=\"num\">PR được merge</th><th class=\"num\">PR đã review</th>")
                .append("<th class=\"num\">trong đó có nhận xét</th><th class=\"num\">Nhận xét trên code</th>")
                .append("<th class=\"num\">Issue đóng bằng PR</th></tr></thead>\n<tbody>\n");
        for (Collaboration c : r.collaboration()) {
            h.append("<tr><td>").append(esc(names.getOrDefault(c.memberId(), c.memberId()))).append("</td>");
            for (int n : new int[]{c.pullsOpened(), c.pullsMerged(), c.pullsReviewed(), c.pullsReviewedInDepth(),
                    c.reviewComments(), c.issuesClosed()}) {
                h.append("<td class=\"num\">").append(n).append("</td>");
            }
            h.append("</tr>\n");
        }
        h.append("</tbody>\n</table></div>\n");
    }

    static String cell(Double compliance, String title) {
        if (compliance == null) {
            return "<td class=\"num c-na\">–</td>";
        }
        String cls = compliance >= 0.9 ? "c-ok" : compliance >= 0.7 ? "c-mid" : "c-bad";
        return "<td class=\"num " + cls + "\"" + (title == null ? "" : " title=\"" + esc(title) + "\"") + ">"
                + String.format(Locale.ROOT, "%.0f%%", 100 * compliance)
                + (title == null ? "" : " <span class=\"small\">(" + esc(title.split(",")[0]) + ")</span>") + "</td>";
    }

    /** Số vi phạm chưa miễn theo tuần (thứ Hai đầu tuần, giờ Việt Nam). */
    private static void weeks(StringBuilder h, ProcessReport r) {
        Map<LocalDate, Integer> byWeek = new TreeMap<>();
        for (Finding f : r.findings()) {
            if (!f.waived()) {
                LocalDate d = Instant.parse(f.at()).atZone(ZONE).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                byWeek.merge(d, 1, Integer::sum);
            }
        }
        if (byWeek.isEmpty()) {
            return;
        }
        LocalDate first = byWeek.keySet().iterator().next();
        LocalDate last = ((TreeMap<LocalDate, Integer>) byWeek).lastKey();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusWeeks(1)) {
            byWeek.putIfAbsent(d, 0);
        }
        int max = byWeek.values().stream().mapToInt(Integer::intValue).max().orElse(1);
        int n = byWeek.size();
        int bar = 14;
        int gap = 4;
        int left = 36;
        int height = 120;
        int width = left + n * (bar + gap) + 8;
        h.append("<h3>Vi phạm theo tuần</h3>\n<svg class=\"weeks\" viewBox=\"0 0 ").append(width).append(' ')
                .append(height + 24).append("\" role=\"img\" aria-label=\"Số vi phạm chưa miễn theo tuần\">\n")
                .append("<line x1=\"").append(left).append("\" y1=\"").append(height).append("\" x2=\"").append(width)
                .append("\" y2=\"").append(height).append("\"/>\n")
                .append("<text x=\"").append(left - 6).append("\" y=\"14\" text-anchor=\"end\">").append(max).append("</text>\n")
                .append("<text x=\"").append(left - 6).append("\" y=\"").append(height).append("\" text-anchor=\"end\">0</text>\n");
        int i = 0;
        for (var e : byWeek.entrySet()) {
            int x = left + i * (bar + gap) + gap;
            int bh = e.getValue() == 0 ? 0 : Math.max(2, Math.round((height - 10f) * e.getValue() / max));
            if (bh > 0) {
                h.append("<rect class=\"bar\" x=\"").append(x).append("\" y=\"").append(height - bh).append("\" width=\"")
                        .append(bar).append("\" height=\"").append(bh).append("\" rx=\"2\"><title>Tuần ")
                        .append(DAY.format(e.getKey())).append(": ").append(e.getValue()).append(" vi phạm</title></rect>\n");
            }
            if (i == 0 || i == n - 1) {
                h.append("<text x=\"").append(x + bar / 2).append("\" y=\"").append(height + 16).append("\" text-anchor=\"")
                        .append(i == 0 ? "start" : "end").append("\">").append(DAY.format(e.getKey())).append("</text>\n");
            }
            i++;
        }
        h.append("</svg>\n<details><summary class=\"small\">Bảng số liệu theo tuần</summary>\n<table>\n<thead><tr>")
                .append("<th>Tuần bắt đầu</th><th class=\"num\">Vi phạm</th></tr></thead>\n<tbody>\n");
        byWeek.forEach((d, c) -> h.append("<tr><td>").append(DAY.format(d)).append("</td><td class=\"num\">").append(c)
                .append("</td></tr>\n"));
        h.append("</tbody>\n</table>\n</details>\n");
    }

    private static void findings(StringBuilder h, ProcessReport r, Map<String, String> names, String webUrl) {
        h.append("<h3>Danh sách vi phạm (").append(r.findings().size()).append(")</h3>\n");
        if (r.findings().isEmpty()) {
            h.append("<p>Không có vi phạm.</p>\n");
            return;
        }
        TreeSet<String> members = new TreeSet<>(Comparator.comparing(id -> names.getOrDefault(id, id)));
        TreeSet<String> rules = new TreeSet<>();
        r.findings().forEach(f -> {
            members.add(f.memberId());
            rules.add(f.ruleId());
        });
        h.append("<div class=\"filters\" id=\"process-filters\">Người <select><option value=\"\">tất cả</option>");
        members.forEach(m -> h.append("<option value=\"").append(esc(m)).append("\">").append(esc(names.getOrDefault(m, m))).append("</option>"));
        h.append("</select>Quy tắc <select><option value=\"\">tất cả</option>");
        rules.forEach(x -> h.append("<option>").append(esc(x)).append("</option>"));
        h.append("</select>Mức <select><option value=\"\">tất cả</option>");
        for (Severity s : Severity.values()) {
            h.append("<option value=\"").append(s.id()).append("\">").append(esc(s.label)).append("</option>");
        }
        h.append("</select></div>\n");
        if (r.findings().size() > PRINTED) {
            h.append("<p class=\"small print-only\">Bản in chỉ có ").append(PRINTED)
                    .append(" vi phạm nặng nhất theo bộ lọc đang chọn. Xem đủ trong file HTML.</p>\n");
        }
        h.append("<div class=\"wide\"><table id=\"process-findings\">\n<thead><tr><th>Thời điểm</th><th>Mức</th>")
                .append("<th>Quy tắc</th><th>Người</th><th>Đối tượng</th><th>Vi phạm và bằng chứng</th></tr></thead>\n<tbody>\n");
        for (Finding f : r.findings()) {
            h.append("<tr data-member=\"").append(esc(f.memberId())).append("\" data-rule=\"").append(esc(f.ruleId()))
                    .append("\" data-severity=\"").append(f.severity().id()).append("\"><td class=\"num\">")
                    .append(DATE.format(Instant.parse(f.at()))).append("</td><td class=\"sev-").append(f.severity().id())
                    .append("\">").append(esc(f.severity().label)).append("</td><td><code>").append(esc(f.ruleId()))
                    .append("</code>");
            if (r.policies().size() > 1) {
                h.append(" <span class=\"small\">v").append(f.policyVersion()).append("</span>");
            }
            h.append("</td><td>").append(esc(names.getOrDefault(f.memberId(), f.memberId()))).append("</td><td>")
                    .append(subject(f.subject(), webUrl)).append("</td><td>").append(esc(f.message()));
            if (f.waived()) {
                h.append(" <span class=\"warn\">đã miễn: ").append(esc(f.waiver().reason()));
                if (f.waiver().approvedBy() != null) {
                    h.append(" (").append(esc(f.waiver().approvedBy())).append(")");
                }
                h.append("</span>");
            }
            h.append("<ul class=\"reasons\">");
            f.evidence().forEach((k, v) -> h.append("<li><code>").append(esc(k)).append("</code>: ").append(esc(v)).append("</li>"));
            h.append("</ul></td></tr>\n");
        }
        h.append("</tbody>\n</table></div>\n<script>\n(() => {\n")
                .append("  const sel = [...document.querySelectorAll('#process-filters select')];\n")
                .append("  const keys = ['member', 'rule', 'severity'];\n")
                .append("  const apply = () => {\n    let shown = 0;\n")
                .append("    document.querySelectorAll('#process-findings tbody tr').forEach(tr => {\n")
                .append("      tr.hidden = !sel.every((s, i) => !s.value || tr.dataset[keys[i]] === s.value);\n")
                .append("      tr.classList.toggle('more', !tr.hidden && ++shown > ").append(PRINTED).append(");\n    });\n  };\n")
                .append("  sel.forEach(s => s.addEventListener('change', apply));\n  apply();\n})();\n</script>\n");
    }

    static String subject(Subject s, String webUrl) {
        return switch (s.kind()) {
            case COMMIT -> webUrl == null ? "<code>" + esc(s.id().substring(0, 7)) + "</code>"
                    : "<a href=\"" + esc(webUrl + "/commit/" + s.id()) + "\"><code>" + esc(s.id().substring(0, 7)) + "</code></a>";
            case BRANCH -> "nhánh <code>" + esc(s.id()) + "</code>";
            case MEMBER -> "thành viên";
            case PULL_REQUEST -> webUrl == null ? "PR #" + esc(s.id())
                    : "<a href=\"" + esc(webUrl + "/pull/" + s.id()) + "\">PR #" + esc(s.id()) + "</a>";
            case ISSUE -> webUrl == null ? "issue #" + esc(s.id())
                    : "<a href=\"" + esc(webUrl + "/issues/" + s.id()) + "\">issue #" + esc(s.id()) + "</a>";
        };
    }
}
