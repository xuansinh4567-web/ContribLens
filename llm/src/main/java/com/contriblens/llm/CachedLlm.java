package com.contriblens.llm;

import com.contriblens.process.policy.PolicyLoader;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * Lưu câu trả lời trên đĩa. Model không cho đặt {@code temperature}, nên kết quả lặp lại được là nhờ cache chứ không nhờ
 * tham số sinh. Khóa gồm model, việc, phiên bản prompt và toàn bộ nội dung đã gửi. Chỉ lưu câu trả lời thành công.
 */
public final class CachedLlm implements Llm {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Llm delegate;
    private final Path dir;

    public CachedLlm(Llm delegate, Path dir) {
        this.delegate = delegate;
        this.dir = dir;
    }

    @Override
    public String model() {
        return delegate.model();
    }

    @Override
    public boolean cached(Question q) {
        return read(q).isPresent();
    }

    @Override
    public int remaining() {
        return delegate.remaining();
    }

    @Override
    public Answer ask(Question q) {
        Optional<JsonNode> hit = read(q);
        if (hit.isPresent()) {
            return Answer.ok(hit.get(), 0, 0);
        }
        Answer a = delegate.ask(q);
        if (a.ok()) {
            write(q, a.json());
        }
        return a;
    }

    private Optional<JsonNode> read(Question q) {
        Path f = file(q);
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            JsonNode n = MAPPER.readTree(f.toFile());
            return n == null || n.isMissingNode() ? Optional.empty() : Optional.of(n);
        } catch (IOException e) {
            return Optional.empty(); // file hỏng: hỏi lại
        }
    }

    private void write(Question q, JsonNode json) {
        try {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "llm", ".tmp");
            Files.writeString(tmp, MAPPER.writeValueAsString(json), StandardCharsets.UTF_8);
            Files.move(tmp, file(q), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path file(Question q) {
        String key = String.join("\u0000", delegate.model(), q.task(), q.promptVersion(), q.effort(), q.system(), q.user(),
                q.schema().toString());
        return dir.resolve(PolicyLoader.sha256(key) + ".json");
    }
}
