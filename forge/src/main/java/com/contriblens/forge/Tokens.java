package com.contriblens.forge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Tìm token GitHub: biến môi trường {@code GITHUB_TOKEN}, {@code GH_TOKEN}, rồi {@code gh auth token} nếu được phép. */
public final class Tokens {

    private Tokens() {
    }

    /**
     * @param gh đường dẫn tuyệt đối của GitHub CLI để hỏi {@code gh auth token} khi không có biến môi trường;
     *           {@code null} nếu không được phép hỏi
     */
    public static Optional<String> find(Map<String, String> env, Path gh) {
        for (String name : new String[]{"GITHUB_TOKEN", "GH_TOKEN"}) {
            String v = env.get(name);
            if (v != null && !v.isBlank()) {
                return Optional.of(v.strip());
            }
        }
        if (gh == null) {
            return Optional.empty();
        }
        try {
            Process p = new ProcessBuilder(gh.toString(), "auth", "token").redirectErrorStream(false).start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return Optional.empty();
            }
            return p.exitValue() == 0 && !out.isEmpty() ? Optional.of(out) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
