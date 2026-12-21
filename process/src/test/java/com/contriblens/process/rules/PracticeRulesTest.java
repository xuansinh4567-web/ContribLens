package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PracticeRulesTest {

    @TempDir
    Path tmp;

    @Test
    void testsWithCode() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "README.md", "x");
            g.commit("An <an@x.vn>", "feat: cart", "src/main/java/Cart.java", "class Cart {}", "src/test/java/CartTest.java", "t");
            g.commit("An <an@x.vn>", "fix: cart total", "src/main/java/Cart.java", "class Cart { }");
            g.branch("feature/pay");
            g.commit("Binh <binh@x.vn>", "feat: pay", "src/main/java/Pay.java", "class Pay {}");
            g.commit("Binh <binh@x.vn>", "test: pay", "src/test/java/PayTest.java", "t");
            g.checkout("main");
            g.merge("An <an@x.vn>", "feature/pay", "Merge pull request #1 from team/feature/pay");
            g.commit("An <an@x.vn>", "docs: readme", "README.md", "y");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules: [{id: T, type: tests-with-code}]
                """);
        assertEquals(List.of("fix: cart total"), Harness.evidence(p, "T", "subject"), "nhánh feature/pay có test ở commit sau");
        assertEquals(2, Harness.tally(p, "T", "an@x.vn").opportunities());
        assertEquals(1, Harness.tally(p, "T", "binh@x.vn").opportunities());
    }

    @Test
    void fixStorm() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "feat: login", "Login.java", "0");
            g.at("2026-10-01T09:00:00Z").commit("An <an@x.vn>", "fix: login", "Login.java", "1");
            g.at("2026-10-01T10:00:00Z").commit("Binh <binh@x.vn>", "sửa login", "Login.java", "2");
            g.at("2026-10-01T11:00:00Z").commit("An <an@x.vn>", "fix: login again", "Login.java", "3");
            g.at("2026-10-05T11:00:00Z").commit("An <an@x.vn>", "fix: other", "Other.java", "1");
            g.at("2026-10-07T11:00:00Z").commit("An <an@x.vn>", "fix: other 2", "Other.java", "2");
            g.at("2026-10-09T11:00:00Z").commit("An <an@x.vn>", "fix: other 3", "Other.java", "3");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules: [{id: F, type: fix-storm}]
                """);
        assertEquals(List.of("Login.java"), Harness.evidence(p, "F", "files"), "Other.java sửa cách nhau 2 ngày");
        assertEquals(3, Harness.evidence(p, "F", "commits").get(0).split(", ").length);
        assertEquals(5, Harness.tally(p, "F", "an@x.vn").opportunities());
    }

    @Test
    void deadlineCrammingPrefersContributionPoints() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.at("2026-10-02T08:00:00Z").commit("An <an@x.vn>", "feat: early", "A.java", "a\nb\nc\nd\ne\nf\n");
            g.at("2026-10-09T08:00:00Z").commit("An <an@x.vn>", "feat: late", "B.java", "a\n");
            g.at("2026-10-02T09:00:00Z").commit("Binh <binh@x.vn>", "feat: some", "C.java", "a\n");
            g.at("2026-10-09T09:00:00Z").commit("Binh <binh@x.vn>", "feat: most", "D.java", "a\nb\nc\nd\ne\n");
        }
        String policy = """
                policy: {name: t, version: 1, timezone: UTC}
                rules: [{id: D, type: deadline-cramming, params: {deadlines: ["2026-10-10"], hours: 48}}]
                """;
        ProcessReport lines = Harness.run(tmp.resolve("r"), "main", policy);
        assertEquals(1, lines.findings().size());
        assertEquals("binh@x.vn", lines.findings().get(0).memberId());
        assertTrue(lines.findings().get(0).evidence().get("measure").startsWith("số dòng"));

        List<String> shas = TestGit.log(tmp.resolve("r"));
        Map<String, Double> points = Map.of(shas.get(1), 1.0, shas.get(2), 9.0, shas.get(3), 5.0, shas.get(4), 5.0);
        ProcessReport pts = Harness.run(tmp.resolve("r"), "main", policy, points);
        assertEquals(List.of("an@x.vn"), pts.findings().stream().map(f -> f.memberId()).toList(),
                "theo điểm, An dồn 90% việc vào 2 ngày cuối, Bình 50%");
        assertEquals("2026-10-10T00:00:00Z: 90%", pts.findings().get(0).evidence().get("deadlines"));
    }

    @Test
    void aiTraceRequired() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "README.md", "x");
            g.commit("An <an@x.vn>", "chore: add assistant rules", "CLAUDE.md", "rules");
            g.commit("Binh <binh@x.vn>", "chore: cursor rules\n\nAssisted-by: Cursor", ".cursorrules", "r");
            g.commit("Binh <binh@x.vn>", "feat: page", "Page.jsx", "p");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules: [{id: AI, type: ai-trace-required}]
                """);
        assertEquals(List.of("chore: add assistant rules"), Harness.evidence(p, "AI", "subject"));
        assertEquals(1, Harness.tally(p, "AI", "binh@x.vn").opportunities());
    }
}
