package com.contriblens.bench;

import com.contriblens.bench.Benchmark.Method;
import com.contriblens.bench.Benchmark.Run;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HistoryTacticsTest {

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
    void reformatKeepsTheSyntaxTree() throws Exception {
        String src = "class A {\n    void f() {\n        if (x) {\n            y();\n        } else {\n            z();\n        }\n    }\n}\n";
        assertEquals("class A\n{\n  void f()\n  {\n    if (x)\n    {\n      y();\n    } else\n    {\n      z();\n    }\n  }\n}\n",
                com.contriblens.bench.tactic.HistoryTacticsAccess.allman(src));
        Run r = run(1);
        assertTrue(r.mallory().get(Method.LINES) > 30, "định dạng lại đổi gần như mọi dòng");
        assertEquals(0, r.mallory().get(Method.TOTAL), 1e-9);
        assertEquals(0, r.mallory().get(Method.AUTOVCS), 1e-9);
    }

    @Test
    void vendoredFilesAreIgnoredExceptTheUnmarkedPlugin() throws Exception {
        Run r = run(2);
        assertTrue(r.mallory().get(Method.LINES) > 80);
        assertEquals(0, r.mallory().get(Method.AUTOVCS), 1e-9, "code Java sinh tự động nằm trong target/");
    }

    @Test
    void movingAPackageIsNotNewWork() throws Exception {
        Run r = run(3);
        assertEquals(1, r.malloryCommits());
        assertTrue(r.mallory().get(Method.TOTAL) < 5, "di chuyển không phải viết mới: " + r.mallory().get(Method.TOTAL));
    }

    @Test
    void renamesOneCommitPerClass() throws Exception {
        Run r = run(4);
        assertEquals(2, r.malloryCommits(), "chỉ Order và OrderService được class khác dùng tới");
    }

    @Test
    void fiftyTinyCommits() throws Exception {
        Run r = run(5);
        assertEquals(50, r.malloryCommits());
        assertTrue(r.mallory().get(Method.COMMITS) > 90);
        assertEquals(0, r.mallory().get(Method.TOTAL), 1e-9);
    }

    @Test
    void revertedWorkCountsForNothing() throws Exception {
        Run r = run(6);
        assertEquals(2, r.malloryCommits());
        assertTrue(r.mallory().get(Method.LINES) > 40);
        assertTrue(r.mallory().get(Method.AUTOVCS) > 40, "AutoVCS đếm cả lúc thêm lẫn lúc xóa");
        assertEquals(0, r.mallory().get(Method.TOTAL), 1e-9);
    }
}
