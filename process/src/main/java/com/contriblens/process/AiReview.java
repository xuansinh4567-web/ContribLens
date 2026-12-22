package com.contriblens.process;

import java.util.List;

/**
 * Một lần AI đánh giá theo quy tắc {@code llm-judge}. Chỉ là gợi ý cần người xác nhận: không tính là vi phạm và không vào
 * tỉ lệ tuân thủ.
 *
 * @param at thời điểm (ISO-8601) của commit, pull request hoặc lượt review
 * @param verdict {@code pass}, {@code fail} hoặc {@code uncertain}
 * @param quotes trích đoạn AI dựa vào, đã kiểm tra là có thật trong nội dung được chấm
 * @param reason giải thích của AI, hoặc lý do không kết luận được
 */
public record AiReview(String ruleId, Subject subject, String memberId, String at, String verdict, List<String> quotes,
                       String reason, String model) {

    public AiReview {
        quotes = List.copyOf(quotes);
    }
}
