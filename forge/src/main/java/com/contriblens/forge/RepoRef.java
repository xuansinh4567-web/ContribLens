package com.contriblens.forge;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Một repo trên GitHub. */
public record RepoRef(String owner, String name) {

    private static final Pattern GITHUB = Pattern.compile(
            "^(?:https?://(?:[^@/]+@)?|ssh://git@|git@)github\\.com[:/]([^/\\s]+)/([^/\\s]+?)(?:\\.git)?/?$");

    /** Đọc từ địa chỉ remote ({@code git@github.com:o/r.git}, {@code https://github.com/o/r}) hoặc {@code o/r}. */
    public static Optional<RepoRef> parse(String s) {
        if (s == null) {
            return Optional.empty();
        }
        String t = s.strip();
        Matcher m = GITHUB.matcher(t);
        if (m.matches()) {
            return Optional.of(new RepoRef(m.group(1), m.group(2)));
        }
        if (t.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            String[] parts = t.split("/");
            return Optional.of(new RepoRef(parts[0], parts[1]));
        }
        return Optional.empty();
    }

    public String path() {
        return "/repos/" + owner + "/" + name;
    }

    @Override
    public String toString() {
        return owner + "/" + name;
    }
}
