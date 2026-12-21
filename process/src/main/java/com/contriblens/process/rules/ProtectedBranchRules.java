package com.contriblens.process.rules;

import com.contriblens.process.RepoFacts;
import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Quy tắc về nhánh được bảo vệ: commit thẳng, kiểu merge, merge ngược, commit dở dang. */
public final class ProtectedBranchRules {

    /** Hậu tố GitHub thêm khi squash merge một pull request: {@code (#12)}. */
    static final Pattern SQUASH_SUFFIX = Pattern.compile("\\(#\\d+\\)$");

    private ProtectedBranchRules() {
    }

    static boolean squash(Commit c) {
        return !c.merge() && SQUASH_SUFFIX.matcher(c.subject()).find();
    }

    /** GitHub "rebase and merge": người commit là GitHub, không có hậu tố squash. */
    static boolean githubRebase(Commit c) {
        return !c.merge() && !squash(c) && c.committer().email().equalsIgnoreCase("noreply@github.com")
                && !c.committer().email().equalsIgnoreCase(c.author().email());
    }

    /** {@code no-direct-commit}. */
    public static final class NoDirectCommit implements Rule {
        public String type() {
            return "no-direct-commit";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Set<String> direct = new HashSet<>();
            Map<String, String> where = new LinkedHashMap<>();
            for (String b : ctx.protectedBranches(spec)) {
                List<Commit> line = ctx.facts().firstParentCommits(b);
                for (int i = 1; i < line.size(); i++) {
                    Commit c = line.get(i);
                    if (!c.merge() && !squash(c) && !githubRebase(c) && direct.add(c.sha())) {
                        where.put(c.sha(), b);
                    }
                }
            }
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.merge() || c.parents().isEmpty()) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                if (direct.contains(c.sha())) {
                    sink.finding(m, s, c.authoredAt(), "Commit thẳng vào " + where.get(c.sha()) + ", không qua pull request",
                            Map.of("branch", where.get(c.sha()), "firstParent", "true", "squashSuffix", "false",
                                    "subject", c.subject()));
                }
            }
        }
    }

    /** {@code merge-commit-policy}: kiểu đưa thay đổi vào nhánh được bảo vệ phải nằm trong danh sách cho phép. */
    public static final class MergePolicy implements Rule {
        public String type() {
            return "merge-commit-policy";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<String> allowed = spec.strings("allowed");
            Set<String> seen = new HashSet<>();
            for (String b : ctx.protectedBranches(spec)) {
                List<Commit> line = ctx.facts().firstParentCommits(b);
                for (int i = 1; i < line.size(); i++) {
                    Commit c = line.get(i);
                    String kind = c.merge() ? "merge" : squash(c) ? "squash" : githubRebase(c) ? "rebase" : null;
                    if (kind == null || !ctx.inWindow(c) || !seen.add(c.sha())) {
                        continue;
                    }
                    if (c.merge() && RepoFacts.mergedBranchName(c.subject()).filter(n -> n.equals(b)).isPresent()) {
                        continue;
                    }
                    String m = ctx.memberOf(c.author());
                    Subject s = Subject.commit(c.sha());
                    sink.opportunity(m, s);
                    if (!allowed.contains(kind)) {
                        sink.finding(m, s, c.authoredAt(), "Đưa vào " + b + " bằng " + kind + ", quy ước chỉ cho phép "
                                + String.join(", ", allowed), Map.of("branch", b, "kind", kind, "subject", c.subject()));
                    }
                }
            }
        }
    }

    /** {@code sync-merge}: merge nhánh được bảo vệ ngược vào nhánh làm việc thay vì rebase. */
    public static final class SyncMerge implements Rule {
        public String type() {
            return "sync-merge";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<String> protectedNames = ctx.protectedBranches(spec);
            Set<String> protectedLine = new HashSet<>();
            for (String b : protectedNames) {
                ctx.facts().firstParentCommits(b).forEach(c -> protectedLine.add(c.sha()));
            }
            Map<String, Commit> merges = new LinkedHashMap<>();
            ctx.commits().stream().filter(Commit::merge).forEach(c -> merges.put(c.sha(), c));
            for (Branch br : ctx.branches()) {
                br.commits().stream().filter(c -> c.merge() && ctx.inWindow(c)).forEach(c -> merges.putIfAbsent(c.sha(), c));
            }
            for (Commit c : merges.values()) {
                if (protectedLine.contains(c.sha())) {
                    continue;
                }
                String m = ctx.memberOf(c.author());
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                String source = RepoFacts.mergedBranchName(c.subject()).orElse(null);
                boolean fromProtected = protectedLine.contains(c.parents().get(1))
                        || source != null && protectedNames.contains(source);
                if (fromProtected) {
                    sink.finding(m, s, c.authoredAt(), "Merge " + (source != null ? source : "nhánh được bảo vệ")
                            + " ngược vào nhánh làm việc (quy ước dùng rebase)", Map.of("subject", c.subject()));
                }
            }
        }
    }

    /** {@code wip-on-protected}: commit dở dang (wip, fixup!, squash!, tmp) lọt vào lịch sử nhánh được bảo vệ. */
    public static final class WipOnProtected implements Rule {
        public String type() {
            return "wip-on-protected";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<String> prefixes = spec.strings("prefixes").stream().map(p -> p.toLowerCase(Locale.ROOT)).toList();
            if (!ctx.protectedBranches(spec).contains(ctx.facts().target())) {
                return;
            }
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.merge()) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                String subject = c.subject().toLowerCase(Locale.ROOT);
                String hit = prefixes.stream().filter(p -> subject.equals(p) || subject.startsWith(p + " ")
                        || subject.startsWith(p + ":") || p.endsWith("!") && subject.startsWith(p)).findFirst().orElse(null);
                if (hit != null) {
                    sink.finding(m, s, c.authoredAt(), "Commit dở dang \"" + c.subject() + "\" nằm trong lịch sử "
                            + ctx.facts().target(), Map.of("subject", c.subject(), "prefix", hit));
                }
            }
        }
    }
}
