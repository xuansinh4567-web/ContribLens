package com.contriblens.process.rules;

import com.contriblens.process.RepoFacts.Commit;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đọc commit message theo Conventional Commits và các ngoại lệ mặc định của quy tắc về message. */
public final class Messages {

    private static final Pattern CONVENTIONAL = Pattern.compile(
            "^(?<type>[A-Za-z]+)(?:\\((?<scope>[^()\\s][^()]*)\\))?(?<bang>!)?: (?<desc>\\S.*)$");

    /** Subject đã tách theo Conventional Commits. */
    public record Conventional(String type, String scope, boolean breaking, String description) {
    }

    private Messages() {
    }

    public static Optional<Conventional> parse(String subject) {
        Matcher m = CONVENTIONAL.matcher(subject);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of(new Conventional(m.group("type"), m.group("scope"), m.group("bang") != null, m.group("desc")));
    }

    /** Phần mô tả: bỏ {@code type(scope):} nếu có. */
    public static String description(String subject) {
        return parse(subject).map(Conventional::description).orElse(subject);
    }

    /** Commit do {@code git revert} tạo. */
    public static boolean gitRevert(Commit c) {
        return c.subject().startsWith("Revert \"") && c.message().contains("This reverts commit ");
    }

    /** Ngoại lệ mặc định của quy tắc về message: merge commit, commit revert do git tạo, commit đầu tiên của repo. */
    public static boolean exempt(Commit c) {
        return c.merge() || c.parents().isEmpty() || gitRevert(c);
    }
}
