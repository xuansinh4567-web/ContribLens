package com.contriblens.bench;

import com.contriblens.core.analysis.Weights;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensitivityTest {

    @TempDir
    Path tmp;

    @Test
    void scalesOneWeightOnly() {
        Weights w = Sensitivity.scale(Weights.defaults(), "structure", 1.5);
        assertEquals(0.75, w.structure(), 1e-12);
        assertEquals(Weights.defaults().logic(), w.logic(), 1e-12);
        assertThrows(IllegalArgumentException.class, () -> Sensitivity.scale(Weights.defaults(), "nope", 2));
    }

    @Test
    void skipsZeroWeightsAndReportsMedian() throws Exception {
        Benchmark b = new Benchmark(Fixture.create(tmp.resolve("repo")), null, tmp.resolve("work"), BenchmarkTest.FAST);
        List<Sensitivity.Variant> seen = new ArrayList<>();
        Sensitivity.Result r = b.sensitivity(seen::add);
        assertEquals(2, r.members());
        assertEquals(30, r.variants().size(), "15 trọng số khác 0, mỗi trọng số hai hệ số");
        assertEquals(seen, r.variants());
        assertTrue(r.variants().stream().noneMatch(v -> v.weight().equals("deletion")));
        assertTrue(r.min() <= r.median());
        String md = Sensitivity.markdown(r);
        assertTrue(md.contains("| logic | "), md);
        assertTrue(md.contains("Giả thuyết H3"), md);
    }
}
