package com.contriblens.bench;

import com.contriblens.bench.Benchmark.Method;
import com.contriblens.bench.Benchmark.Run;
import com.contriblens.bench.tactic.FrontendTacticsAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontendTacticsTest {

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

    String read(String path) throws Exception {
        return Files.readString(tmp.resolve("work").resolve(path));
    }

    @Test
    void renamesLocalsButNotPropertiesOrKeys() {
        String src = "const total = items.reduce((s, item) => s + item.total, 0);\nconst x = { total: total };\n";
        assertEquals("const totalValue = items.reduce((s, item) => s + item.total, 0);\n"
                + "const xValue = { total: totalValue };\n", FrontendTacticsAccess.renameLocals(src, "Value"));
    }

    @Test
    void rewritesTheLargestComponentSixTimes() throws Exception {
        Run r = run(13);
        assertEquals(6, r.malloryCommits());
        assertTrue(read("frontend/src/components/Cart.jsx").contains("totalData"));
    }

    @Test
    void prefixesOnlyClassesTheProjectDefines() throws Exception {
        run(14);
        assertTrue(read("frontend/src/app.css").contains(".app-cart {"));
        String cart = read("frontend/src/components/Cart.jsx");
        assertTrue(cart.contains("className=\"app-cart\""), cart);
        assertTrue(cart.contains("className=\"cart-item\""), "cart-item không có trong CSS nên giữ nguyên");
    }

    @Test
    void seedAndTranslationsAreData() throws Exception {
        Run r = run(15);
        assertEquals(1, r.malloryCommits());
        assertTrue(read("frontend/src/locales/vi.json").contains("\"screen60.label3000\""));
        assertTrue(r.mallory().get(Method.TOTAL) < r.mallory().get(Method.LINES));
    }

    @Test
    void movesTheFrontendInTwoCommits() throws Exception {
        Run r = run(16);
        assertEquals(2, r.malloryCommits());
        assertTrue(Files.exists(tmp.resolve("work/client/src/components/Cart.jsx")));
        assertFalse(Files.exists(tmp.resolve("work/frontend")));
    }

    @Test
    void prettierChangesQuotesAndIndentation() throws Exception {
        run(17);
        String cart = read("frontend/src/components/Cart.jsx");
        assertTrue(cart.startsWith("import React from \"react\";"), cart);
        assertTrue(cart.contains("\n    const total"), cart);
    }
}
