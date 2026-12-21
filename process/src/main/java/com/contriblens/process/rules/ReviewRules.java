package com.contriblens.process.rules;

import com.contriblens.forge.ForgeData.CheckStatus;
import com.contriblens.forge.ForgeData.Event;
import com.contriblens.forge.ForgeData.Issue;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.forge.ForgeData.ReviewComment;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Quy tắc về review, CI và issue (kế hoạch mục 6.3). */
public final class ReviewRules {

    private ReviewRules() {
    }

    /**
     * {@code rubber-stamp-review}: duyệt pull request trên {@code min_lines} dòng trong vòng {@code max_minutes} sau khi
     * mở (hoặc chuyển từ nháp), không kèm lời nhận xét nào và không có comment trên code.
     */
    public static final class RubberStamp implements Rule {
        public String type() {
            return "rubber-stamp-review";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int maxMinutes = spec.integer("max_minutes");
            int minLines = spec.integer("min_lines");
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p)) {
                    continue;
                }
                OptionalInt lines = Pulls.lines(ctx, p);
                if (lines.isEmpty() || lines.getAsInt() < minLines) {
                    continue;
                }
                Set<String> seen = new HashSet<>();
                for (Review r : Pulls.reviewsByOthers(p, null)) {
                    String m = ctx.memberOfLogin(r.author());
                    if (m == null || !"APPROVED".equals(r.state()) || !seen.add(r.author())) {
                        continue;
                    }
                    Subject s = Subject.pull(p.number());
                    sink.opportunity(m, s);
                    Instant start = start(p, r.submittedAt());
                    Duration took = Duration.between(start, r.submittedAt());
                    boolean commented = p.comments().stream().map(ReviewComment::author)
                            .anyMatch(a -> r.author().equalsIgnoreCase(a))
                            || p.reviews().stream().anyMatch(x -> r.author().equalsIgnoreCase(x.author())
                            && Pulls.substantive(x.body()));
                    if (took.toMinutes() <= maxMinutes && !commented) {
                        sink.finding(m, s, r.submittedAt(), "Duyệt pull request #" + p.number() + " (" + lines.getAsInt()
                                        + " dòng) sau " + took.toMinutes() + " phút, không nhận xét gì",
                                Pulls.evidence(p, "lines", String.valueOf(lines.getAsInt()),
                                        "minutes", String.valueOf(took.toMinutes()), "reviewer", r.author()));
                    }
                }
            }
        }

        /** Lúc pull request sẵn sàng review: lúc mở, hoặc lần chuyển từ nháp gần nhất trước lượt duyệt. */
        private static Instant start(PullRequest p, Instant review) {
            Instant start = p.createdAt();
            for (Event e : p.events()) {
                if ("ready_for_review".equals(e.type()) && e.at() != null && e.at().isAfter(start)
                        && !e.at().isAfter(review)) {
                    start = e.at();
                }
            }
            return start;
        }
    }

    /**
     * {@code merge-on-red}: merge khi CI của commit cuối pull request thất bại, hoặc (trừ khi {@code allow_pending})
     * khi CI chưa chạy xong. Trạng thái CI là trạng thái hiện tại trên GitHub: chạy lại CI sau khi merge sẽ đổi kết quả.
     */
    public static final class MergeOnRed implements Rule {
        public String type() {
            return "merge-on-red";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            boolean allowPending = spec.bool("allow_pending");
            for (PullRequest p : Pulls.all(ctx)) {
                if (!p.merged() || !Pulls.inWindow(ctx, p) || !Pulls.protectedBase(ctx, spec, p) || p.headSha() == null) {
                    continue;
                }
                CheckStatus st = ctx.forge().map(f -> f.checks().get(p.headSha())).orElse(null);
                String merger = p.mergedBy() != null ? p.mergedBy() : p.author();
                String m = ctx.memberOfLogin(merger);
                if (st == null || "none".equals(st.state()) || m == null) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                boolean unfinished = "pending".equals(st.state())
                        || st.completedAt() != null && st.completedAt().isAfter(p.mergedAt());
                if ("failure".equals(st.state())) {
                    sink.finding(m, s, p.mergedAt(), "Merge pull request #" + p.number() + " khi CI thất bại ("
                                    + String.join(", ", st.failing()) + ")",
                            Pulls.evidence(p, "state", st.state(), "failing", String.join(", ", st.failing()),
                                    "mergedBy", merger, "head", p.headSha()));
                } else if (unfinished && !allowPending) {
                    sink.finding(m, s, p.mergedAt(), "Merge pull request #" + p.number() + " khi CI chưa chạy xong",
                            Pulls.evidence(p, "state", st.state(), "completedAt",
                                    st.completedAt() == null ? null : st.completedAt().toString(),
                                    "mergedAt", p.mergedAt().toString(), "mergedBy", merger, "head", p.headSha()));
                }
            }
        }
    }

    /**
     * {@code review-latency}: người được yêu cầu review không review trong {@code max_hours} giờ, trong khi pull request
     * vẫn mở và chưa ai khác review. Chỉ xét lần yêu cầu đầu tiên với mỗi người.
     */
    public static final class Latency implements Rule {
        public String type() {
            return "review-latency";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Duration max = Duration.ofHours(spec.integer("max_hours"));
            Instant now = ctx.forgeNow();
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p) || Pulls.openDraft(p)) {
                    continue;
                }
                Set<String> asked = new HashSet<>();
                for (Event e : p.events()) {
                    if (!"review_requested".equals(e.type()) || e.subject() == null || e.at() == null
                            || e.subject().equalsIgnoreCase(p.author()) || !asked.add(e.subject().toLowerCase())) {
                        continue;
                    }
                    String m = ctx.memberOfLogin(e.subject());
                    Instant deadline = e.at().plus(max);
                    if (m == null || deadline.isAfter(now)) {
                        continue;
                    }
                    Subject s = Subject.pull(p.number());
                    sink.opportunity(m, s);
                    Optional<Instant> own = p.reviews().stream().filter(r -> e.subject().equalsIgnoreCase(r.author()))
                            .map(Review::submittedAt).filter(t -> t != null && !t.isBefore(e.at())).min(Instant::compareTo);
                    if (own.isPresent() && !own.get().isAfter(deadline)) {
                        continue;
                    }
                    Instant closed = p.mergedAt() != null ? p.mergedAt() : p.closedAt();
                    boolean someoneElse = Pulls.reviewsByOthers(p, deadline).stream()
                            .anyMatch(r -> !r.submittedAt().isBefore(e.at()) && !e.subject().equalsIgnoreCase(r.author()));
                    if (closed != null && !closed.isAfter(deadline) || someoneElse) {
                        continue;
                    }
                    Instant end = own.orElse(closed != null ? closed : now);
                    sink.finding(m, s, deadline, own.isPresent()
                                    ? "Review pull request #" + p.number() + " sau " + Pulls.hours(Duration.between(e.at(), end))
                                    + " kể từ lúc được yêu cầu (tối đa " + max.toHours() + " giờ)"
                                    : "Được yêu cầu review pull request #" + p.number() + " nhưng không review sau "
                                    + Pulls.hours(Duration.between(e.at(), end)),
                            Pulls.evidence(p, "requestedAt", e.at().toString(), "reviewedAt",
                                    own.map(Instant::toString).orElse(null), "maxHours", String.valueOf(max.toHours())));
                }
            }
        }
    }

    /** {@code pr-lifetime}: pull request mở quá {@code max_days} ngày trước khi merge hoặc đóng (hoặc tới nay). */
    public static final class Lifetime implements Rule {
        public String type() {
            return "pr-lifetime";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int maxDays = spec.integer("max_days");
            Instant now = ctx.forgeNow();
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p) || p.createdAt() == null) {
                    continue;
                }
                String m = ctx.memberOfLogin(p.author());
                if (m == null) {
                    continue;
                }
                Instant end = p.mergedAt() != null ? p.mergedAt() : p.closedAt() != null ? p.closedAt() : now;
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                Duration d = Duration.between(p.createdAt(), end);
                if (d.compareTo(Duration.ofDays(maxDays)) > 0) {
                    boolean open = "open".equals(p.state());
                    sink.finding(m, s, end, "Pull request #" + p.number() + (open ? " đã mở " : " mở ")
                                    + d.toDays() + " ngày" + (open ? " và vẫn chưa merge" : "") + " (tối đa " + maxDays + ")",
                            Pulls.evidence(p, "days", String.valueOf(d.toDays()), "max", String.valueOf(maxDays),
                                    "state", p.state()));
                }
            }
        }
    }

    /** {@code force-push-after-review}: force-push lên pull request sau khi đã có người khác review. */
    public static final class ForcePushAfterReview implements Rule {
        public String type() {
            return "force-push-after-review";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p)) {
                    continue;
                }
                List<Review> reviews = Pulls.reviewsByOthers(p, null);
                if (reviews.isEmpty()) {
                    continue;
                }
                Instant first = reviews.stream().map(Review::submittedAt).min(Instant::compareTo).orElseThrow();
                String author = ctx.memberOfLogin(p.author());
                Subject s = Subject.pull(p.number());
                if (author != null) {
                    sink.opportunity(author, s);
                }
                Set<String> reported = new HashSet<>();
                for (Event e : p.events()) {
                    if (!"head_ref_force_pushed".equals(e.type()) || e.at() == null || !e.at().isAfter(first)) {
                        continue;
                    }
                    String actor = e.actor() != null ? e.actor() : p.author();
                    String m = ctx.memberOfLogin(actor);
                    if (m != null && reported.add(m)) {
                        sink.finding(m, s, e.at(), "Force-push lên pull request #" + p.number() + " sau khi đã có review",
                                Pulls.evidence(p, "firstReview", first.toString(), "forcePushAt", e.at().toString(),
                                        "actor", actor));
                    }
                }
            }
        }
    }

    /** {@code issue-assigned}: issue bị đóng mà chưa từng có người được giao. Người chịu trách nhiệm là người đóng. */
    public static final class IssueAssigned implements Rule {
        public String type() {
            return "issue-assigned";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            for (Issue i : ctx.forge().map(f -> f.issues()).orElse(List.of())) {
                if (!"closed".equals(i.state()) || !ctx.inWindow(i.closedAt())) {
                    continue;
                }
                String who = i.closedBy() != null ? i.closedBy() : i.author();
                String m = ctx.memberOfLogin(who);
                if (m == null) {
                    continue;
                }
                Subject s = Subject.issue(i.number());
                sink.opportunity(m, s);
                if (i.assignees().isEmpty()) {
                    sink.finding(m, s, i.closedAt(), "Issue #" + i.number() + " được đóng mà chưa giao cho ai",
                            Map.of("issue", "#" + i.number(), "title", i.title() == null ? "" : i.title(), "closedBy", who));
                }
            }
        }
    }
}
