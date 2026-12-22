package com.contriblens.process.weekly;

import com.contriblens.core.analysis.Contribution;
import com.contriblens.process.AiReview;
import com.contriblens.process.ExceptionRequest;
import com.contriblens.process.Finding;
import com.contriblens.process.ProcessReport.MemberInfo;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.List;

/**
 * Bản tin của một tuần. Cùng repo, cùng tuần và cùng bản tin trước thì luôn cho cùng kết quả.
 *
 * @param week mã tuần ISO, vd. {@code 2026-W51}
 * @param from thứ Hai, {@code to} là Chủ nhật (ISO-8601)
 * @param head commit đầu nhánh lúc chạy; bản tin sau dùng nó để biết lịch sử có bị viết lại không
 * @param previousWeek tuần của bản tin trước đã dùng để so, {@code null} nếu không có
 * @param weeks số liệu của tuần này và các tuần trước, cũ trước
 * @param findings vi phạm chưa miễn trong tuần, kể cả của commit cũ mới được đưa lên nhánh
 */
public record WeeklyReport(String week, String from, String to, String branch, String head, String previousWeek,
                           String algorithmVersion, String engineVersion, List<MemberInfo> members, List<WeekStats> weeks,
                           List<Flag> flags, List<Finding> findings, List<ExceptionRequest> exceptions,
                           List<AiReview> aiReviews, List<String> notes) {

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).setSerializationInclusion(JsonInclude.Include.ALWAYS);

    /**
     * @param pullsMerged số pull request được merge trong tuần, {@code null} khi không có dữ liệu GitHub
     * @param pullsUnreviewed số pull request trong đó không có review của người khác trước khi merge
     */
    public record WeekStats(String week, List<MemberWeek> members, Integer pullsMerged, Integer pullsUnreviewed) {
    }

    /**
     * @param lines số dòng thêm và xóa, không lọc gì
     * @param compliance tỉ lệ tuân thủ của riêng tuần đó, {@code null} nếu không có gì để xét
     */
    public record MemberWeek(String memberId, int commits, long lines, Contribution contribution, int opportunities,
                             int findings, Double compliance) {
    }

    /**
     * Dấu hiệu cần người xem lại, không phải kết luận.
     *
     * @param memberId {@code null} nếu nói về cả nhóm
     * @param urgent nên xử lý ngay, không đợi buổi họp sau
     */
    public record Flag(Type type, String memberId, String message, boolean urgent) {

        public enum Type {
            CRITICAL("Vi phạm nghiêm trọng", "Đổi khóa hoặc mật khẩu ngay: xóa khỏi code không đủ vì nó vẫn còn trong lịch sử git."),
            HISTORY_REWRITTEN("Lịch sử bị viết lại", "Hỏi nhóm ai đã force-push và vì sao; so với bản tin tuần trước."),
            SILENT("Im lặng", "Hỏi thăm trước khi kết luận: có thể bạn đó làm việc ngoài git hoặc chưa push."),
            CRAMMING("Dồn hạn", "Nhắc nhóm chia nhỏ việc và push đều hơn."),
            COMPLIANCE_DROP("Tuân thủ giảm", "Xem các vi phạm trong tuần của bạn đó, có thể nhóm vừa đổi cách làm."),
            REVIEW_SKIPPED("Bỏ qua review", "Nhắc nhóm xin review trước khi merge."),
            INFLATED("Nghi thổi phồng", "Xem các commit nhiều dòng trong tuần; thường do định dạng lại code hoặc file sinh tự động."),
            LOAD("Lệch tải", "Không phải lỗi, chỉ là gợi ý để nhóm chia lại việc."),
            UNKNOWN_IDENTITY("Danh tính lạ", "Nhờ nhóm ghép email này vào file alias.");

            public final String label;
            public final String suggestion;

            Type(String label, String suggestion) {
                this.label = label;
                this.suggestion = suggestion;
            }
        }
    }

    public WeeklyReport {
        members = List.copyOf(members);
        weeks = List.copyOf(weeks);
        flags = List.copyOf(flags);
        findings = List.copyOf(findings);
        exceptions = List.copyOf(exceptions);
        aiReviews = List.copyOf(aiReviews);
        notes = List.copyOf(notes);
    }

    public String json() {
        try {
            return MAPPER.writeValueAsString(this) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public String name(String memberId) {
        return members.stream().filter(m -> m.id().equals(memberId)).map(MemberInfo::name).findFirst().orElse(memberId);
    }
}
