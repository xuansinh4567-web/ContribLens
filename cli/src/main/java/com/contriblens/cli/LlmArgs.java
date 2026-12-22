package com.contriblens.cli;

import com.contriblens.llm.CachedLlm;
import com.contriblens.llm.ClaudeLlm;
import com.contriblens.llm.Judge;
import com.contriblens.llm.LimitedLlm;
import com.contriblens.llm.Llm;
import com.contriblens.process.AiEvaluator;
import com.contriblens.process.AiReview;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Tùy chọn cho phép dùng AI. Không có {@code --allow-llm} thì không có gì được gửi đi, kể cả khi policy bật {@code llm}.
 *
 * @param maxCalls số lần gọi model nhiều nhất trong một lần chạy; câu trả lời đã có trong cache không tính
 */
record LlmArgs(boolean allow, int maxCalls) {

    static final int DEFAULT_MAX_CALLS = 50;
    static final LlmArgs OFF = new LlmArgs(false, DEFAULT_MAX_CALLS);

    static final String USAGE = """
              --allow-llm           cho phép gửi dữ liệu cho AI để đánh giá các quy tắc llm-judge (policy cũng phải
                                    có llm.enabled: true). Tính phí vào tài khoản Claude API của bạn
              --max-llm-calls <n>   số lần gọi AI nhiều nhất mỗi lần chạy (mặc định 50)
            """;

    /** Đọc tùy chọn AI ở vị trí {@code i}; trả về chỉ số cuối đã dùng, hoặc -1 nếu không phải tùy chọn AI. */
    static final class Builder {
        private boolean allow;
        private int maxCalls = DEFAULT_MAX_CALLS;

        int accept(List<String> args, int i) {
            switch (args.get(i)) {
                case "--allow-llm" -> allow = true;
                case "--max-llm-calls" -> {
                    String v = i + 1 < args.size() ? args.get(++i) : "";
                    if (!v.matches("\\d{1,6}")) {
                        throw new IllegalArgumentException("--max-llm-calls cần một số nguyên từ 0");
                    }
                    maxCalls = Integer.parseInt(v);
                }
                default -> {
                    return -1;
                }
            }
            return i;
        }

        LlmArgs build() {
            return new LlmArgs(allow, maxCalls);
        }
    }

    /** Model gọi API thật. Khóa lấy từ môi trường hoặc phiên {@code ant auth login}, không nhận qua tham số. */
    static final Function<String, Llm> CLAUDE = ClaudeLlm::fromEnv;

    /** Phần AI đánh giá cho {@code process}, hoặc {@code null} khi không cho phép. Mọi quy tắc dùng chung một giới hạn. */
    AiEvaluator evaluator(Function<String, Llm> models, PrintStream err) {
        if (!allow) {
            return null;
        }
        Map<String, LimitedLlm> byModel = new HashMap<>();
        Judge judge = new Judge(m -> cached(byModel.computeIfAbsent(m, k -> limited(models, k))),
                s -> err.println("  AI: " + s));
        return (ctx, spec, notes) -> {
            List<AiReview> reviews = judge.evaluate(ctx, spec, notes);
            byModel.values().forEach(l -> report(l, err));
            return reviews;
        };
    }

    LimitedLlm limited(Function<String, Llm> models, String model) {
        return new LimitedLlm(models.apply(model), maxCalls);
    }

    static Llm cached(Llm llm) {
        return new CachedLlm(llm, Path.of(System.getProperty("user.home"), ".contriblens", "llm"));
    }

    static void report(LimitedLlm llm, PrintStream err) {
        if (llm.calls() > 0) {
            err.println("  AI: tổng cộng đã gọi " + llm.calls() + " lần" + (llm.cost().isEmpty() ? ""
                    : String.format(Locale.ROOT, ", chi phí khoảng %.3f USD", llm.cost().getAsDouble())) + ".");
        }
    }
}
