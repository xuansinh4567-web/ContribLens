package com.contriblens.forge;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Một repo trên GitHub. */
public record RepoRef(String owner, String name) {

    private static final Pattern GITHUB = Pattern.compile(
            "^(?:https?://(?:[^@/]+@)?|ssh://git@|git@)github\\.com[:/]([^/\\s]+)/([^/\\s]+?)(?:\\.git)?/?$");

    /** Đọc từ địa chỉ remote ({@code git@github.com:o/r.git}, {@code https://github.com/o/r}); rỗng nếu không ở GitHub. */
    public static Optional<RepoRef> parseRemote(String url) {
        Matcher m = GITHUB.matcher(url == null ? "" : url.strip());
        return m.matches() ? Optional.of(new RepoRef(m.group(1), m.group(2))) : Optional.empty();
    }

    /** Như {@link #parseRemote}, và nhận cả dạng ngắn {@code o/r}. */
    public static Optional<RepoRef> parse(String s) {
        Optional<RepoRef> remote = parseRemote(s);
        if (remote.isPresent() || s == null) {
            return remote;
        }
        String t = s.strip();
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
