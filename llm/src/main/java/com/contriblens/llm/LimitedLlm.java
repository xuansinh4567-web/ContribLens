package com.contriblens.llm;

import java.util.OptionalDouble;

/** Chặn số lần gọi model trong một lần chạy. Đặt dưới {@link CachedLlm} để câu trả lời có sẵn không bị tính. */
public final class LimitedLlm implements Llm {

    private final Llm delegate;
    private final int maxCalls;
    private int calls;
    private long inputTokens;
    private long outputTokens;

    public LimitedLlm(Llm delegate, int maxCalls) {
        this.delegate = delegate;
        this.maxCalls = maxCalls;
    }

    @Override
    public String model() {
        return delegate.model();
    }

    @Override
    public synchronized int remaining() {
        return maxCalls - calls;
    }

    @Override
    public synchronized Answer ask(Question q) {
        if (calls >= maxCalls) {
            return Answer.failed(Status.SKIPPED, "đã dùng hết " + maxCalls + " lần gọi AI cho phép");
        }
        calls++;
        Answer a = delegate.ask(q);
        inputTokens += a.inputTokens();
        outputTokens += a.outputTokens();
        return a;
    }

    public synchronized int calls() {
        return calls;
    }

    /** Chi phí thật theo số token API báo về, hoặc rỗng nếu không biết giá của model. */
    public synchronized OptionalDouble cost() {
        return Prices.of(model()).map(p -> OptionalDouble.of(p.cost(inputTokens, outputTokens)))
                .orElse(OptionalDouble.empty());
    }
}
