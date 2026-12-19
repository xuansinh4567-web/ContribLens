package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoringTest {

    static final String SERVICE = """
            package shop;

            public class PriceService {
                public int discount(int price, int percent) {
                    if (percent < 0 || percent > 100) {
                        throw new IllegalArgumentException("percent");
                    }
                    return price - price * percent / 100;
                }
            }
            """;

    @TempDir
    Path dir;

    private final AnalysisOptions options = AnalysisOptions.defaults().withBlame(false);

    @Test
    void javaIsScoredByWeightedUnits() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", SERVICE).commit("An", "an@x.vn", "add service");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            FileReport f = r.commits().get(0).files().get(0);
            assertEquals(FileKind.JAVA, f.kind());
            assertEquals(3, f.units().get(UnitKind.LOGIC));     // if, throw, return
            assertEquals(2, f.units().get(UnitKind.STRUCTURE)); // class, method
            assertEquals(3 * 1.0 + 2 * 0.5, f.contribution().volume(), 1e-9);
            assertEquals(4.0, r.member("an@x.vn").orElseThrow().contribution().volume(), 1e-9);
        }
    }

    @Test
    void reformattingAJavaFileScoresNothingWhileLinesExplode() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", SERVICE).commit("An", "an@x.vn", "add");
            t.write("src/main/java/shop/PriceService.java", SERVICE.replace("    ", "\t").replace(") {", ")\n{"))
                    .commit("Binh", "binh@x.vn", "format");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            MemberReport binh = r.member("binh@x.vn").orElseThrow();
            assertTrue(binh.baselines().linesChanged() > 10);
            assertEquals(0, binh.contribution().total(), 1e-9);
        }
    }

    @Test
    void otherFilesAreScoredByNormalizedLines() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("web/Cart.jsx", "export function Cart() {\n\n  return <div>cart</div>;\n}\n")
                    .write("web/Cart.test.jsx", "test('cart', () => {\n  expect(1).toBe(1);\n});\n")
                    .write("README.md", "# Shop\n\nRun it.\n")
                    .write("pom.xml", "<project>\n</project>\n")
                    .write("web/package-lock.json", "{\n}\n".repeat(30))
                    .commit("An", "an@x.vn", "web");
            t.write("web/Cart.jsx", "export function Cart() {\n\n    return <div>cart</div>;\n}\n")
                    .commit("Binh", "binh@x.vn", "indent");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            Contribution an = r.member("an@x.vn").orElseThrow().contribution();
            assertEquals(3 * 0.5 + 2 * 0.2, an.volume(), 1e-9, "3 dòng JSX không trống + 2 dòng pom");
            assertEquals(3 * 0.5, an.tests(), 1e-9);
            assertEquals(2 * 0.2, an.docs(), 1e-9);
            FileReport jsx = r.commits().get(0).files().stream().filter(f -> f.path().equals("web/Cart.jsx")).findFirst().orElseThrow();
            assertTrue(jsx.rough());
            assertEquals(0, r.member("binh@x.vn").orElseThrow().contribution().total(), 1e-9, "chỉ đổi thụt lề");
        }
    }

    @Test
    void javadocGoesToDocsAndTestsToTests() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", SERVICE).commit("An", "an@x.vn", "add");
            t.write("src/main/java/shop/PriceService.java", SERVICE.replace("    public int discount",
                    "    /** Giá sau giảm. */\n    public int discount"))
                    .write("src/test/java/shop/PriceServiceTest.java", """
                            package shop;
                            import org.junit.jupiter.api.Test;
                            import static org.junit.jupiter.api.Assertions.assertEquals;
                            class PriceServiceTest {
                                @Test
                                void discounts() {
                                    assertEquals(90, new PriceService().discount(100, 10));
                                }
                            }
                            """)
                    .commit("Binh", "binh@x.vn", "doc and test");
            Contribution binh = new Analyzer(options).analyze(dir).member("binh@x.vn").orElseThrow().contribution();
            assertEquals(0, binh.volume(), 1e-9);
            assertEquals(1.0, binh.docs(), 1e-9);
            assertEquals(1.0 + 0.5 + 0.5, binh.tests(), 1e-9, "1 câu lệnh + class + method");
        }
    }

    @Test
    void pairCommitsAreSplitEvenly() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", SERVICE)
                    .commit("An", "an@x.vn", "add\n\nCo-authored-by: Binh <binh@x.vn>");
            AnalysisReport r = new Analyzer(options).analyze(dir);
            assertEquals(2.0, r.member("an@x.vn").orElseThrow().contribution().volume(), 1e-9);
            assertEquals(2.0, r.member("binh@x.vn").orElseThrow().contribution().volume(), 1e-9);
            assertEquals(0, r.member("binh@x.vn").orElseThrow().baselines().commits());
        }
    }
}
