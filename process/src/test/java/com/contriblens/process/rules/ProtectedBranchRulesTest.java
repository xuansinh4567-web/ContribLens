package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProtectedBranchRulesTest {

    @TempDir
    Path tmp;

    Path repo() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.commit("An <an@x.vn>", "feat: direct to main", "a.txt", "1");
            g.branch("feature/cart");
            g.commit("Binh <binh@x.vn>", "feat: cart", "b.txt", "1");
            g.checkout("main");
            g.commit("An <an@x.vn>", "wip: half done", "a.txt", "2");
            g.checkout("feature/cart");
            g.merge("Binh <binh@x.vn>", "main", "Merge branch 'main' into feature/cart");
            g.commit("Binh <binh@x.vn>", "feat: cart total", "b.txt", "2");
            g.checkout("main");
            g.merge("An <an@x.vn>", "feature/cart", "Merge pull request #4 from team/feature/cart");
            g.committer("GitHub <noreply@github.com>", "2026-10-02T10:00:00Z");
            g.commit("Binh <binh@x.vn>", "feat: checkout page (#5)", "c.txt", "1");
            g.committer("GitHub <noreply@github.com>", "2026-10-02T11:00:00Z");
            g.commit("Cuong <cuong@x.vn>", "feat: receipt", "d.txt", "1");
        }
        return tmp.resolve("r");
    }

    @Test
    void protectedBranchRules() throws Exception {
        ProcessReport p = Harness.run(repo(), "main", """
                policy: {name: t, version: 1}
                rules:
                  - {id: D, type: no-direct-commit, severity: major}
                  - {id: M, type: merge-commit-policy, params: {allowed: [merge, squash]}}
                  - {id: S, type: sync-merge}
                  - {id: W, type: wip-on-protected}
                """);
        assertEquals(List.of("feat: direct to main", "wip: half done"), Harness.evidence(p, "D", "subject"));
        assertEquals(2, Harness.tally(p, "D", "an@x.vn").opportunities(), "commit đầu tiên của repo không bị xét");
        assertEquals(3, Harness.tally(p, "D", "binh@x.vn").opportunities(), "merge commit không bị xét");
        assertEquals(List.of("rebase"), Harness.evidence(p, "M", "kind"));
        assertEquals(3, Harness.tally(p, "M", "an@x.vn").opportunities() + Harness.tally(p, "M", "binh@x.vn").opportunities()
                + Harness.tally(p, "M", "cuong@x.vn").opportunities());
        assertEquals(List.of("Merge branch 'main' into feature/cart"), Harness.evidence(p, "S", "subject"));
        assertEquals(List.of("wip: half done"), Harness.evidence(p, "W", "subject"));
    }
}
