package com.contriblens.process;

import java.util.List;

/**
 * Một lần AI đánh giá theo quy tắc {@code llm-judge}. Chỉ là gợi ý: không tính là vi phạm và không vào tỉ lệ tuân thủ cho
 * tới khi có người quyết định.
 *
 * @param at thời điểm (ISO-8601) của commit, pull request hoặc lượt review
 * @param verdict {@code pass}, {@code fail} hoặc {@code uncertain}
 * @param quotes trích đoạn AI dựa vào, đã kiểm tra là có thật trong nội dung được chấm
 * @param reason giải thích của AI, hoặc lý do không kết luận được
 * @param decision quyết định của người duyệt, {@code null} nếu chưa có
 */
public record AiReview(String ruleId, Subject subject, String memberId, String at, String verdict, List<String> quotes,
                       String reason, String model, AiDecision decision) {

    public AiReview(String ruleId, Subject subject, String memberId, String at, String verdict, List<String> quotes,
                    String reason, String model) {
        this(ruleId, subject, memberId, at, verdict, quotes, reason, model, null);
    }

    AiReview withDecision(AiDecision d) {
        return new AiReview(ruleId, subject, memberId, at, verdict, quotes, reason, model, d);
    }

    public AiReview {
        quotes = List.copyOf(quotes);
    }
}
