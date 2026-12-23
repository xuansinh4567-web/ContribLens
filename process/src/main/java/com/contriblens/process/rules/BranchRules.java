package com.contriblens.process.rules;

import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Quy tắc về nhánh: tên, độ dài tên, nhánh bị bỏ quên, nhánh sống lâu. */
public final class BranchRules {

    private BranchRules() {
    }

    interface PerBranch {
        void check(Branch b, String member, Subject subject);
    }

    /**
     * Nhánh làm việc có tên, không phải nhánh được bảo vệ hay nhánh được xét, không khớp mẫu miễn, mỗi tên một lần.
     * Người chịu trách nhiệm là tác giả commit đầu tiên chỉ có trên nhánh (gần đúng; giai đoạn D dùng tác giả PR).
     */
    static void eachNamed(RuleContext ctx, RuleSpec spec, PerBranch body) {
        List<Pattern> exempt = Globs.compile(spec.strings("exempt"));
        Set<String> seen = new HashSet<>();
        for (Branch b : ctx.branches()) {
            if (b.name() == null || b.first().isEmpty() || ctx.policy().isProtected(b.name())
                    || b.name().equals(ctx.facts().target()) || Globs.any(exempt, b.name()) || !seen.add(b.name())) {
                continue;
            }
            String m = ctx.memberOf(b.first().get().author());
            if (m != null) {
                body.check(b, m, Subject.branch(b.name()));
            }
        }
    }

    static Map<String, String> evidence(Branch b) {
        return Map.of("branch", b.name(), "source", b.fromRef() ? "ref" : "message merge", "tip", b.tip().substring(0, 7));
    }

    /** {@code branch-name}. */
    public static final class Name implements Rule {
        public String type() {
            return "branch-name";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Pattern p = Pattern.compile(spec.string("pattern"));
            eachNamed(ctx, spec, (b, m, s) -> {
                sink.opportunity(m, s);
                if (!TeamPatterns.find(p, b.name())) {
                    sink.finding(m, s, b.first().get().authoredAt(), "Tên nhánh \"" + b.name() + "\" không theo mẫu "
                            + spec.string("pattern"), evidence(b));
                }
            });
        }
    }

    /** {@code branch-name-length}. */
    public static final class NameLength implements Rule {
        public String type() {
            return "branch-name-length";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int min = spec.integer("min");
            int max = spec.integer("max");
            eachNamed(ctx, spec, (b, m, s) -> {
                sink.opportunity(m, s);
                int n = b.name().length();
                if (n < min || n > max) {
                    sink.finding(m, s, b.first().get().authoredAt(), "Tên nhánh dài " + n + " ký tự (cho phép " + min
                            + "–" + max + ")", evidence(b));
                }
            });
        }
    }

    private static boolean workBranch(RuleContext ctx, Branch b) {
        return b.name() == null || !(ctx.policy().isProtected(b.name()) || b.name().equals(ctx.facts().target()));
    }

    /** {@code stale-branch}: nhánh chưa merge không có commit trong {@code max_days} ngày tính tới HEAD. */
    public static final class Stale implements Rule {
        public String type() {
            return "stale-branch";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int days = spec.integer("max_days");
            for (Branch b : ctx.branches()) {
                if (b.merged() || b.last().isEmpty() || !workBranch(ctx, b)) {
                    continue;
                }
                Commit last = b.last().get();
                String m = ctx.memberOf(last.author());
                Subject s = Subject.branch(b.name());
                sink.opportunity(m, s);
                long idle = Duration.between(last.authoredAt(), ctx.now()).toDays();
                if (idle > days) {
                    sink.finding(m, s, last.authoredAt(), "Nhánh \"" + b.name() + "\" chưa merge, không có commit trong "
                            + idle + " ngày (tối đa " + days + ")", Map.of("branch", b.name(), "lastCommit", last.shortSha(),
                            "idleDays", String.valueOf(idle)));
                }
            }
        }
    }

    /** {@code branch-lifetime}: từ commit đầu của nhánh tới lúc merge dài hơn {@code max_days} ngày. */
    public static final class Lifetime implements Rule {
        public String type() {
            return "branch-lifetime";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int days = spec.integer("max_days");
            for (Branch b : ctx.branches()) {
                if (!b.merged() || b.first().isEmpty() || !workBranch(ctx, b)) {
                    continue;
                }
                Commit first = b.first().get();
                Instant merged = ctx.facts().commit(b.mergeCommit()).map(Commit::authoredAt).orElse(first.authoredAt());
                String m = ctx.memberOf(first.author());
                String name = b.name() != null ? b.name() : "(merge " + b.mergeCommit().substring(0, 7) + ")";
                Subject s = Subject.branch(name);
                sink.opportunity(m, s);
                long life = Duration.between(first.authoredAt(), merged).toDays();
                if (life > days) {
                    sink.finding(m, s, first.authoredAt(), "Nhánh \"" + name + "\" sống " + life + " ngày trước khi merge (tối đa "
                            + days + ")", Map.of("branch", name, "firstCommit", first.shortSha(),
                            "mergeCommit", b.mergeCommit().substring(0, 7), "days", String.valueOf(life)));
                }
            }
        }
    }
}
