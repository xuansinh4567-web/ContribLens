package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.git.GitBlame;
import com.contriblens.core.identity.Aliases;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Một nhóm ba người trong một repo:
 * An viết logic và test thật; Bình dùng các chiêu làm phồng số liệu; Chi lo tài liệu.
 * Cách đếm thông thường xếp Bình đầu, ContribLens phải xếp An đầu và gắn cờ Bình.
 */
class EndToEndTest {

    static final String SERVICE = "src/main/java/shop/PriceService.java";
    static final String SERVICE_TEST = "src/test/java/shop/PriceServiceTest.java";

    static final String SERVICE_V1 = """
            package shop;

            public class PriceService {
                public int discount(int price, int percent) {
                    if (percent < 0 || percent > 100) {
                        throw new IllegalArgumentException("percent");
                    }
                    return price - price * percent / 100;
                }

                public int total(int[] prices) {
                    int sum = 0;
                    for (int p : prices) {
                        if (p < 0) {
                            throw new IllegalArgumentException("price");
                        }
                        sum += p;
                    }
                    return sum;
                }
            }
            """;

    @TempDir
    Path dir;

    @Test
    void contribLensSeesThroughInflation() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            // An: logic và test có assert, dùng hai email khác nhau.
            t.write(SERVICE, SERVICE_V1).commit("Nguyễn Văn An", "an@fpt.edu.vn", "feat: price service");
            t.write(SERVICE_TEST, """
                    package shop;

                    import org.junit.jupiter.api.Test;
                    import static org.junit.jupiter.api.Assertions.assertEquals;

                    class PriceServiceTest {
                        @Test
                        void discounts() {
                            assertEquals(90, new PriceService().discount(100, 10));
                        }

                        @Test
                        void totals() {
                            assertEquals(6, new PriceService().total(new int[]{1, 2, 3}));
                        }
                    }
                    """).commit("An Nguyen", "an.nguyen@gmail.com", "test: price service");

            // Bình: định dạng lại code của An, thêm file lock, getter/setter, chép method, test không assert.
            t.write(SERVICE, SERVICE_V1.replace("    ", "\t").replace(") {", ")\n{"))
                    .commit("Binh", "binh@fpt.edu.vn", "style: format");
            t.write("web/package-lock.json", "{\n  \"x\": 1\n}\n".repeat(400))
                    .write("web/vendor/jquery.js", "function $(){ return 1; }\n".repeat(300))
                    .commit("Binh", "binh@fpt.edu.vn", "chore: deps");
            t.write("src/main/java/shop/Product.java", """
                    package shop;

                    public class Product {
                        private String name;
                        private int price;

                        public String getName() {
                            return name;
                        }

                        public void setName(String name) {
                            this.name = name;
                        }

                        public int getPrice() {
                            return price;
                        }

                        public void setPrice(int price) {
                            this.price = price;
                        }

                        public int sumPrices(int[] values) {
                            int s = 0;
                            for (int v : values) {
                                if (v < 0) {
                                    throw new IllegalArgumentException("price");
                                }
                                s += v;
                            }
                            return s;
                        }
                    }
                    """).commit("Binh", "binh@fpt.edu.vn", "feat: product");
            t.write("src/test/java/shop/ProductTest.java", """
                    package shop;

                    import org.junit.jupiter.api.Test;

                    class ProductTest {
                        @Test
                        void works() {
                            Product p = new Product();
                            p.setName("a");
                            p.setPrice(1);
                            p.getName();
                        }
                    }
                    """).commit("Binh", "binh@fpt.edu.vn", "test: product");

            // Chi: tài liệu, và làm cặp với An một tính năng.
            t.write("README.md", "# Shop\n\nỨng dụng bán hàng.\n\n## Chạy\n\nmvn spring-boot:run\n\n## Kiến trúc\n\nService tính giá.\n")
                    .commit("Chi", "chi@fpt.edu.vn", "docs: readme");
            t.write(SERVICE, t.read(SERVICE).replace("public int discount", "/** Giá sau khi giảm {@code percent} phần trăm. */\n\tpublic int discount"))
                    .commit("Chi", "chi@fpt.edu.vn", "docs: javadoc");
            t.write(SERVICE, t.read(SERVICE).replace("\treturn sum;", "\tif (sum > 1000)\n\t{\n\t\tsum = sum * 95 / 100;\n\t}\n\t\treturn sum;"))
                    .commit("Nguyễn Văn An", "an@fpt.edu.vn", "feat: bulk discount\n\nCo-authored-by: Chi <chi@fpt.edu.vn>");
        }

        AnalysisOptions options = AnalysisOptions.defaults()
                .withAliases(Aliases.parse("Nguyễn Văn An = an@fpt.edu.vn, an.nguyen@gmail.com"))
                .withBlame(GitBlame.available());
        AnalysisReport report = new Analyzer(options).analyze(dir);
        Map<String, MemberSummary> s = MemberSummary.of(report).stream()
                .collect(Collectors.toMap(MemberSummary::name, Function.identity()));

        assertEquals(3, s.size(), s.keySet().toString());
        MemberSummary an = s.get("Nguyễn Văn An");
        MemberSummary binh = s.get("Binh");
        MemberSummary chi = s.get("Chi");

        // Cách đếm thông thường: Bình nhiều commit và nhiều dòng nhất.
        assertTrue(binh.commitsPct() > an.commitsPct());
        assertTrue(binh.linesPct() > 80, "Bình: " + binh.linesPct());

        // ContribLens: An đóng góp chính, Bình bị gắn cờ.
        assertTrue(an.volumePct() > 70, "An: " + an.volumePct());
        assertTrue(binh.volumePct() < 25, "Bình: " + binh.volumePct());
        assertTrue(an.testsPct() > 70, "test của Bình không có assert: " + an.testsPct());
        assertTrue(binh.testsPct() < 25, "Bình: " + binh.testsPct());
        assertTrue(binh.flags().stream().anyMatch(f -> f.startsWith(MemberSummary.FLAG_INFLATED)), binh.flags().toString());
        assertTrue(an.flags().isEmpty());
        assertTrue(chi.docsPct() > 90, "Chi: " + chi.docsPct());
        assertTrue(chi.volumePct() > 0, "Chi được chia điểm commit làm cặp");

        // Code còn sống: định dạng lại không cướp được dòng của An.
        if (report.blameAvailable()) {
            // Blame thường gán cho Bình cả file lock, thư viện và mọi dòng bị định dạng lại.
            assertTrue(binh.blamePct() > an.blamePct(), binh.blamePct() + " vs " + an.blamePct());
            // Sống sót chỉ tính code đã lọc và bỏ qua khoảng trắng: phần của An tăng, của Bình giảm.
            // (Dòng mà Bình chuyển dấu { xuống dòng vẫn thuộc về Bình: giới hạn của blame theo dòng.)
            assertTrue(an.survivalPct() > an.blamePct(), an.survivalPct() + " vs " + an.blamePct());
            assertTrue(binh.survivalPct() < binh.blamePct(), binh.survivalPct() + " vs " + binh.blamePct());
        }

        // Lý do được ghi lại để giảng viên kiểm tra.
        List<String> reasons = report.commits().stream().flatMap(c -> c.reasons().stream()).toList();
        assertTrue(reasons.stream().anyMatch(r -> r.contains("Product.sumPrices")), reasons.toString());
    }
}
