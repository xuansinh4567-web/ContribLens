package com.contriblens.process.rules;

import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Quy tắc về commit message: định dạng, mơ hồ, ngôn ngữ, nhắc tới issue. */
public final class MessageRules {

    private MessageRules() {
    }

    /** Lặp qua commit thường (không merge, không revert do git, không phải commit đầu) của người có mã thành viên. */
    interface PerCommit {
        void check(Commit c, String member, Subject subject);
    }

    static void eachCommit(RuleContext ctx, PerCommit body) {
        for (Commit c : ctx.commits()) {
            String m = ctx.memberOf(c.author());
            if (m != null && !Messages.exempt(c)) {
                body.check(c, m, Subject.commit(c.sha()));
            }
        }
    }

    /** {@code commit-message-format}. */
    public static final class Format implements Rule {
        public String type() {
            return "commit-message-format";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<String> types = spec.strings("types");
            int max = spec.integer("max_subject_length");
            eachCommit(ctx, (c, m, s) -> {
                sink.opportunity(m, s);
                List<String> problems = new ArrayList<>();
                var parsed = Messages.parse(c.subject());
                if (parsed.isEmpty()) {
                    problems.add("không theo dạng type(scope): mô tả");
                } else {
                    if (!types.contains(parsed.get().type())) {
                        problems.add("type \"" + parsed.get().type() + "\" không có trong danh sách " + String.join(", ", types));
                    }
                    if (spec.bool("require_scope") && parsed.get().scope() == null) {
                        problems.add("thiếu scope");
                    }
                }
                if (c.subject().length() > max) {
                    problems.add("subject dài " + c.subject().length() + " ký tự (tối đa " + max + ")");
                }
                String[] lines = c.message().strip().split("\n", 3);
                if (spec.bool("blank_line_before_body") && lines.length > 1 && !lines[1].isBlank()) {
                    problems.add("thiếu dòng trống giữa subject và body");
                }
                if (!problems.isEmpty()) {
                    sink.finding(m, s, c.authoredAt(), "Commit message " + String.join("; ", problems),
                            Map.of("subject", c.subject()));
                }
            });
        }
    }

    /** {@code commit-message-vague}. */
    public static final class Vague implements Rule {
        public String type() {
            return "commit-message-vague";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int min = spec.integer("min_words");
            List<String> blacklist = spec.strings("blacklist").stream().map(w -> w.toLowerCase(Locale.ROOT)).toList();
            eachCommit(ctx, (c, m, s) -> {
                sink.opportunity(m, s);
                String desc = Messages.description(c.subject()).toLowerCase(Locale.ROOT)
                        .replaceAll("[\\p{Punct}&&[^#]]", " ").strip().replaceAll("\\s+", " ");
                int words = desc.isEmpty() ? 0 : desc.split(" ").length;
                if (blacklist.contains(desc)) {
                    sink.finding(m, s, c.authoredAt(), "Commit message mơ hồ: \"" + c.subject() + "\"",
                            Map.of("subject", c.subject(), "reason", "trong danh sách từ mơ hồ"));
                } else if (words < min) {
                    sink.finding(m, s, c.authoredAt(), "Commit message quá ngắn: " + words + " từ (cần " + min + ")",
                            Map.of("subject", c.subject(), "words", String.valueOf(words)));
                }
            });
        }
    }

    private static final Pattern VIETNAMESE = Pattern.compile(
            "[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Ngôn ngữ đoán được của một mô tả: {@code vi} nếu có chữ có dấu, {@code en} nếu chỉ có chữ không dấu. */
    static String language(String text) {
        if (VIETNAMESE.matcher(text).find()) {
            return "vi";
        }
        return text.chars().filter(Character::isLetter).count() >= 3 ? "en" : "";
    }

    /** {@code commit-message-language}. */
    public static final class Language implements Rule {
        public String type() {
            return "commit-message-language";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            String want = spec.string("language");
            eachCommit(ctx, (c, m, s) -> {
                String got = language(Messages.description(c.subject()));
                if (got.isEmpty()) {
                    return;
                }
                sink.opportunity(m, s);
                if (!got.equals(want)) {
                    sink.finding(m, s, c.authoredAt(), "Commit message viết bằng " + (got.equals("vi") ? "tiếng Việt" : "tiếng Anh")
                            + ", quy ước là " + (want.equals("vi") ? "tiếng Việt" : "tiếng Anh"), Map.of("subject", c.subject()));
                }
            });
        }
    }

    /** {@code commit-references-issue}. */
    public static final class ReferencesIssue implements Rule {
        public String type() {
            return "commit-references-issue";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Pattern issue = Pattern.compile(spec.string("pattern"));
            List<String> exemptTypes = spec.strings("exempt_types");
            eachCommit(ctx, (c, m, s) -> {
                var parsed = Messages.parse(c.subject());
                if (parsed.isPresent() && exemptTypes.contains(parsed.get().type())) {
                    return;
                }
                sink.opportunity(m, s);
                if (!TeamPatterns.find(issue, c.message())) {
                    sink.finding(m, s, c.authoredAt(), "Commit không nhắc tới issue nào", Map.of("subject", c.subject()));
                }
            });
        }
    }
}
