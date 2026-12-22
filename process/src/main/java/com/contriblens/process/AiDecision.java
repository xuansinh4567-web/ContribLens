package com.contriblens.process;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.List;

/**
 * Người xác nhận hoặc bác bỏ một kết luận của AI. Lưu trong {@link #FILE} của repo, nên ai duyệt và duyệt lúc nào đều có
 * trong lịch sử git. Sau khi có người quyết định, kết quả mới tính vào tỉ lệ tuân thủ.
 *
 * @param at thời điểm (ISO-8601) của commit hoặc pull request được đánh giá
 * @param verdict kết luận của AI lúc được duyệt: {@code pass} hoặc {@code fail}. AI đổi kết luận thì quyết định cũ không áp dụng
 * @param confirmed {@code true} nếu người duyệt đồng ý với AI
 * @param by tên người duyệt
 */
public record AiDecision(String ruleId, Subject subject, String memberId, String at, String verdict, String reason,
                         boolean confirmed, String by, String note) {

    public static final String FILE = ".contriblens-ai-reviews.json";

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private record Doc(List<AiDecision> decisions) {
    }

    /** Kết luận cuối cùng của người duyệt là chưa đạt. */
    public boolean violation() {
        return "fail".equals(verdict) == confirmed;
    }

    public boolean covers(AiReview r) {
        return sameItem(r) && verdict.equals(r.verdict());
    }

    /** Cùng quy tắc, đối tượng và người, không xét kết luận. */
    public boolean sameItem(AiReview r) {
        return ruleId.equals(r.ruleId()) && subject.equals(r.subject()) && memberId.equals(r.memberId());
    }

    public static List<AiDecision> parse(String json) throws JsonProcessingException {
        Doc d = MAPPER.readValue(json, Doc.class);
        if (d == null || d.decisions() == null) {
            return List.of();
        }
        for (AiDecision a : d.decisions()) {
            if (a == null || a.ruleId() == null || a.subject() == null || a.memberId() == null || a.at() == null || a.by() == null
                    || a.by().isBlank() || !List.of("pass", "fail").contains(a.verdict())) {
                throw new com.fasterxml.jackson.databind.JsonMappingException(null, "một quyết định thiếu trường bắt buộc");
            }
            java.time.Instant.parse(a.at());
        }
        return List.copyOf(d.decisions());
    }

    public static String write(List<AiDecision> decisions) {
        try {
            return MAPPER.writeValueAsString(new Doc(decisions)) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
