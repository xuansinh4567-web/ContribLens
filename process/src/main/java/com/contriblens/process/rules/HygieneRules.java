package com.contriblens.process.rules;

import com.contriblens.core.git.Person;
import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Quy tắc về dấu vết git: thời điểm commit và danh tính. */
public final class HygieneRules {

    private HygieneRules() {
    }

    /**
     * {@code timestamp-anomaly}: một người tự đặt ngày commit lệch xa lúc commit thật (vd. {@code git commit --date}),
     * ngày nằm sau HEAD, hoặc nhiều commit cùng một giây. Commit do người khác rebase hay cherry-pick (người commit
     * khác tác giả) không bị tính lệch ngày.
     */
    public static final class Timestamp implements Rule {
        public String type() {
            return "timestamp-anomaly";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            long maxHours = spec.integer("max_hours");
            int minSame = spec.integer("min_same");
            Map<String, Integer> sameSecond = new java.util.HashMap<>();
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m != null && !c.merge()) {
                    sameSecond.merge(m + "@" + c.authoredAt().getEpochSecond(), 1, Integer::sum);
                }
            }
            Instant future = ctx.now().plus(Duration.ofHours(maxHours));
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.merge()) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                List<String> problems = new ArrayList<>();
                Map<String, String> evidence = new LinkedHashMap<>();
                evidence.put("authoredAt", c.authoredAt().toString());
                evidence.put("committedAt", c.committedAt().toString());
                long gap = Math.abs(Duration.between(c.authoredAt(), c.committedAt()).toHours());
                boolean samePerson = c.author().email().equalsIgnoreCase(c.committer().email());
                if (samePerson && gap > maxHours) {
                    problems.add("ngày tác giả lệch ngày commit " + gap + " giờ");
                }
                if (c.authoredAt().isAfter(future)) {
                    problems.add("ngày tác giả nằm sau commit mới nhất của nhánh");
                }
                int same = sameSecond.getOrDefault(m + "@" + c.authoredAt().getEpochSecond(), 0);
                if (same >= minSame) {
                    problems.add(same + " commit của cùng người trong cùng một giây");
                }
                if (!problems.isEmpty()) {
                    sink.finding(m, s, c.authoredAt(), "Thời điểm commit bất thường: " + String.join("; ", problems), evidence);
                }
            }
        }
    }

    /**
     * {@code identity-hygiene}: mỗi thành viên một lần xét; vi phạm nếu dùng email mặc định của máy, có quá
     * {@code max_identities} danh tính, hoặc là người commit lại commit của thành viên khác (không phải GitHub).
     */
    public static final class Identity implements Rule {
        public String type() {
            return "identity-hygiene";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int max = spec.integer("max_identities");
            Map<String, Set<Person>> identities = new TreeMap<>();
            Map<String, Integer> rewrote = new TreeMap<>();
            Map<String, Instant> lastSeen = new TreeMap<>();
            List<Commit> all = new ArrayList<>(ctx.commits());
            for (Branch b : ctx.branches()) {
                b.commits().stream().filter(ctx::inWindow).forEach(all::add);
            }
            Set<String> seen = new java.util.HashSet<>();
            for (Commit c : all) {
                if (!seen.add(c.sha())) {
                    continue;
                }
                String m = ctx.memberOf(c.author());
                if (m == null) {
                    continue;
                }
                identities.computeIfAbsent(m, k -> new LinkedHashSet<>()).add(c.author());
                lastSeen.merge(m, c.authoredAt(), (a, b) -> a.isAfter(b) ? a : b);
                String committer = ctx.memberOf(c.committer());
                boolean github = c.committer().email().equalsIgnoreCase("noreply@github.com");
                if (committer != null && !github && !committer.equals(m)) {
                    identities.computeIfAbsent(committer, k -> new LinkedHashSet<>());
                    rewrote.merge(committer, 1, Integer::sum);
                    lastSeen.merge(committer, c.committedAt(), (a, b) -> a.isAfter(b) ? a : b);
                }
            }
            for (var e : identities.entrySet()) {
                String m = e.getKey();
                Subject s = Subject.member(m);
                sink.opportunity(m, s);
                List<String> problems = new ArrayList<>();
                Set<String> defaults = new TreeSet<>();
                e.getValue().forEach(p -> {
                    if (machineDefault(p.email())) {
                        defaults.add(p.email());
                    }
                });
                if (!defaults.isEmpty()) {
                    problems.add("dùng email mặc định của máy: " + String.join(", ", defaults));
                }
                if (e.getValue().size() > max) {
                    problems.add(e.getValue().size() + " danh tính git (tối đa " + max + ")");
                }
                if (rewrote.containsKey(m)) {
                    problems.add("là người commit lại " + rewrote.get(m) + " commit của thành viên khác");
                }
                if (!problems.isEmpty()) {
                    Map<String, String> evidence = new LinkedHashMap<>();
                    evidence.put("identities", String.join("; ", e.getValue().stream().map(p -> p.name() + " <" + p.email() + ">").sorted().toList()));
                    sink.finding(m, s, lastSeen.get(m), "Danh tính git: " + String.join("; ", problems), evidence);
                }
            }
        }

        /** Email git tự điền khi chưa cấu hình {@code user.email}. */
        static boolean machineDefault(String email) {
            String e = email.toLowerCase(Locale.ROOT);
            return !e.contains("@") || e.endsWith(".local") || e.endsWith(".localdomain") || e.endsWith("@localhost")
                    || e.contains("(none)") || e.matches(".*@(desktop|laptop|pc|admin|win)-[a-z0-9]+.*");
        }
    }
}
