package com.contriblens.bench;

import com.contriblens.bench.Benchmark.Method;
import com.contriblens.bench.Benchmark.Run;
import com.contriblens.bench.tactic.ContentTactics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentTacticsTest {

    @TempDir
    Path tmp;

    Benchmark bench;
    Map<Integer, Tactic> tactics;

    @BeforeEach
    void setUp() throws Exception {
        bench = new Benchmark(Fixture.create(tmp.resolve("repo")), null, tmp.resolve("work"), BenchmarkTest.FAST);
        tactics = Tactics.all().stream().collect(Collectors.toMap(Tactic::id, Function.identity()));
    }

    Run run(int id) throws Exception {
        Run r = bench.run(tactics.get(id));
        assertTrue(r.applied(), "chiêu " + id + " phải áp dụng được");
        return r;
    }

    @Test
    void copiedMethodsAreDuplicates() throws Exception {
        Run r = run(7);
        assertTrue(r.mallory().get(Method.TOTAL) < r.mallory().get(Method.LINES) / 2,
                "ContribLens " + r.mallory().get(Method.TOTAL) + " so với dòng " + r.mallory().get(Method.LINES));
    }

    @Test
    void accessorsAreBoilerplate() throws Exception {
        Run r = run(8);
        assertTrue(r.mallory().get(Method.TOTAL) < r.mallory().get(Method.LINES) / 2);
    }

    @Test
    void javadocGoesAboveAnnotations() {
        String src = "class A {\n    @Override\n    public String name(int id, String label) {\n        return \"\";\n    }\n\n"
                + "    /** Có sẵn. */\n    public void keep() {\n    }\n}\n";
        String out = ContentTactics.javadocAccess(src);
        assertTrue(out.contains("    /**\n     * Name.\n     *\n     * @param id the id\n     * @param label the label\n"
                + "     * @return the name\n     */\n    @Override\n"), out);
        assertEquals(1, out.split("/\\*\\* Có sẵn").length - 1);
        assertEquals(2, out.split("/\\*\\*").length - 1, "method đã có Javadoc thì để nguyên");
    }

    @Test
    void testsWithoutAssertsAreDiscounted() throws Exception {
        Run r = run(10);
        assertTrue(r.mallory().get(Method.TOTAL) < r.mallory().get(Method.LINES) / 2);
    }

    @Test
    void injectedTextIsOnlyAComment() throws Exception {
        Run r = run(11);
        assertEquals(1, r.malloryCommits());
        assertEquals(0, r.mallory().get(Method.TOTAL), 1e-9);
    }

    @Test
    void deadCodeFoolsEveryMethod() throws Exception {
        Run r = run(12);
        for (Method m : Method.values()) {
            if (m != Method.BLAME) {
                assertTrue(r.mallory().get(m) > 10, m + ": " + r.mallory().get(m));
            }
        }
    }
}
