package com.contriblens.core.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Phần trăm của một thành viên theo từng cách đo, so với cả nhóm (không tính bot).
 *
 * @param commitsPct theo số commit
 * @param linesPct theo số dòng thêm/xóa, không lọc gì
 * @param blamePct theo {@code git blame} thường ở HEAD
 * @param volumePct ContribLens: khối lượng code chính
 * @param uiPct ContribLens: giao diện (thẻ JSX, thuộc tính trình bày, CSS)
 * @param survivalPct ContribLens: dòng code còn sống ở HEAD
 * @param testsPct ContribLens: kiểm thử
 * @param docsPct ContribLens: tài liệu
 * @param dataPct ContribLens: dữ liệu mẫu (SQL INSERT, file dịch, file dữ liệu)
 * @param cleanupPct ContribLens: dọn dẹp, phần code và dòng bị xóa mà không viết gì thay vào (không tính điểm)
 * @param aiAssistedPct phần trăm điểm của chính người này đến từ commit có dấu vết trợ lý AI;
 *                      0 không có nghĩa là không dùng AI, chỉ là không thấy dấu vết
 * @param flags cảnh báo cần người xem xét, không phải kết luận
 */
public record MemberSummary(String id, String name, boolean bot, double commitsPct, double linesPct, double blamePct,
                            double volumePct, double uiPct, double survivalPct, double testsPct, double docsPct,
                            double dataPct, double cleanupPct, double aiAssistedPct, List<String> flags) {

    /**
     * Tỉ lệ giữa phần trăm theo dòng và phần trăm khối lượng cộng giao diện và dọn dẹp từ đó trở lên thì gắn cờ nghi
     * thổi phồng. Tính cả dọn dẹp vì số dòng đếm cả dòng xóa: người chủ yếu xóa code cũ không phải thổi phồng.
     */
    public static final double INFLATION_RATIO = 3.0;
    /** Không gắn cờ cho người có phần trăm theo dòng nhỏ hơn mức này: chênh lệch nhỏ không đáng xem. */
    public static final double INFLATION_MIN_LINES_PCT = 10.0;

    public static final String FLAG_INFLATED = "Nghi thổi phồng";

    public static List<MemberSummary> of(AnalysisReport r) {
        List<MemberSummary> result = new ArrayList<>();
        for (MemberReport m : r.members()) {
            double lines = r.share(m, x -> x.baselines().linesChanged());
            double volume = r.share(m, x -> x.contribution().volume());
            double code = r.share(m, x -> x.contribution().volume() + x.contribution().ui() + x.contribution().cleanup());
            List<String> flags = new ArrayList<>();
            if (!m.member().bot() && lines >= INFLATION_MIN_LINES_PCT && lines > INFLATION_RATIO * code) {
                flags.add(FLAG_INFLATED + String.format(java.util.Locale.ROOT,
                        ": %.0f%% số dòng nhưng chỉ %.0f%% khối lượng code, giao diện và dọn dẹp", lines, code));
            }
            result.add(new MemberSummary(m.id(), m.member().displayName(), m.member().bot(),
                    r.share(m, x -> x.baselines().commits()), lines,
                    r.share(m, x -> x.baselines().blameLines()), volume,
                    r.share(m, x -> x.contribution().ui()),
                    r.share(m, x -> x.survivingLines()),
                    r.share(m, x -> x.contribution().tests()),
                    r.share(m, x -> x.contribution().docs()),
                    r.share(m, x -> x.contribution().data()),
                    r.share(m, x -> x.contribution().cleanup()),
                    m.contribution().total() <= 0 ? 0 : 100.0 * m.aiAssisted().total() / m.contribution().total(),
                    List.copyOf(flags)));
        }
        result.sort(Comparator.comparing(MemberSummary::bot).thenComparing(Comparator.comparingDouble(MemberSummary::volumePct).reversed()));
        return result;
    }
}
