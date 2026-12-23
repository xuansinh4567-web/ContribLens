package com.contriblens.process.rules;

import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Quy tắc về pull request (kế hoạch mục 6.3): bắt buộc qua PR, duyệt, tự merge, kích thước, mô tả, liên kết issue. */
public final class PullRequestRules {

    private PullRequestRules() {
    }

    /**
     * {@code pr-required}: commit trên nhánh được bảo vệ không thuộc pull request nào. Thay cho bản gần đúng của
     * {@code no-direct-commit}: ở đây biết chắc commit nào là commit merge/squash của pull request.
     */
    public static final class Required implements Rule {
        private static final Pattern PULL_MERGE = Pattern.compile(
                "^Merge (?:branch '([^']+)' of \\S+|remote-tracking branch '(?:[^/']+/)?([^']+)')");

        public String type() {
            return "pr-required";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Set<String> viaPull = new HashSet<>();
            for (PullRequest p : Pulls.all(ctx)) {
                if (p.mergeCommitSha() != null) {
                    viaPull.add(p.mergeCommitSha());
                }
                p.commits().forEach(c -> viaPull.add(c.sha()));
            }
            Map<String, String> where = new HashMap<>();
            List<String> protectedBranches = ctx.protectedBranches(spec);
            for (String b : protectedBranches) {
                List<Commit> line = ctx.facts().firstParentCommits(b);
                for (int i = 1; i < line.size(); i++) {
                    Commit c = line.get(i);
                    if (viaPull.contains(c.sha()) || ProtectedBranchRules.githubRebase(c) || pullMerge(c, protectedBranches)) {
                        continue;
                    }
                    where.putIfAbsent(c.sha(), b);
                }
            }
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.parents().isEmpty() || !ctx.facts().onFirstParent(c.sha())) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                String b = where.get(c.sha());
                if (b != null) {
                    sink.finding(m, s, c.authoredAt(), (c.merge() ? "Merge vào " : "Commit thẳng vào ") + b
                                    + " không qua pull request nào",
                            Map.of("branch", b, "merge", String.valueOf(c.merge()), "subject", c.subject()));
                }
            }
        }

        /** Merge sinh ra khi {@code git pull} trên nhánh chính: commit thật bên trong đã bị xét riêng. */
        private static boolean pullMerge(Commit c, List<String> protectedBranches) {
            if (!c.merge()) {
                return false;
            }
            var m = PULL_MERGE.matcher(c.subject());
            if (!m.find()) {
                return false;
            }
            String name = m.group(1) != null ? m.group(1) : m.group(2);
            return protectedBranches.contains(name);
        }
    }

    /**
     * {@code pr-approval}: pull request vào nhánh được bảo vệ được merge khi chưa đủ {@code min_approvals} người khác
     * tác giả duyệt, tính tới lúc merge. Mỗi người tính theo review cuối cùng của họ trước lúc merge (yêu cầu sửa
     * hoặc bị gỡ duyệt thì không còn tính). Người chịu trách nhiệm là người bấm merge.
     */
    public static final class Approval implements Rule {
        public String type() {
            return "pr-approval";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int min = spec.integer("min_approvals");
            for (PullRequest p : Pulls.all(ctx)) {
                if (!p.merged() || !Pulls.inWindow(ctx, p) || !Pulls.protectedBase(ctx, spec, p)) {
                    continue;
                }
                String merger = p.mergedBy() != null ? p.mergedBy() : p.author();
                String m = ctx.memberOfLogin(merger);
                if (m == null) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                Map<String, String> last = new TreeMap<>();
                for (Review r : Pulls.reviewsByOthers(p, p.mergedAt())) {
                    if (!"COMMENTED".equals(r.state())) {
                        last.put(r.author(), r.state());
                    }
                }
                List<String> approvers = last.entrySet().stream().filter(e -> "APPROVED".equals(e.getValue()))
                        .map(Map.Entry::getKey).toList();
                if (approvers.size() < min) {
                    boolean self = merger.equalsIgnoreCase(p.author());
                    sink.finding(m, s, p.mergedAt(), "Pull request #" + p.number() + " được merge với "
                                    + approvers.size() + "/" + min + " lượt duyệt" + (self ? " (tự merge)" : ""),
                            Pulls.evidence(p, "approvals", String.valueOf(approvers.size()), "required", String.valueOf(min),
                                    "approvedBy", String.join(", ", approvers), "mergedBy", merger, "author", p.author()));
                }
            }
        }
    }

    /** {@code self-merge}: tác giả tự merge pull request của mình khi chưa có ai khác review. */
    public static final class SelfMerge implements Rule {
        public String type() {
            return "self-merge";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            for (PullRequest p : Pulls.all(ctx)) {
                if (!p.merged() || !Pulls.inWindow(ctx, p) || !Pulls.protectedBase(ctx, spec, p)) {
                    continue;
                }
                String m = ctx.memberOfLogin(p.author());
                if (m == null) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                if (p.author().equalsIgnoreCase(p.mergedBy()) && Pulls.reviewsByOthers(p, p.mergedAt()).isEmpty()) {
                    sink.finding(m, s, p.mergedAt(), "Tự merge pull request #" + p.number() + " khi chưa ai review",
                            Pulls.evidence(p, "mergedBy", p.mergedBy(), "base", p.baseRef()));
                }
            }
        }
    }

    /** {@code pr-size}: tổng dòng có nghĩa của pull request vượt {@code max_meaningful_lines}. */
    public static final class Size implements Rule {
        public String type() {
            return "pr-size";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int max = spec.integer("max_meaningful_lines");
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p) || Pulls.openDraft(p)) {
                    continue;
                }
                String m = ctx.memberOfLogin(p.author());
                OptionalInt lines = Pulls.lines(ctx, p);
                if (m == null || lines.isEmpty()) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                if (lines.getAsInt() > max) {
                    sink.finding(m, s, Pulls.when(p), "Pull request #" + p.number() + " sửa " + lines.getAsInt()
                                    + " dòng có nghĩa (tối đa " + max + ")",
                            Pulls.evidence(p, "lines", String.valueOf(lines.getAsInt()), "max", String.valueOf(max),
                                    "commits", String.valueOf(p.commits().size())));
                }
            }
        }
    }

    /**
     * {@code pr-description}: mô tả trống hoặc ngắn hơn {@code min_chars} sau khi bỏ phần mẫu chưa điền (comment HTML,
     * tiêu đề, dòng checklist).
     */
    public static final class Description implements Rule {
        public String type() {
            return "pr-description";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int min = spec.integer("min_chars");
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p) || Pulls.openDraft(p)) {
                    continue;
                }
                String m = ctx.memberOfLogin(p.author());
                if (m == null) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                String text = cleaned(p.body());
                int chars = text.codePointCount(0, text.length());
                if (chars < min) {
                    sink.finding(m, s, p.createdAt(), chars == 0 ? "Pull request #" + p.number() + " không có mô tả"
                                    : "Mô tả pull request #" + p.number() + " chỉ có " + chars + " ký tự (tối thiểu " + min + ")",
                            Pulls.evidence(p, "chars", String.valueOf(chars), "min", String.valueOf(min),
                                    "template", String.valueOf(p.body() != null && !p.body().isBlank() && chars < min)));
                }
            }
        }

        static String cleaned(String body) {
            if (body == null) {
                return "";
            }
            String s = body.replaceAll("(?s)<!--.*?-->", " ")
                    .replaceAll("(?m)^\\s*#{1,6}\\s.*$", " ")
                    .replaceAll("(?m)^\\s*[-*]\\s*\\[[ xX]?]\\s.*$", " ");
            return s.replaceAll("\\s+", " ").strip();
        }
    }

    /** {@code pr-links-issue}: tiêu đề và mô tả không nhắc tới issue nào, và cũng không liên kết issue trên GitHub. */
    public static final class LinksIssue implements Rule {
        public String type() {
            return "pr-links-issue";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Pattern pattern = Pattern.compile(spec.string("pattern"));
            for (PullRequest p : Pulls.all(ctx)) {
                if (!Pulls.inWindow(ctx, p) || Pulls.openDraft(p)) {
                    continue;
                }
                String m = ctx.memberOfLogin(p.author());
                if (m == null) {
                    continue;
                }
                Subject s = Subject.pull(p.number());
                sink.opportunity(m, s);
                String text = (p.title() == null ? "" : p.title()) + "\n" + (p.body() == null ? "" : p.body());
                boolean linked = p.events().stream().anyMatch(e -> "connected".equals(e.type()));
                if (!linked && !TeamPatterns.find(pattern, text)) {
                    Instant at = p.createdAt();
                    sink.finding(m, s, at, "Pull request #" + p.number() + " không liên kết issue nào",
                            Pulls.evidence(p, "pattern", pattern.pattern()));
                }
            }
        }
    }
}
