package com.contriblens.process;

import com.contriblens.core.identity.Aliases;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyHistoryTest {

    @TempDir
    Path tmp;

    static final String V1 = """
            policy: {name: nhóm, version: 1}
            rules: [{id: FORMAT, type: commit-message-format}]
            """;
    static final String V2 = """
            policy: {name: nhóm, version: 2}
            rules:
              - {id: FORMAT, type: commit-message-format}
              - {id: VAGUE, type: commit-message-vague}
            """;

    @Test
    void rulesAreNotRetroactive() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.at("2026-10-02T08:00:00Z").commit("An <an@x.vn>", "chore: add policy", PolicyHistory.FILE, V1);
            g.at("2026-10-03T08:00:00Z").commit("An <an@x.vn>", "fix: update", "a.txt", "1");
            g.branch("chore/policy-v2");
            g.at("2026-10-04T08:00:00Z").commit("Binh <binh@x.vn>", "chore: stricter policy", PolicyHistory.FILE, V2);
            g.checkout("main");
            g.at("2026-10-05T08:00:00Z").commit("An <an@x.vn>", "feat: misc", "b.txt", "1");
            g.at("2026-10-06T08:00:00Z").merge("An <an@x.vn>", "chore/policy-v2", "Merge pull request #2 from team/chore/policy-v2");
            g.at("2026-10-07T08:00:00Z").commit("An <an@x.vn>", "fix: update", "a.txt", "2");
            g.at("2026-10-08T08:00:00Z").commit("An <an@x.vn>", "chore: broken policy", PolicyHistory.FILE, "policy: [");
            g.at("2026-10-09T08:00:00Z").commit("An <an@x.vn>", "fix: update", "a.txt", "3");
        }
        try (RepoFacts facts = RepoFacts.load(tmp.resolve("r"), "main")) {
            PolicyHistory.Result h = PolicyHistory.read(facts, PolicyHistory.FILE);
            PolicyTimeline t = h.timeline().orElseThrow();
            assertEquals(List.of(1, 2), t.entries().stream().map(e -> e.policy().version()).toList());
            assertEquals("2026-10-06T08:00:00Z", t.entries().get(1).from().toString(), "hiệu lực từ lúc merge vào main");
            assertEquals(1, h.notes().size());
            assertTrue(h.notes().get(0).contains("không hợp lệ"), h.notes().toString());

            ProcessReport p = new ProcessChecker().check(facts, t, Aliases.empty(), false).withNotes(h.notes());
            List<String> vague = p.findings().stream().filter(f -> f.ruleId().equals("VAGUE"))
                    .map(f -> f.at().substring(0, 10)).toList();
            assertEquals(List.of("2026-10-07", "2026-10-08", "2026-10-09"), vague, "commit 03/10 viết trước v2 nên không bị xét VAGUE");
            assertEquals(2, p.policies().size());
            assertEquals(2, p.findings().stream().filter(f -> f.ruleId().equals("VAGUE")).map(Finding::policyVersion)
                    .distinct().findFirst().orElseThrow());
            assertTrue(p.notes().get(0).contains("không hợp lệ"));
        }
    }

    @Test
    void noPolicyFileGivesAnEmptyTimeline() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
        }
        try (RepoFacts facts = RepoFacts.load(tmp.resolve("r"), "main")) {
            assertTrue(PolicyHistory.read(facts, PolicyHistory.FILE).timeline().isEmpty());
        }
    }
}
