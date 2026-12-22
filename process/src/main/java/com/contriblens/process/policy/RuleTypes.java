package com.contriblens.process.policy;

import com.contriblens.process.policy.ParamSpec.Kind;
import com.contriblens.process.policy.RuleType.Subject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.contriblens.process.policy.ParamSpec.oneOf;
import static com.contriblens.process.policy.ParamSpec.optional;
import static com.contriblens.process.policy.ParamSpec.range;
import static com.contriblens.process.policy.ParamSpec.required;

/** Danh mục các loại quy tắc: phần chỉ cần lịch sử git (kế hoạch mục 5.3), phần cần dữ liệu GitHub (mục 6.3) và phần do AI đánh giá (mục 7.3). */
public final class RuleTypes {

    static final List<String> CONVENTIONAL_TYPES = List.of(
            "feat", "fix", "chore", "docs", "refactor", "test", "style", "ci", "perf", "build", "revert");

    static final List<String> VAGUE_WORDS = List.of(
            "update", "fix", "done", "wip", "test", "change", "changes", "edit", "commit", "code", "sửa", "cập nhật", "xong");

    private static final Map<String, RuleType> ALL = new LinkedHashMap<>();

    static {
        add("branch-name", Subject.BRANCH, "Tên nhánh theo mẫu",
                required("pattern", Kind.REGEX),
                optional("exempt", Kind.GLOBS, List.of("HEAD", "dependabot/**", "renovate/**")));
        add("branch-name-length", Subject.BRANCH, "Độ dài tên nhánh",
                range("min", Kind.INT, 3, 1, 100),
                range("max", Kind.INT, 60, 5, 250),
                optional("exempt", Kind.GLOBS, List.of("HEAD", "dependabot/**", "renovate/**")));
        add("commit-message-format", Subject.COMMIT, "Commit message theo Conventional Commits",
                oneOf("style", Kind.STRING, false, "conventional", List.of("conventional")),
                optional("types", Kind.STRINGS, CONVENTIONAL_TYPES),
                range("max_subject_length", Kind.INT, 72, 20, 200),
                optional("require_scope", Kind.BOOL, false),
                optional("blank_line_before_body", Kind.BOOL, true));
        add("commit-message-vague", Subject.COMMIT, "Commit message không mơ hồ",
                range("min_words", Kind.INT, 3, 1, 20),
                optional("blacklist", Kind.STRINGS, VAGUE_WORDS));
        add("commit-message-language", Subject.COMMIT, "Commit message đúng ngôn ngữ",
                oneOf("language", Kind.STRING, true, null, List.of("vi", "en")));
        add("commit-references-issue", Subject.COMMIT, "Commit có nhắc tới issue",
                optional("pattern", Kind.REGEX, "#\\d+|\\b[A-Z][A-Z0-9]+-\\d+\\b"),
                optional("exempt_types", Kind.STRINGS, List.of("chore", "docs", "style", "ci", "build")));
        add("no-direct-commit", Subject.COMMIT, "Không commit thẳng vào nhánh được bảo vệ",
                optional("branches", Kind.STRINGS, null));
        add("commit-size", Subject.COMMIT, "Commit không quá lớn",
                range("max_meaningful_lines", Kind.INT, 800, 50, 10_000),
                optional("exempt_message_pattern", Kind.REGEX, null));
        add("commit-mixed-concerns", Subject.COMMIT, "Commit không trộn nhiều vùng",
                required("areas", Kind.GROUPS),
                range("max_areas", Kind.INT, 3, 2, 20));
        add("wip-on-protected", Subject.COMMIT, "Không có commit dở dang trên nhánh được bảo vệ",
                optional("prefixes", Kind.STRINGS, List.of("wip", "fixup!", "squash!", "tmp")),
                optional("branches", Kind.STRINGS, null));
        add("forbidden-path", Subject.COMMIT, "Không thêm file cấm",
                required("patterns", Kind.GLOBS));
        add("large-binary", Subject.COMMIT, "Không thêm file nhị phân lớn",
                range("max_mb", Kind.NUMBER, 5.0, 0.01, 1000),
                optional("asset_globs", Kind.GLOBS, List.of("**/public/**", "**/assets/**", "**/static/**")),
                range("asset_max_mb", Kind.NUMBER, 10.0, 0.01, 1000));
        add("secret-in-diff", Subject.COMMIT, "Không lộ khóa, mật khẩu",
                optional("extra_patterns", Kind.STRINGS, List.of()),
                optional("allow_values", Kind.STRINGS, List.of("changeme", "password", "secret", "example", "xxx",
                        "your_password", "your-secret", "test", "root", "123456")));
        add("sync-merge", Subject.COMMIT, "Không merge nhánh chính ngược vào nhánh tính năng",
                optional("branches", Kind.STRINGS, null));
        add("merge-commit-policy", Subject.COMMIT, "Kiểu merge vào nhánh chính",
                oneOf("allowed", Kind.STRINGS, true, null, List.of("merge", "squash", "rebase")),
                optional("branches", Kind.STRINGS, null));
        add("stale-branch", Subject.BRANCH, "Nhánh chưa merge bị bỏ quên",
                range("max_days", Kind.INT, 14, 1, 365));
        add("branch-lifetime", Subject.BRANCH, "Nhánh sống quá lâu trước khi merge",
                range("max_days", Kind.INT, 7, 1, 365));
        add("timestamp-anomaly", Subject.COMMIT, "Thời điểm commit bất thường",
                range("max_hours", Kind.INT, 24, 1, 24 * 365),
                range("min_same", Kind.INT, 3, 2, 100));
        add("identity-hygiene", Subject.MEMBER, "Danh tính git gọn gàng",
                range("max_identities", Kind.INT, 3, 1, 20));
        add("tests-with-code", Subject.COMMIT, "Sửa code kèm test",
                optional("main_globs", Kind.GLOBS, List.of("**/src/main/**")),
                optional("test_globs", Kind.GLOBS, List.of("**/src/test/**", "**/*.test.*", "**/*.spec.*", "**/__tests__/**")),
                optional("types", Kind.STRINGS, List.of("feat", "fix")));
        add("fix-storm", Subject.COMMIT, "Chuỗi commit sửa lỗi dồn dập trên một file",
                range("min_count", Kind.INT, 3, 2, 50),
                range("window_hours", Kind.INT, 24, 1, 24 * 30));
        add("deadline-cramming", Subject.MEMBER, "Dồn việc sát hạn nộp",
                required("deadlines", Kind.DATETIMES),
                range("hours", Kind.INT, 48, 1, 24 * 14),
                range("max_share", Kind.NUMBER, 0.5, 0.05, 1.0));
        add("ai-trace-required", Subject.COMMIT, "Ghi công AI khi đã dùng trợ lý AI",
                optional("trailer_pattern", Kind.REGEX,
                        "(?im)^(co-authored-by|assisted-by|generated-by):.*(claude|copilot|gpt|openai|cursor|gemini|codeium|ai\\b)"));

        add("suspected-injection", Subject.COMMIT, "Không cài lời nhắn cho AI chấm điểm vào commit hoặc pull request",
                optional("extra_patterns", Kind.STRINGS, List.of()));

        github("pr-required", Subject.COMMIT, "Commit vào nhánh được bảo vệ phải qua pull request",
                optional("branches", Kind.STRINGS, null));
        github("pr-approval", Subject.PULL_REQUEST, "Pull request được duyệt trước khi merge",
                range("min_approvals", Kind.INT, 1, 1, 10),
                optional("branches", Kind.STRINGS, null));
        github("self-merge", Subject.PULL_REQUEST, "Không tự merge pull request của mình khi chưa ai review",
                optional("branches", Kind.STRINGS, null));
        github("pr-size", Subject.PULL_REQUEST, "Pull request không quá lớn",
                range("max_meaningful_lines", Kind.INT, 1000, 50, 20_000));
        github("pr-description", Subject.PULL_REQUEST, "Pull request có mô tả",
                range("min_chars", Kind.INT, 30, 1, 2000));
        github("pr-links-issue", Subject.PULL_REQUEST, "Pull request liên kết issue",
                optional("pattern", Kind.REGEX, "#\\d+|\\b[A-Z][A-Z0-9]+-\\d+\\b|/issues/\\d+"));
        github("rubber-stamp-review", Subject.PULL_REQUEST, "Review không chỉ bấm duyệt",
                range("max_minutes", Kind.INT, 5, 1, 24 * 60),
                range("min_lines", Kind.INT, 200, 1, 20_000));
        github("merge-on-red", Subject.PULL_REQUEST, "Không merge khi CI đỏ hoặc chưa chạy xong",
                optional("allow_pending", Kind.BOOL, false),
                optional("branches", Kind.STRINGS, null));
        github("review-latency", Subject.PULL_REQUEST, "Review kịp thời khi được yêu cầu",
                range("max_hours", Kind.INT, 48, 1, 24 * 30));
        github("pr-lifetime", Subject.PULL_REQUEST, "Pull request không để mở quá lâu",
                range("max_days", Kind.INT, 7, 1, 365));
        github("force-push-after-review", Subject.PULL_REQUEST, "Không force-push sau khi đã có review");
        github("issue-assigned", Subject.ISSUE, "Issue có người được giao trước khi đóng");

        ALL.put("llm-judge", new RuleType("llm-judge", Subject.COMMIT, "AI đánh giá theo câu hỏi của nhóm", List.of(
                required("question", Kind.STRING),
                oneOf("scope", Kind.STRING, false, "commit", List.of("commit", "pull_request", "review")),
                oneOf("input", Kind.STRING, false, "summary", List.of("summary", "diff")),
                range("sample", Kind.NUMBER, 1.0, 0.01, 1.0)), false, true));
    }

    private RuleTypes() {
    }

    private static void add(String type, Subject subject, String description, ParamSpec... params) {
        ALL.put(type, new RuleType(type, subject, description, List.of(params), false, false));
    }

    private static void github(String type, Subject subject, String description, ParamSpec... params) {
        ALL.put(type, new RuleType(type, subject, description, List.of(params), true, false));
    }

    public static Optional<RuleType> find(String type) {
        return Optional.ofNullable(ALL.get(type));
    }

    public static List<RuleType> all() {
        return List.copyOf(ALL.values());
    }
}
