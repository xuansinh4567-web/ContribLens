package com.contriblens.bench;

import com.contriblens.bench.Benchmark.Method;
import com.contriblens.core.analysis.AnalysisOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchmarkTest {

    @TempDir
    Path tmp;

    static final AnalysisOptions FAST = AnalysisOptions.defaults().withBlame(false).withRefactorings(false);

    /** Chiêu thử: 20 commit chỉ thêm một dòng comment. */
    static final Tactic COMMENTS = new Tactic() {
        public int id() {
            return 99;
        }

        public String name() {
            return "comment";
        }

        public boolean apply(Workspace w) throws java.io.IOException {
            String file = Fixture.PKG_DIR + "/Order.java";
            for (int i = 0; i < 20; i++) {
                w.write(file, w.read(file) + "// ok " + i + "\n");
                w.commit("chore: " + i);
            }
            return true;
        }
    };

    @Test
    void malloryWorksOnACopyAndTheSourceStaysUntouched() throws Exception {
        Path source = Fixture.create(tmp.resolve("repo"));
        String before = Files.readString(source.resolve(Fixture.PKG_DIR + "/Order.java"));
        Benchmark b = new Benchmark(source, null, tmp.resolve("work"), FAST);

        Benchmark.Shares base = b.baseline();
        assertNull(base.mallory());
        assertEquals(3, base.commits());
        assertEquals(2, base.people().size());

        Benchmark.Run run = b.run(COMMENTS);
        assertTrue(run.applied());
        assertEquals(20, run.malloryCommits());
        assertTrue(run.mallory().get(Method.COMMITS) > 80, "20 trên 23 commit");
        assertEquals(0, run.mallory().get(Method.TOTAL), 1e-9, "comment không có điểm");
        assertEquals(0, run.mallory().get(Method.AUTOVCS), 1e-9, "comment không phải thay đổi trên câu lệnh");
        assertEquals(1.0, run.tau().get(Method.TOTAL), 1e-9);
        assertEquals(before, Files.readString(source.resolve(Fixture.PKG_DIR + "/Order.java")));
    }

    @Test
    void autoVcsCountsEveryJavaChange() throws Exception {
        Benchmark b = new Benchmark(Fixture.create(tmp.resolve("repo")), null, tmp.resolve("work"), FAST);
        Benchmark.Shares base = b.baseline();
        assertTrue(base.of(Method.AUTOVCS, "an@x.vn") > base.of(Method.AUTOVCS, "binh@x.vn"),
                "An viết hai class Java lớn hơn, Bình có JSX không được AutoVCS tính");
        assertEquals(100, base.of(Method.AUTOVCS, "an@x.vn") + base.of(Method.AUTOVCS, "binh@x.vn"), 1e-9);
    }

    @Test
    void kendallTauHandlesTiesAndReversal() {
        assertEquals(1.0, Benchmark.kendallTau(new double[]{1, 2, 3}, new double[]{10, 20, 30}), 1e-12);
        assertEquals(-1.0, Benchmark.kendallTau(new double[]{1, 2, 3}, new double[]{3, 2, 1}), 1e-12);
        assertEquals(1.0, Benchmark.kendallTau(new double[]{0, 0, 5}, new double[]{0, 0, 4}), 1e-12);
        double t = Benchmark.kendallTau(new double[]{1, 2, 3, 4}, new double[]{1, 3, 2, 4});
        assertTrue(t > 0.6 && t < 0.7, "một cặp đảo trong 6 cặp: " + t);
        assertFalse(Double.isNaN(Benchmark.kendallTau(new double[]{1}, new double[]{2})));
    }

    @Test
    void writesShareRankAndAverage() throws Exception {
        Benchmark b = new Benchmark(Fixture.create(tmp.resolve("repo")), null, tmp.resolve("work"), FAST);
        Benchmark.Run r = b.run(COMMENTS);
        Benchmark.Run run = new Benchmark.Run(5, r.name(), true, r.malloryCommits(), r.mallory(), r.rank(), r.tau(), 0);
        String md = Results.markdown(new Results.Document("demo", "Repo thử", b.commit(), 3, 2,
                java.util.List.of(run, new Benchmark.Run(13, "JSX", false, 0, java.util.Map.of(), java.util.Map.of(),
                        java.util.Map.of(), 0)), null));
        assertTrue(md.contains("| 5 | comment | 20 | 87.0% (#1) | 4.3% (#3) | 0.0% |"), md);
        assertTrue(md.contains("| 13 | JSX | không áp dụng |"), md);
        assertTrue(md.contains("**Trung bình chiêu 1–11**"), md);
    }

    @Test
    void parsesTacticLists() {
        assertEquals(java.util.Set.of(1, 2, 5, 6, 7), Main.parseList("1,2,5-7"));
    }
}
