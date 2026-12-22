package com.contriblens.process;

import com.contriblens.core.git.Person;
import com.contriblens.core.identity.Aliases;
import com.contriblens.core.identity.IdentityResolver;
import com.contriblens.core.identity.Member;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.Snapshot;
import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.RuleSpec;
import com.contriblens.process.policy.RuleType;
import com.contriblens.process.policy.RuleTypes;
import com.contriblens.process.policy.Waiver;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Chạy các quy tắc của policy trên lịch sử git và gom vi phạm, số lần xét, miễn trừ. */
public final class ProcessChecker {

    private final Map<String, Rule> rules;
    private final AiEvaluator ai;
    private final List<AiDecision> decisions;
    private final java.util.function.Predicate<Instant> range;

    public ProcessChecker() {
        this(Rules.all());
    }

    ProcessChecker(Map<String, Rule> rules) {
        this(rules, null, List.of(), null);
    }

    private ProcessChecker(Map<String, Rule> rules, AiEvaluator ai, List<AiDecision> decisions,
                           java.util.function.Predicate<Instant> range) {
        this.rules = Map.copyOf(rules);
        this.ai = ai;
        this.decisions = List.copyOf(decisions);
        this.range = range;
    }

    /** @param ai phần AI đánh giá cho quy tắc {@code llm-judge}; {@code null} thì các quy tắc đó bị bỏ qua kèm ghi chú */
    public ProcessChecker(AiEvaluator ai) {
        this(Rules.all(), ai, List.of(), null);
    }

    /** Tính cả các kết quả AI đã có người xác nhận hoặc bác bỏ, kể cả khi lần chạy này không gọi AI. */
    public ProcessChecker withDecisions(List<AiDecision> decisions) {
        return new ProcessChecker(rules, ai, decisions, range);
    }

    /**
     * Chỉ xét những gì xảy ra trong một khoảng thời gian, vd. một tuần. Quy tắc xét cả quá trình của một người (như dồn việc
     * sát hạn) và quy tắc AI không có nghĩa trong một khoảng ngắn nên bị bỏ qua.
     */
    public ProcessChecker within(java.util.function.Predicate<Instant> range) {
        return new ProcessChecker(rules, ai, decisions, range);
    }

    private record Key(String ruleId, String memberId, Subject subject) {
    }

    public ProcessReport check(RepoFacts facts, PolicyTimeline timeline, Aliases aliases, boolean mergeByName) {
        return check(facts, timeline, aliases, mergeByName, null);
    }

    /**
     * @param points điểm đóng góp theo commit (sha → điểm) từ phân tích đóng góp, cho các quy tắc đo khối lượng việc;
     *               {@code null} khi không có
     */
    public ProcessReport check(RepoFacts facts, PolicyTimeline timeline, Aliases aliases, boolean mergeByName,
                               Map<String, Double> points) {
        return check(facts, timeline, aliases, mergeByName, points, null);
    }

    /**
     * @param forge dữ liệu GitHub cho các quy tắc về pull request, review, CI và issue; {@code null} thì các quy tắc
     *              đó bị bỏ qua kèm ghi chú
     */
    public ProcessReport check(RepoFacts facts, PolicyTimeline timeline, Aliases aliases, boolean mergeByName,
                               Map<String, Double> points, ForgeData forge) {
        Set<Person> people = new LinkedHashSet<>();
        for (Commit c : facts.commits()) {
            people.add(c.author());
        }
        for (Branch b : facts.branches()) {
            b.commits().forEach(c -> people.add(c.author()));
        }
        IdentityResolver resolver = IdentityResolver.build(people, aliases, mergeByName);
        List<String> notes = new ArrayList<>();
        Map<String, Member> logins = forge == null ? Map.of() : GitHubLogins.build(resolver, facts, forge, notes::add);

        Set<Key> opportunities = new LinkedHashSet<>();
        List<Finding> findings = new ArrayList<>();
        Set<String> needGitHub = new LinkedHashSet<>();
        Set<String> needAi = new LinkedHashSet<>();
        List<AiReview> aiReviews = new ArrayList<>();
        Map<String, ProcessReport.RuleInfo> ruleInfo = new LinkedHashMap<>();
        Set<String> unsupported = new LinkedHashSet<>();
        List<PolicyTimeline.Entry> entries = timeline.entries();

        for (int i = 0; i < entries.size(); i++) {
            Policy p = entries.get(i).policy();
            final int index = i;
            boolean last = i == entries.size() - 1;
            for (RuleSpec spec : p.rules()) {
                RuleType type = RuleTypes.find(spec.type()).orElseThrow();
                ruleInfo.put(spec.id(), new ProcessReport.RuleInfo(spec.id(), spec.type(), spec.severity(),
                        type.description(), p.version()));
                Rule rule = rules.get(spec.type());
                if (type.github() && forge == null) {
                    needGitHub.add(spec.id());
                    continue;
                }
                boolean member = type.subject() == RuleType.Subject.MEMBER;
                if (range != null && (member || type.ai())) {
                    continue;
                }
                if (type.ai()) {
                    decide(spec, p, facts, forge, last, opportunities, findings);
                    if (ai == null || !p.llm().enabled()) {
                        needAi.add(spec.id());
                    } else {
                        aiReviews.addAll(ai.evaluate(context(facts, p, resolver, t -> timeline.covers(index, t), points,
                                forge, logins), spec, notes::add));
                    }
                    continue;
                }
                if (rule == null) {
                    unsupported.add(spec.id() + " (" + spec.type() + ")");
                    continue;
                }
                if (member && !last) {
                    continue;
                }
                RuleContext ctx = context(facts, p, resolver, t -> (member || timeline.covers(index, t)) && (range == null || range.test(t)), points, forge,
                        logins);
                rule.check(ctx, spec, new Rule.Sink() {
                    @Override
                    public void opportunity(String memberId, Subject subject) {
                        if (memberId != null) {
                            opportunities.add(new Key(spec.id(), memberId, subject));
                        }
                    }

                    @Override
                    public void finding(String memberId, Subject subject, Instant at, String message,
                                        Map<String, String> evidence) {
                        if (memberId == null) {
                            return;
                        }
                        opportunities.add(new Key(spec.id(), memberId, subject));
                        findings.add(new Finding(spec.id(), spec.type(), p.version(), spec.severity(), subject, memberId,
                                at.toString(), evidence, message, null));
                    }
                });
            }
        }
        if (!needGitHub.isEmpty()) {
            notes.add("Cần dữ liệu GitHub (chạy với --github), bỏ qua: " + String.join(", ", needGitHub) + ".");
        }
        if (!needAi.isEmpty()) {
            notes.add("Quy tắc AI đánh giá không chạy (cần llm.enabled: true trong policy và --allow-llm): "
                    + String.join(", ", needAi) + ".");
        }
        if (!unsupported.isEmpty()) {
            notes.add("Chưa hỗ trợ, bỏ qua: " + String.join(", ", unsupported) + ".");
        }

        aiReviews.replaceAll(a -> decisions.stream().filter(d -> d.covers(a)).findFirst().map(a::withDecision).orElse(a));

        List<Finding> result = new ArrayList<>();
        for (Finding f : findings) {
            result.add(waiver(f, timeline, facts).map(f::withWaiver).orElse(f));
        }
        result.sort(Comparator.comparing((Finding f) -> -f.severity().weight).thenComparing(Finding::at)
                .thenComparing(Finding::ruleId).thenComparing(f -> f.subject().id()).thenComparing(Finding::memberId)
                .thenComparing(Finding::message));

        Map<String, int[]> counts = new TreeMap<>();
        for (Key k : opportunities) {
            counts.computeIfAbsent(k.ruleId() + "\u0000" + k.memberId(), x -> new int[3])[0]++;
        }
        for (Finding f : result) {
            counts.computeIfAbsent(f.ruleId() + "\u0000" + f.memberId(), x -> new int[3])[f.waived() ? 2 : 1]++;
        }
        List<ProcessReport.Tally> tallies = new ArrayList<>();
        counts.forEach((k, v) -> {
            String[] parts = k.split("\u0000");
            tallies.add(new ProcessReport.Tally(parts[0], parts[1], v[0], v[1], v[2]));
        });

        List<ExceptionRequest> exceptions = ExceptionRequest.of(facts.commits(), c -> resolver.resolve(c.author()).id(), result);
        List<Collaboration> collaboration = forge == null ? List.of() : Collaboration.of(forge, logins);

        Map<String, String> names = new TreeMap<>();
        Map<String, Member> byId = new HashMap<>();
        resolver.identities().keySet().forEach(m -> byId.put(m.id(), m));
        logins.values().forEach(m -> byId.putIfAbsent(m.id(), m));
        tallies.forEach(t -> names.put(t.memberId(), byId.containsKey(t.memberId())
                ? byId.get(t.memberId()).displayName() : t.memberId()));
        exceptions.forEach(x -> names.put(x.memberId(), byId.get(x.memberId()).displayName()));
        aiReviews.forEach(a -> names.put(a.memberId(), byId.containsKey(a.memberId())
                ? byId.get(a.memberId()).displayName() : a.memberId()));
        collaboration.forEach(c -> names.put(c.memberId(), byId.get(c.memberId()).displayName()));
        List<ProcessReport.MemberInfo> members = new ArrayList<>();
        names.forEach((id, n) -> members.add(new ProcessReport.MemberInfo(id, n)));

        List<ProcessReport.PolicyVersion> versions = new ArrayList<>();
        for (PolicyTimeline.Entry e : entries) {
            versions.add(new ProcessReport.PolicyVersion(e.policy().version(), e.policy().name(), e.commit(),
                    e.from() == null ? null : e.from().toString(), e.policy().sha256()));
        }
        return new ProcessReport(
                new ProcessReport.Fingerprint(facts.head(), timeline.latest().sha256(),
                        forge == null ? null : Snapshot.sha256(forge), ProcessReport.ENGINE_VERSION),
                facts.target(), versions, List.copyOf(ruleInfo.values()), members, result, tallies,
                Compliance.byRule(List.copyOf(ruleInfo.values()), tallies),
                Compliance.byMember(List.copyOf(ruleInfo.values()), tallies, result), collaboration, aiReviews, exceptions,
                timeline.latest().manualChecks(), notes);
    }

    /** Kết quả AI đã có người quyết định được tính như một lần xét bình thường. */
    private void decide(RuleSpec spec, Policy p, RepoFacts facts, ForgeData forge, boolean last, Set<Key> opportunities,
                        List<Finding> findings) {
        if (!last) {
            return; // quyết định nêu mã quy tắc, không nêu phiên bản: chỉ tính một lần, theo phiên bản mới nhất
        }
        for (AiDecision d : decisions) {
            boolean exists = d.subject().kind() == Subject.Kind.COMMIT ? facts.commit(d.subject().id()).isPresent()
                    : forge == null || forge.pulls().stream().anyMatch(x -> String.valueOf(x.number()).equals(d.subject().id()));
            if (!d.ruleId().equals(spec.id()) || !exists) {
                continue;
            }
            opportunities.add(new Key(spec.id(), d.memberId(), d.subject()));
            if (d.violation()) {
                Map<String, String> e = new TreeMap<>(Map.of("decidedBy", d.by(), "aiVerdict", d.verdict()));
                String why = d.note() != null && !d.note().isBlank() ? d.note() : d.reason();
                findings.add(new Finding(spec.id(), spec.type(), p.version(), spec.severity(), d.subject(), d.memberId(), d.at(),
                        e, "Chưa đạt theo đánh giá đã được " + d.by() + " xác nhận" + (why == null || why.isBlank() ? "" : ": " + why),
                        null));
            }
        }
    }

    private static RuleContext context(RepoFacts facts, Policy p, IdentityResolver resolver,
                                       java.util.function.Predicate<Instant> window, Map<String, Double> points,
                                       ForgeData forge, Map<String, Member> logins) {
        java.util.function.Predicate<Instant> effective = t -> p.effectiveFrom() == null || !t.isBefore(p.effectiveFrom());
        java.util.function.Predicate<Instant> both = window.and(effective);
        List<Commit> commits = facts.commits().stream().filter(c -> both.test(c.authoredAt())).toList();
        List<Branch> branches = facts.branches().stream().filter(b -> {
            Instant t = b.merged() ? facts.commit(b.mergeCommit()).map(Commit::authoredAt).orElse(null)
                    : b.last().map(Commit::authoredAt).orElse(null);
            return t != null && both.test(t);
        }).toList();
        return new RuleContext(facts, p, resolver::resolve, commits, branches, both, points, forge, logins::get);
    }

    /** Miễn trừ của phiên bản đã sinh ra vi phạm hoặc của phiên bản mới nhất (miễn trừ thường được thêm sau). */
    private static java.util.Optional<Waiver> waiver(Finding f, PolicyTimeline timeline, RepoFacts facts) {
        String sha = f.subject().kind() == Subject.Kind.COMMIT ? f.subject().id() : null;
        String branch = f.subject().kind() == Subject.Kind.BRANCH ? f.subject().id() : null;
        Integer number = f.subject().kind() == Subject.Kind.PULL_REQUEST || f.subject().kind() == Subject.Kind.ISSUE
                ? Integer.valueOf(f.subject().id()) : null;
        List<Waiver> candidates = new ArrayList<>(timeline.latest().waivers());
        for (PolicyTimeline.Entry e : timeline.entries()) {
            if (e.policy().version() == f.policyVersion()) {
                candidates.addAll(e.policy().waivers());
            }
        }
        return candidates.stream().filter(w -> w.covers(f.ruleId(), sha, branch, number, f.memberId())).findFirst();
    }
}
