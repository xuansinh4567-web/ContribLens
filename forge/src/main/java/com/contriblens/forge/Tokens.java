package com.contriblens.forge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Tìm token GitHub: biến môi trường {@code GITHUB_TOKEN}, {@code GH_TOKEN}, rồi {@code gh auth token} nếu được phép. */
public final class Tokens {

    private Tokens() {
    }

    /**
     * @param useGhCli được phép hỏi GitHub CLI ({@code gh auth token}) khi không có biến môi trường
     */
    public static Optional<String> find(Map<String, String> env, boolean useGhCli) {
        for (String name : new String[]{"GITHUB_TOKEN", "GH_TOKEN"}) {
            String v = env.get(name);
            if (v != null && !v.isBlank()) {
                return Optional.of(v.strip());
            }
        }
        if (!useGhCli) {
            return Optional.empty();
        }
        try {
            Process p = new ProcessBuilder("gh", "auth", "token").redirectErrorStream(false).start();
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
