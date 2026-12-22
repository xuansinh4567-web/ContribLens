package com.contriblens.core.identity;

import com.contriblens.core.git.Person;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Bảng ghép danh tính do giảng viên hoặc nhóm khai báo, mỗi dòng một thành viên:
 *
 * <pre>
 * # Dòng bắt đầu bằng # là chú thích
 * Nguyễn Văn An = an@fpt.edu.vn, an.nguyen@gmail.com, @annguyen
 * </pre>
 *
 * Vế phải là danh sách email hoặc tài khoản GitHub (bắt đầu bằng {@code @}), cách nhau bằng dấu phẩy.
 */
public final class Aliases {

    private final Map<String, String> byEmail = new LinkedHashMap<>();
    private final Map<String, String> byLogin = new LinkedHashMap<>();

    private Aliases() {
    }

    public static Aliases empty() {
        return new Aliases();
    }

    public static Aliases parse(String text) {
        Aliases a = new Aliases();
        String[] lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0 || eq == line.length() - 1) {
                throw new IllegalArgumentException("Dòng " + (i + 1) + " của file alias phải có dạng 'Tên = email, @login': " + line);
            }
            String name = line.substring(0, eq).strip();
            for (String raw : line.substring(eq + 1).split(",")) {
                String id = raw.strip().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) {
                    continue;
                }
                Map<String, String> target = id.startsWith("@") ? a.byLogin : a.byEmail;
                String key = id.startsWith("@") ? id.substring(1) : id;
                String previous = target.putIfAbsent(key, name);
                if (previous != null && !previous.equals(name)) {
                    throw new IllegalArgumentException("Dòng " + (i + 1) + ": '" + raw.strip() + "' đã được gán cho " + previous);
                }
            }
        }
        return a;
    }

    /** Tên thành viên được khai báo cho người này, nếu có. */
    Optional<String> memberFor(Person p) {
        String email = p.email().toLowerCase(Locale.ROOT);
        String name = byEmail.get(email);
        if (name == null) {
            name = GitHubLogin.of(email).map(byLogin::get).orElse(null);
        }
        return Optional.ofNullable(name);
    }

    /** Tên mọi thành viên được khai báo, theo thứ tự trong file. */
    public java.util.Set<String> names() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>(byEmail.values());
        out.addAll(byLogin.values());
        return out;
    }

    /** Người này có được khai báo trong file alias không. */
    public boolean knows(Person p) {
        return memberFor(p).isPresent();
    }

    public boolean isEmpty() {
        return byEmail.isEmpty() && byLogin.isEmpty();
    }
}
