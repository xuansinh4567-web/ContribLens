package com.contriblens.core.identity;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lấy tài khoản GitHub từ email ẩn dạng {@code 12345+login@users.noreply.github.com}. */
final class GitHubLogin {

    private static final Pattern NOREPLY = Pattern.compile("^(?:\\d+\\+)?([a-z0-9][a-z0-9-]*(?:\\[bot])?)@users\\.noreply\\.github\\.com$");

    private GitHubLogin() {
    }

    static Optional<String> of(String email) {
        Matcher m = NOREPLY.matcher(email.toLowerCase(Locale.ROOT));
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
