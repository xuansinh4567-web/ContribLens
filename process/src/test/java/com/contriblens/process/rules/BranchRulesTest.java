package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BranchRulesTest {

    @TempDir
    Path tmp;

    Path repo() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.branch("feature/booking");
            g.commit("Binh <binh@x.vn>", "feat: booking", "b.txt", "1");
            g.checkout("main");
            g.at("2026-10-12T08:00:00Z").merge("An <an@x.vn>", "feature/booking", "Merge pull request #1 from team/feature/booking");
            g.branch("Hoang_fix");
            g.commit("Cuong <cuong@x.vn>", "fix: typo", "c.txt", "1");
            g.checkout("main");
            g.merge("An <an@x.vn>", "Hoang_fix", "Merge pull request #2 from team/Hoang_fix");
            g.deleteBranch("Hoang_fix");
            g.branch("dependabot/npm/axios");
            g.commit("dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com>", "chore: bump", "d.txt", "1");
            g.checkout("main");
            g.branch("feature/old-idea");
            g.at("2026-10-13T08:00:00Z").commit("Dung <dung@x.vn>", "feat: idea", "e.txt", "1");
            g.checkout("main");
            g.at("2026-11-20T08:00:00Z").commit("An <an@x.vn>", "docs: notes", "f.txt", "1");
        }
        return tmp.resolve("r");
    }

    static final String POLICY = """
            policy: {name: t, version: 1}
            rules:
              - {id: N, type: branch-name, params: {pattern: "^(feature|fix)/[a-z0-9-]+$"}}
              - {id: L, type: branch-name-length, params: {max: 12}}
              - {id: S, type: stale-branch, params: {max_days: 14}}
              - {id: T, type: branch-lifetime, params: {max_days: 7}}
            """;

    @Test
    void branchRules() throws Exception {
        ProcessReport p = Harness.run(repo(), "main", POLICY);
        assertEquals(List.of("Hoang_fix"), Harness.evidence(p, "N", "branch"), "tên lấy từ message merge, dependabot được miễn");
        assertEquals(1, Harness.tally(p, "N", "cuong@x.vn").findings());
        assertEquals(List.of("feature/booking", "feature/old-idea"), Harness.evidence(p, "L", "branch"));
        assertEquals(List.of("feature/old-idea"), Harness.evidence(p, "S", "branch"));
        assertEquals("38", Harness.evidence(p, "S", "idleDays").get(0));
        assertEquals(List.of("feature/booking"), Harness.evidence(p, "T", "branch"));
        assertEquals(1, Harness.tally(p, "T", "binh@x.vn").findings());
    }
}
