package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
            t.write("web/Cart.vue", "<template>\n\n  <div>cart</div>\n</template>\n")
                    .write("web/Cart.test.vue", "<script>\n  test(1);\n</script>\n")
                    .write("README.md", "# Shop\n\nRun it.\n")
                    .write("pom.xml", "<project>\n</project>\n")
                    .write("web/package-lock.json", "{\n}\n".repeat(30))
                    .commit("An", "an@x.vn", "web");
            t.write("web/Cart.vue", "<template>\n\n    <div>cart</div>\n</template>\n")
                    .commit("Binh", "binh@x.vn", "indent");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            Contribution an = r.member("an@x.vn").orElseThrow().contribution();
            assertEquals(3 * 0.5 + 2 * 0.2, an.volume(), 1e-9, "3 dòng Vue không trống + 2 dòng pom");
            assertEquals(3 * 0.5, an.tests(), 1e-9);
            assertEquals(2 * 0.2, an.docs(), 1e-9);
            FileReport vue = r.commits().get(0).files().stream().filter(f -> f.path().equals("web/Cart.vue")).findFirst().orElseThrow();
            assertTrue(vue.rough());
            assertEquals(0, r.member("binh@x.vn").orElseThrow().contribution().total(), 1e-9, "chỉ đổi thụt lề");
        }
    }

    @Test
    void javaScriptIsScoredBySyntaxAndPrettierIsFree() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("web/src/Cart.jsx", "export function Cart({ items }) {\n  if (!items.length) return null\n"
                    + "  return <div className='cart'>{items.length}</div>\n}\n")
                    .commit("An", "an@x.vn", "cart");
            t.write("web/src/Cart.jsx", "export function Cart({ items }) {\n  if (!items.length) return null;\n"
                    + "  return (\n    <div className=\"cart\">\n      {items.length}\n    </div>\n  );\n}\n")
                    .commit("Binh", "binh@x.vn", "prettier");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            FileReport jsx = r.commits().get(0).files().get(0);
            assertFalse(jsx.rough());
            assertEquals(Map.of(UnitKind.STRUCTURE, 1, UnitKind.LOGIC, 3, UnitKind.MARKUP, 1, UnitKind.STYLE, 1), jsx.units());
            Contribution an = r.member("an@x.vn").orElseThrow().contribution();
            assertEquals(0.5 + 3, an.volume(), 1e-9, "khai báo hàm + 3 câu lệnh");
            assertEquals(0.5 + 0.1, an.ui(), 1e-9, "thẻ div + className");
            assertEquals(0, r.member("binh@x.vn").orElseThrow().contribution().total(), 1e-9, "chỉ chạy Prettier");
        }
    }

    @Test
    void uiWorkIsCountedSeparatelyExceptInTests() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("web/src/theme.scss", "$main: #333;\n.card {\n  color: $main;\n}\n")
                    .write("web/src/theme.css", ".card { color: red; padding: 4px; }\n")
                    .commit("An", "an@x.vn", "theme");
            t.write("web/src/Cart.test.jsx", "it(renders, () => {\n  render(<div className=cart>a</div>);\n"
                    + "  expect(screen.getByText(a)).toBeTruthy();\n});\n")
                    .commit("Binh", "binh@x.vn", "test");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            Contribution an = r.member("an@x.vn").orElseThrow().contribution();
            assertEquals(0, an.volume(), 1e-9);
            assertEquals(4 * 0.1 + 3 * 0.1, an.ui(), 1e-9, "4 dòng SCSS + 1 rule và 2 khai báo CSS");
            Contribution binh = r.member("binh@x.vn").orElseThrow().contribution();
            assertEquals(0, binh.ui(), 1e-9, "thẻ JSX trong test thuộc về kiểm thử");
            assertTrue(binh.tests() > 0.5, String.valueOf(binh.tests()));
        }
    }

    @Test
    void deletingIsNotScoredButShownAsCleanup() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T08:00:00Z").write("src/main/java/shop/PriceService.java", SERVICE)
                    .write("app/util.py", "a = 1\nb = 2\nc = 3\nd = 4\n")
                    .commit("An", "an@x.vn", "add");
            t.at("2026-09-20T08:00:00Z").write("src/main/java/shop/PriceService.java", SERVICE.replace("""
                            if (percent < 0 || percent > 100) {
                                throw new IllegalArgumentException("percent");
                            }
                    """, ""))
                    .write("app/util.py", "a = 1\nb = 20\n")
                    .commit("Binh", "binh@x.vn", "clean up");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            Contribution binh = r.member("binh@x.vn").orElseThrow().contribution();
            assertEquals(0.5, binh.volume(), 1e-9, "chỉ dòng b = 20 là viết mới, xóa không được điểm");
            assertEquals(2 * 1.0 + 2 * 0.5, binh.cleanup(), 1e-9, "câu if và throw; 2 dòng Python bỏ mà không có gì thay");
            assertEquals(0.5, binh.total(), 1e-9, "Dọn dẹp không cộng vào tổng điểm");
        }
    }

    @Test
    void deletingAFileSomeoneElseJustAddedCountsForNothing() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T08:00:00Z").write("app/old.py", "x = 1\ny = 2\n").commit("An", "an@x.vn", "old");
            t.at("2026-09-20T08:00:00Z").write("app/new.py", "z = 1\nw = 2\n").commit("An", "an@x.vn", "new");
            t.at("2026-09-22T08:00:00Z").delete("app/new.py").delete("app/old.py").commit("Binh", "binh@x.vn", "remove");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            assertEquals(2 * 0.5, r.member("binh@x.vn").orElseThrow().contribution().cleanup(), 1e-9,
                    "chỉ file cũ được tính dọn dẹp");
            CommitReport remove = r.commits().stream().filter(c -> c.subject().equals("remove")).findFirst().orElseThrow();
            assertTrue(remove.reasons().stream().anyMatch(x -> x.startsWith("Xóa file người khác vừa thêm")
                    && x.contains("app/new.py") && !x.contains("app/old.py")), remove.reasons().toString());
        }
    }

    @Test
    void sqlInsertsAndTranslationsAreData() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("db/init.sql", "-- bảng người dùng\nCREATE TABLE users (\n  id INT\n);\nINSERT INTO users VALUES\n  (1),\n  (2);\n")
                    .write("web/src/i18n/messages.js", "export const vi = {\n  hello: 'Xin chào',\n  bye: 'Tạm biệt',\n};\n")
                    .commit("An", "an@x.vn", "seed");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            Map<String, FileReport> files = new java.util.HashMap<>();
            r.commits().get(0).files().forEach(f -> files.put(f.path(), f));
            FileReport sql = files.get("db/init.sql");
            assertEquals(3, sql.normalizedLines(), "CREATE TABLE là code, comment không tính");
            assertEquals(Map.of(UnitKind.DATA, 3), sql.units(), "INSERT là dữ liệu");
            FileReport messages = files.get("web/src/i18n/messages.js");
            assertEquals(FileKind.DATA, messages.kind());
            assertEquals(Map.of(UnitKind.DATA, 4), messages.units());
            assertFalse(messages.rough());
            Contribution an = r.member("an@x.vn").orElseThrow().contribution();
            assertEquals(3 * 0.5, an.volume(), 1e-9, "dữ liệu mẫu không làm phình Khối lượng");
            assertEquals((3 + 4) * 0.05, an.data(), 1e-9);
            assertEquals(3 * 0.5 + (3 + 4) * 0.05, an.total(), 1e-9, "dữ liệu mẫu vẫn được tính vào tổng");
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
