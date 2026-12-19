package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemberSummaryTest {

    @TempDir
    Path dir;

    @Test
    void flagsMembersWhoseLinesFarExceedTheirCode() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", ScoringTest.SERVICE).commit("An", "an@x.vn", "logic");
            t.write("src/main/java/shop/PriceService.java", ScoringTest.SERVICE.replace("    ", "\t").replace(") {", ")\n{"))
                    .write("web/package-lock.json", "{\n}\n".repeat(200))
                    .commit("Binh", "binh@x.vn", "format and deps");
            t.write("x.txt", "x\n").commit("dependabot[bot]", "49699333+dependabot[bot]@users.noreply.github.com", "bump");

            List<MemberSummary> s = MemberSummary.of(new Analyzer(AnalysisOptions.defaults().withBlame(false)).analyze(dir));
            assertEquals(3, s.size());
            MemberSummary an = s.get(0);
            MemberSummary binh = s.get(1);
            assertEquals("An", an.name());
            assertEquals(100.0, an.volumePct(), 1e-9);
            assertEquals(0.0, binh.volumePct(), 1e-9);
            assertTrue(binh.linesPct() > 90);
            assertTrue(binh.flags().get(0).startsWith(MemberSummary.FLAG_INFLATED), binh.flags().toString());
            assertTrue(an.flags().isEmpty());
            assertTrue(s.get(2).bot());
            assertEquals(50.0, an.commitsPct(), 1e-9, "bot không tính vào phần trăm");
        }
    }
}
