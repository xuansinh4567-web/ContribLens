package com.contriblens.llm;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Model giả: trả lời theo hàm cho trước và ghi lại mọi câu hỏi. */
final class FakeLlm implements Llm {

    final List<Question> asked = new ArrayList<>();
    private final Function<Question, String> answers;

    FakeLlm(Function<Question, String> answers) {
        this.answers = answers;
    }

    public String model() {
        return "claude-opus-5-6";
    }

    public Answer ask(Question q) {
        asked.add(q);
        String json = answers.apply(q);
        try {
            return json == null ? Answer.failed(Status.REFUSED, "model từ chối trả lời")
                    : Answer.ok(new ObjectMapper().readTree(json), 1000, 100);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
