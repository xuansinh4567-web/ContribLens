package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquashMergeTest {

    @TempDir
    Path dir;

    static String functions(String prefix, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append("def ").append(prefix).append(i).append("(items):\n    return sum(items) * ").append(i).append("\n");
        }
        return b.toString();
    }

    record Fixture(String an, String binh, String squash) {
    }

    /** An viết 40 dòng, Bình 20 dòng trên nhánh feature; pull request được squash thành một commit đứng tên An. */
    private Fixture squash(TestRepo t) {
        t.at("2026-09-01T08:00:00Z").write("README.md", "shop\n").commit("An", "an@x.vn", "chore: init");
        String an = t.branch("feature/cart").write("app/cart.py", functions("cart", 20)).commit("An", "an@x.vn", "feat: cart");
        String binh = t.write("app/tax.py", functions("tax", 10)).commit("Binh", "binh@home.vn", "feat: tax");
        t.checkout("main").write("app/cart.py", functions("cart", 20)).write("app/tax.py", functions("tax", 10));
        String squash = t.commit("An", "an@x.vn", "feat: cart and tax (#4)\n\nCo-authored-by: Binh <binh@home.vn>");
        return new Fixture(an, binh, squash);
    }

    private static CommitReport commit(AnalysisReport r, String sha) {
        return r.commits().stream().filter(c -> c.sha().equals(sha)).findFirst().orElseThrow();
    }

    @Test
    void squashedPullRequestIsCreditedByTheLinesEachAuthorWrote() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            Fixture f = squash(t);
            AnalysisOptions base = AnalysisOptions.defaults().withBlame(false).withRefactorings(false);

            AnalysisReport equal = new Analyzer(base).analyze(t.dir());
            assertEquals(Map.of("an@x.vn", 0.5, "binh@home.vn", 0.5), commit(equal, f.squash()).creditShares());

            AnalysisReport split = new Analyzer(base.withSquashMerges(Map.of(f.squash(), List.of(f.an(), f.binh()))))
                    .analyze(t.dir());
            CommitReport c = commit(split, f.squash());
            assertEquals(0.6667, c.creditShares().get("an@x.vn"), 1e-9);
            assertEquals(0.3333, c.creditShares().get("binh@home.vn"), 1e-9);
            assertTrue(c.reasons().stream().anyMatch(s -> s.contains("An 67%, Binh 33%")), c.reasons().toString());
            double init = split.commits().get(0).contribution().total();
            double an = split.member("an@x.vn").orElseThrow().contribution().total() - init;
            double binh = split.member("binh@home.vn").orElseThrow().contribution().total();
            assertEquals(2.0, an / binh, 1e-3);
            assertTrue(split.notes().stream().anyMatch(n -> n.startsWith("Chia điểm 1 commit squash")), split.notes().toString());
        }
    }

    @Test
    void missingOriginalCommitsKeepTheEqualSplit() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            Fixture f = squash(t);
            AnalysisReport r = new Analyzer(AnalysisOptions.defaults().withBlame(false).withRefactorings(false)
                    .withSquashMerges(Map.of(f.squash(), List.of(f.an(), "0123456789abcdef0123456789abcdef01234567"))))
                    .analyze(t.dir());
            assertEquals(Map.of("an@x.vn", 0.5, "binh@home.vn", 0.5), commit(r, f.squash()).creditShares());
            assertTrue(r.notes().stream().anyMatch(n -> n.contains("không còn đủ commit gốc")), r.notes().toString());
        }
    }
}
