package com.contriblens.process.rules;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.RuleContext;
import com.contriblens.process.policy.RuleSpec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/** Phần dùng chung của các quy tắc về pull request. */
public final class Pulls {

    private static final Pattern EMPTY_APPROVAL = Pattern.compile(
            "^(lgtm|ok|okay|oke|approved?|looks good( to me)?|ship it|duyệt|được|ổn)[.!👍 ]*$");
    private static final FileClassifier CLASSIFIER = new FileClassifier();

    private Pulls() {
    }

    static List<PullRequest> all(RuleContext ctx) {
        return ctx.forge().map(f -> f.pulls()).orElse(List.of());
    }

    /** Mốc của pull request khi xét khoảng hiệu lực: lúc merge, lúc đóng, hoặc lúc mở. */
    static Instant when(PullRequest p) {
        return p.mergedAt() != null ? p.mergedAt() : p.closedAt() != null ? p.closedAt() : p.createdAt();
    }

    static boolean inWindow(RuleContext ctx, PullRequest p) {
        return ctx.inWindow(when(p));
    }

    /** Pull request nháp còn mở: chưa xin review nên không xét. */
    static boolean openDraft(PullRequest p) {
        return p.draft() && "open".equals(p.state());
    }

    static boolean protectedBase(RuleContext ctx, RuleSpec spec, PullRequest p) {
        return p.baseRef() != null && ctx.protectedBranches(spec).contains(p.baseRef());
    }

    /**
     * Số dòng có nghĩa của pull request, từ các commit của nó có trong repo; pull request bị squash thì dùng commit squash.
     * Rỗng nếu repo không có commit nào của nó (nhánh chưa fetch, hoặc rebase merge làm đổi mã commit).
     */
    static OptionalInt lines(RuleContext ctx, PullRequest p) {
        List<Commit> commits = new ArrayList<>();
        for (var c : p.commits()) {
            ctx.facts().commit(c.sha()).filter(x -> !x.merge()).ifPresent(commits::add);
        }
        if (commits.isEmpty() && p.mergeCommitSha() != null) {
            ctx.facts().commit(p.mergeCommitSha()).filter(x -> !x.merge()).ifPresent(commits::add);
        }
        if (commits.isEmpty()) {
            return OptionalInt.empty();
        }
        int total = 0;
        for (Commit c : commits) {
            total += ContentRules.meaningfulLines(ctx, c, CLASSIFIER, new HashMap<>());
        }
        return OptionalInt.of(total);
    }

    /** Lời review có nội dung: không trống, không chỉ "LGTM", "ok"… */
    public static boolean substantive(String body) {
        if (body == null) {
            return false;
        }
        String s = body.strip().toLowerCase(Locale.ROOT);
        return s.length() >= 15 && !EMPTY_APPROVAL.matcher(s).matches();
    }

    /** Review của người khác tác giả, gửi trước {@code until} (null = không giới hạn). */
    public static List<Review> reviewsByOthers(PullRequest p, Instant until) {
        return p.reviews().stream().filter(r -> r.author() != null && !r.author().equalsIgnoreCase(p.author()))
                .filter(r -> r.submittedAt() != null && (until == null || !r.submittedAt().isAfter(until)))
                .toList();
    }

    static Map<String, String> evidence(PullRequest p, String... keyValues) {
        Map<String, String> e = new LinkedHashMap<>();
        e.put("pullRequest", "#" + p.number());
        e.put("title", p.title() == null ? "" : p.title());
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                e.put(keyValues[i], keyValues[i + 1]);
            }
        }
        return e;
    }

    static String hours(Duration d) {
        double h = d.toMinutes() / 60.0;
        return h >= 48 ? String.format(Locale.ROOT, "%.1f ngày", h / 24) : String.format(Locale.ROOT, "%.1f giờ", h);
    }
}
