package com.contriblens.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;

/** Gọi Claude API bằng SDK Java chính thức, bắt câu trả lời theo JSON schema (structured outputs). */
public final class ClaudeLlm implements Llm {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String model;
    private final AnthropicClient client;

    /** Dùng client dựng sẵn, vd. trỏ tới server thử. */
    ClaudeLlm(String model, AnthropicClient client) {
        this.model = model;
        this.client = client;
    }

    /** Khóa lấy từ môi trường ({@code ANTHROPIC_API_KEY}) hoặc phiên đăng nhập của SDK; không bao giờ nhận qua tham số. */
    public static ClaudeLlm fromEnv(String model) {
        return new ClaudeLlm(model, AnthropicOkHttpClient.builder().fromEnv().timeout(Duration.ofMinutes(10)).maxRetries(3)
                .build());
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public Answer ask(Question q) {
        JsonOutputFormat.Schema.Builder schema = JsonOutputFormat.Schema.builder();
        q.schema().fields().forEachRemaining(e -> schema.putAdditionalProperty(e.getKey(), JsonValue.fromJsonNode(e.getValue())));
        MessageCreateParams params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(q.maxTokens())
                .system(q.system())
                .outputConfig(OutputConfig.builder()
                        .effort(OutputConfig.Effort.of(q.effort()))
                        .format(JsonOutputFormat.builder().schema(schema.build()).build())
                        .build())
                .addUserMessage(q.user())
                .build();
        Message m;
        try {
            m = client.messages().create(params);
        } catch (AnthropicServiceException e) {
            return Answer.failed(Status.FAILED, "Claude API trả lỗi " + e.statusCode() + switch (e.statusCode()) {
                case 401 -> " (chưa đăng nhập hoặc khóa không đúng: chạy ant auth login, hoặc đặt ANTHROPIC_API_KEY)";
                case 403 -> " (khóa không có quyền dùng model này)";
                case 404 -> " (không có model " + model + ")";
                case 429 -> " (quá hạn mức, chạy lại sau)";
                default -> "";
            });
        } catch (AnthropicException e) {
            return Answer.failed(Status.FAILED, "Không gọi được Claude API: " + e.getMessage());
        }
        long in = m.usage().inputTokens() + m.usage().cacheReadInputTokens().orElse(0L)
                + m.usage().cacheCreationInputTokens().orElse(0L);
        long out = m.usage().outputTokens();
        // So bằng chuỗi: model mới có thể trả lý do dừng mà SDK chưa biết (vd. schema_enforcement_failed).
        String stop = m.stopReason().map(r -> r.asString()).orElse("");
        if (stop.equals("refusal")) {
            return new Answer(Status.REFUSED, null, "model từ chối trả lời", in, out);
        }
        if (!stop.equals("end_turn")) {
            return new Answer(Status.FAILED, null, "câu trả lời dừng giữa chừng (" + stop + ")", in, out);
        }
        String text = m.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text()).reduce((a, b) -> b).orElse("");
        try {
            JsonNode json = MAPPER.readTree(text);
            return json == null || !json.isObject() ? new Answer(Status.FAILED, null, "câu trả lời không phải JSON", in, out)
                    : new Answer(Status.OK, json, null, in, out);
        } catch (JsonProcessingException e) {
            return new Answer(Status.FAILED, null, "câu trả lời không phải JSON", in, out);
        }
    }
}
