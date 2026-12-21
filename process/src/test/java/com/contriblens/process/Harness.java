package com.contriblens.process;

import com.contriblens.core.identity.Aliases;
import com.contriblens.process.policy.PolicyLoader;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Chạy toàn bộ quy tắc đã cài trên một repo thử với một policy. */
public final class Harness {

    private Harness() {
    }

    public static ProcessReport run(Path repo, String branch, String yaml) throws Exception {
        return run(repo, branch, yaml, null);
    }

    public static ProcessReport run(Path repo, String branch, String yaml, java.util.Map<String, Double> points)
            throws Exception {
        return run(repo, branch, yaml, points, null);
    }

    public static ProcessReport run(Path repo, String branch, String yaml, java.util.Map<String, Double> points,
                                    com.contriblens.forge.ForgeData forge) throws Exception {
        PolicyLoader.Result r = PolicyLoader.load(yaml);
        assertTrue(r.ok(), r.problems().toString());
        try (RepoFacts facts = RepoFacts.load(repo, branch)) {
            return new ProcessChecker().check(facts, PolicyTimeline.single(r.policy()), Aliases.empty(), false, points,
                    forge);
        }
    }

    /** Subject của các commit vi phạm quy tắc {@code ruleId}. */
    public static List<String> subjects(ProcessReport r, String ruleId, RepoFacts facts) {
        return r.findings().stream().filter(f -> f.ruleId().equals(ruleId))
                .map(f -> facts.commit(f.subject().id()).map(RepoFacts.Commit::subject).orElse(f.subject().id())).toList();
    }

    public static ProcessReport.Tally tally(ProcessReport r, String ruleId, String member) {
        return r.tallies().stream().filter(t -> t.ruleId().equals(ruleId) && t.memberId().equals(member)).findFirst()
                .orElse(new ProcessReport.Tally(ruleId, member, 0, 0, 0));
    }

    /** Evidence {@code subject} của các vi phạm quy tắc {@code ruleId}. */
    public static List<String> evidence(ProcessReport r, String ruleId, String key) {
        return r.findings().stream().filter(f -> f.ruleId().equals(ruleId)).map(f -> f.evidence().get(key)).toList();
    }
}
