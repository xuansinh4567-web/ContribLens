package com.contriblens.process;

import com.contriblens.process.policy.RuleSpec;

import java.util.List;
import java.util.function.Consumer;

/**
 * Chỗ cắm phần AI đánh giá (module {@code llm}), để bộ kiểm tra quy trình không phụ thuộc nhà cung cấp AI và chạy đủ khi
 * không có AI.
 */
public interface AiEvaluator {

    /**
     * Đánh giá một quy tắc {@code llm-judge} trên các đối tượng thuộc khoảng hiệu lực của {@code ctx}.
     *
     * @param notes ghi chú cho báo cáo: đã gửi gì, cho model nào, bao nhiêu lần
     */
    List<AiReview> evaluate(RuleContext ctx, RuleSpec spec, Consumer<String> notes);
}
