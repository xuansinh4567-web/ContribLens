package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.git.GitBlame;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurvivalTest {

    @TempDir
    Path dir;

    @Test
    void trivialLinesDoNotCount() {
        assertFalse(Survival.counts(""));
        assertFalse(Survival.counts("    }"));
        assertFalse(Survival.counts("  });"));
        assertFalse(Survival.counts("// ghi chú"));
        assertFalse(Survival.counts("     * Javadoc"));
        assertTrue(Survival.counts("    return sum;"));
        assertTrue(Survival.counts("} else {"));
    }

    @Test
    void reformattingAndMovingDoNotStealAuthorship() throws Exception {
        Assumptions.assumeTrue(GitBlame.available(), "cần git dòng lệnh");
        String code = """
                package shop;

                public class Tax {
                    public int of(int price) {
                        int rate = 10;
                        int tax = price * rate / 100;
                        return tax;
                    }
                }
                """;
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/Tax.java", code).commit("An", "an@x.vn", "tax");
            // Bình chỉ thụt lề lại bằng tab và chuyển file sang package khác.
            t.delete("src/main/java/shop/Tax.java")
                    .write("src/main/java/shop/money/Tax.java", code.replace("    ", "\t"))
                    .commit("Binh", "binh@x.vn", "move and reformat");
            t.write("README.md", "# Shop\n").commit("Binh", "binh@x.vn", "docs");

            AnalysisReport r = new Analyzer(AnalysisOptions.defaults()).analyze(dir);
            MemberReport an = r.member("an@x.vn").orElseThrow();
            MemberReport binh = r.member("binh@x.vn").orElseThrow();

            assertEquals(6, an.survivingLines(), "package, class, method và 3 câu lệnh");
            assertEquals(0, binh.survivingLines());
            assertTrue(binh.baselines().blameLines() > an.baselines().blameLines(), "blame thường gán cả file cho Bình");
        }
    }
}
