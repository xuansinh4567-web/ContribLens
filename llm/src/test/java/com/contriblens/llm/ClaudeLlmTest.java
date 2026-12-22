package com.contriblens.llm;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiểm tra yêu cầu gửi đi và cách đọc câu trả lời bằng một server giả, không gọi Claude API thật. */
class ClaudeLlmTest {

    private JsonNode sent;

    private Llm.Answer ask(int status, String body) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> serve(server, status, body));
            ClaudeLlm llm = new ClaudeLlm("claude-opus-5-6", AnthropicOkHttpClient.builder().apiKey("khoa-thu")
                    .baseUrl("http://127.0.0.1:" + server.getLocalPort()).maxRetries(0).build());
            Llm.Answer a = llm.ask(PolicyCompiler.question("Không commit thẳng vào main."));
            sent = new ObjectMapper().readTree(request.get());
            return a;
        }
    }

    private static String serve(ServerSocket server, int status, String body) {
        try (Socket s = server.accept()) {
            InputStream in = s.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            while (!head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                head.write(in.read());
            }
            String h = head.toString(StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT);
            int length = Integer.parseInt(h.replaceAll("(?s).*content-length: (\\d+).*", "$1"));
            String request = new String(in.readNBytes(length), StandardCharsets.UTF_8);
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            s.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            s.getOutputStream().write(b);
            s.getOutputStream().flush();
            return request;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String message(String stop, String text) throws Exception {
        return """
                {"id": "msg_1", "type": "message", "role": "assistant", "model": "claude-opus-5-6",
                 "content": [{"type": "thinking", "thinking": "", "signature": "x"}, {"type": "text", "text": %s, "citations": null}],
                 "stop_reason": "%s", "stop_sequence": null,
                 "usage": {"input_tokens": 120, "output_tokens": 30, "cache_read_input_tokens": 5, "cache_creation_input_tokens": 0}}
                """.formatted(new ObjectMapper().writeValueAsString(text), stop);
    }

    @Test
    void sendsTheSchemaAndReadsTheJson() throws Exception {
        Llm.Answer a = ask(200, message("end_turn", "{\"items\": [], \"protectedBranches\": []}"));
        assertTrue(a.ok(), a.detail());
        assertEquals(0, a.json().get("items").size());
        assertEquals(125, a.inputTokens());
        assertEquals("claude-opus-5-6", sent.path("model").asText());
        assertEquals("high", sent.at("/output_config/effort").asText());
        assertEquals("json_schema", sent.at("/output_config/format/type").asText());
        assertEquals(PolicyCompiler.question("x").schema(), sent.at("/output_config/format/schema"));
        assertFalse(sent.has("temperature") || sent.has("thinking"));
    }

    @Test
    void anythingButACompleteAnswerIsNotOk() throws Exception {
        assertEquals(Llm.Status.REFUSED, ask(200, message("refusal", "")).status());
        assertEquals(Llm.Status.FAILED, ask(200, message("max_tokens", "{\"items\": [")).status());
        assertEquals(Llm.Status.FAILED, ask(200, message("schema_enforcement_failed", "{}")).status());
        assertEquals(Llm.Status.FAILED, ask(200, message("end_turn", "xin chào")).status());
        Llm.Answer a = ask(401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}");
        assertTrue(a.detail().startsWith("Claude API trả lỗi 401 (chưa đăng nhập"), a.detail());
    }
}
