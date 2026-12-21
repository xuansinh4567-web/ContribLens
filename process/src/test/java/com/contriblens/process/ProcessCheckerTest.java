package com.contriblens.process;

import com.contriblens.core.identity.Aliases;
import com.contriblens.process.policy.PolicyLoader;
import com.contriblens.process.policy.RuleSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessCheckerTest {

    @TempDir
    Path tmp;

    /** Quy tắc thử: mọi commit thường là một lần xét, subject có "wip" là vi phạm. */
    static final Rule WIP = new Rule() {
        public String type() {
            return "commit-message-vague";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            for (RepoFacts.Commit c : ctx.commits()) {
                if (c.merge()) {
                    continue;
                }
                String m = ctx.memberOf(c.author());
                sink.opportunity(m, Subject.commit(c.sha()));
                if (c.subject().contains("wip")) {
                    sink.finding(m, Subject.commit(c.sha()), c.authoredAt(), "có wip", Map.of("subject", c.subject()));
                }
            }
        }
    };

    static PolicyTimeline policy(String yaml) {
        PolicyLoader.Result r = PolicyLoader.load(yaml);
        assertTrue(r.ok(), r.problems().toString());
        return PolicyTimeline.single(r.policy());
    }

    static final String BASE = """
            policy: {name: thử, version: 1}
            defaults: {protected_branches: [main], ignore_authors: ["ci-bot@x.vn"]}
            rules:
              - {id: VAGUE, type: commit-message-vague}
              - {id: SIZE, type: commit-size}
            """;

    Path repo() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "feat: start", "a.txt", "1");
            String wip = g.commit("An <an@x.vn>", "wip", "a.txt", "2");
            g.branch("feature/login");
            g.commit("Binh <binh@x.vn>", "feat: login wip", "b.txt", "1");
            g.checkout("main");
            g.merge("An <an@x.vn>", "feature/login", "Merge pull request #3 from team/feature/login");
            g.commit("CI <ci-bot@x.vn>", "wip from bot", "c.txt", "1");
            g.branch("feature/abandoned");
            g.commit("Binh <binh@x.vn>", "feat: half done", "d.txt", "1");
            g.checkout("main");
            g.commit("An <an@x.vn>", "docs: readme", "README.md", "x");
            assertEquals(40, wip.length());
        }
        return tmp.resolve("r");
    }

    @Test
    void countsOpportunitiesFindingsAndIgnoresBots() throws Exception {
        try (RepoFacts facts = RepoFacts.load(repo(), "main")) {
            ProcessReport r = new ProcessChecker(Map.of("commit-message-vague", WIP))
                    .check(facts, policy(BASE), Aliases.empty(), false);
            assertEquals(2, r.findings().size(), r.findings().toString());
            ProcessReport.Tally an = r.tallies().stream().filter(t -> t.memberId().equals("an@x.vn")).findFirst().orElseThrow();
            assertEquals(3, an.opportunities());
            assertEquals(1, an.findings());
            assertTrue(r.tallies().stream().noneMatch(t -> t.memberId().contains("ci-bot")), "bot bị bỏ qua");
            assertTrue(r.notes().get(0).contains("SIZE (commit-size)"), r.notes().toString());
            assertEquals("main", r.branch());
        }
    }

    @Test
    void findsMergedAndUnmergedBranches() throws Exception {
        try (RepoFacts facts = RepoFacts.load(repo(), "main")) {
            RepoFacts.Branch login = facts.branches().stream().filter(b -> "feature/login".equals(b.name())).findFirst().orElseThrow();
            assertTrue(login.merged());
            assertEquals(1, login.commits().size());
            RepoFacts.Branch abandoned = facts.branches().stream().filter(b -> "feature/abandoned".equals(b.name())).findFirst().orElseThrow();
            assertTrue(!abandoned.merged() && abandoned.fromRef());
            assertEquals("feat: half done", abandoned.commits().get(0).subject());
            assertEquals(facts.commits().get(facts.commits().size() - 1).committedAt(), facts.now());
        }
    }

    @Test
    void waiversEffectiveDateAndDeterministicJson() throws Exception {
        Path dir = repo();
        String wip;
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            wip = facts.commits().stream().filter(c -> c.subject().equals("wip")).findFirst().orElseThrow().sha();
        }
        String yaml = BASE.replace("version: 1}", "version: 1, effective_from: \"2026-10-01T08:30:00Z\"}") + """
                waivers:
                  - {rule: VAGUE, commit: %s, reason: "đã báo", approved_by: "GV"}
                """.formatted(wip.substring(0, 7));
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            ProcessChecker checker = new ProcessChecker(Map.of("commit-message-vague", WIP));
            ProcessReport r = checker.check(facts, policy(yaml), Aliases.empty(), false);
            Finding waived = r.findings().stream().filter(f -> f.subject().id().equals(wip)).findFirst().orElseThrow();
            assertEquals("GV", waived.waiver().approvedBy());
            ProcessReport.Tally an = r.tallies().stream().filter(t -> t.memberId().equals("an@x.vn")).findFirst().orElseThrow();
            assertEquals(2, an.opportunities(), "commit đầu trước effective_from");
            assertEquals(0, an.findings());
            assertEquals(1, an.waived());
            assertEquals(ProcessJson.write(r), ProcessJson.write(checker.check(facts, policy(yaml), Aliases.empty(), false)));
            assertTrue(ProcessJson.write(r).contains("\"severity\" : \"minor\""));
        }
    }

    @Test
    void laterPolicyVersionsDoNotJudgeOlderCommits() throws Exception {
        Path dir = repo();
        var v1 = PolicyLoader.load("policy: {name: v, version: 1}\nrules:\n  - {id: SIZE, type: commit-size}\n").policy();
        var v2 = PolicyLoader.load(BASE.replace("version: 1", "version: 2")).policy();
        PolicyTimeline t = new PolicyTimeline(List.of(new PolicyTimeline.Entry(null, null, v1),
                new PolicyTimeline.Entry(Instant.parse("2026-10-01T09:30:00Z"), "abc", v2)));
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            ProcessReport r = new ProcessChecker(Map.of("commit-message-vague", WIP)).check(facts, t, Aliases.empty(), false);
            assertTrue(r.findings().stream().allMatch(f -> f.policyVersion() == 2));
            assertEquals(2, r.policies().size());
            assertNull(r.policies().get(0).from());
        }
    }

    @Test
    void readsBranchNamesFromMergeMessages() {
        assertEquals("feature/x", RepoFacts.mergedBranchName("Merge pull request #12 from user/feature/x").orElseThrow());
        assertEquals("feature/x", RepoFacts.mergedBranchName("Merge branch 'feature/x' into develop").orElseThrow());
        assertEquals("feature/x", RepoFacts.mergedBranchName("Merge remote-tracking branch 'origin/feature/x'").orElseThrow());
        assertEquals("main", RepoFacts.mergedBranchName("Merge branch 'main' of https://github.com/a/b").orElseThrow());
        assertTrue(RepoFacts.mergedBranchName("feat: merge carts").isEmpty());
    }
}
