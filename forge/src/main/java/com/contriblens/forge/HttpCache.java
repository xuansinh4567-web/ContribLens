package com.contriblens.forge;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/** Cache phản hồi GitHub trên đĩa theo URL, kèm ETag để hỏi lại bằng {@code If-None-Match}. */
final class HttpCache {

    /**
     * Một phản hồi đã lưu.
     *
     * @param next trang sau (header {@code Link}), {@code null} nếu hết
     * @param error mã lỗi nếu GitHub trả lời "không có" hoặc "không được phép" (403, 404, 422), 0 nếu thành công. Phải lưu
     *              để chạy ngoại tuyến cho cùng kết quả; khi có mạng thì luôn hỏi lại.
     */
    record Entry(String url, String etag, String next, String body, Instant fetchedAt, int error) {
    }

    private static final ObjectMapper MAPPER = Json.MAPPER;

    private final Path dir;

    HttpCache(Path dir) {
        this.dir = dir;
    }

    Optional<Entry> get(String url) {
        if (dir == null) {
            return Optional.empty();
        }
        Path f = file(url);
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            Entry e = MAPPER.readValue(f.toFile(), Entry.class);
            return e.url().equals(url) ? Optional.of(e) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    void put(Entry e) {
        if (dir == null) {
            return;
        }
        try {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "gh", ".tmp");
            Files.writeString(tmp, MAPPER.writeValueAsString(e), StandardCharsets.UTF_8);
            Files.move(tmp, file(e.url()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private Path file(String url) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return dir.resolve(HexFormat.of().formatHex(h) + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
