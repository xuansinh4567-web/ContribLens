package com.contriblens.process.policy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/** Bộ quy tắc mẫu đi kèm công cụ, dùng cho {@code contriblens policy init --preset <tên>}. */
public final class Presets {

    public static final List<String> NAMES = List.of("github-flow", "git-flow", "trunk-based", "do-an-sinh-vien");

    /** Preset đề xuất cho nhóm đồ án. */
    public static final String DEFAULT = "do-an-sinh-vien";

    private Presets() {
    }

    /** Nội dung YAML của preset, hoặc rỗng nếu không có preset tên này. */
    public static Optional<String> text(String name) {
        if (!NAMES.contains(name)) {
            return Optional.empty();
        }
        try (InputStream in = Presets.class.getResourceAsStream("/com/contriblens/process/presets/" + name + ".yml")) {
            if (in == null) {
                return Optional.empty();
            }
            return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
