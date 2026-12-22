package com.contriblens.llm;

import java.util.Map;
import java.util.Optional;

/**
 * Giá theo bảng giá Claude API ngày 22/12/2026, USD cho một triệu token. Chỉ để ước tính: giá có thể đổi, và nền tảng khác
 * (Bedrock, Vertex AI) có giá riêng.
 */
public record Prices(double input, double output) {

    private static final Map<String, Prices> KNOWN = Map.of(
            "claude-opus-5-6", new Prices(4, 20),
            "claude-opus-5-5", new Prices(4, 20),
            "claude-sonnet-5-6", new Prices(2, 10),
            "claude-haiku-5-5", new Prices(0.10, 0.50));

    public static Optional<Prices> of(String model) {
        return Optional.ofNullable(KNOWN.get(model));
    }

    public double cost(long inputTokens, long outputTokens) {
        return (inputTokens * input + outputTokens * output) / 1e6;
    }

    /** Ước tính số token: khoảng 2,5 ký tự một token, làm tròn lên. */
    public static long tokens(String text) {
        return (long) Math.ceil(text.length() / 2.5);
    }

    /** Chi phí tối đa của một câu hỏi, coi như model dùng hết {@code maxTokens}. */
    public double atMost(Llm.Question q) {
        return cost(tokens(q.system()) + tokens(q.user()) + tokens(q.schema().toString()), q.maxTokens());
    }
}
