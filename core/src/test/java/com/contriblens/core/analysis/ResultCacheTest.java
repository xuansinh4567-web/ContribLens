package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResultCacheTest {

    @TempDir
    Path dir;

    @TempDir
    Path cacheDir;

    private void history(TestRepo t) {
        t.at("2026-09-01T08:00:00Z").write("src/main/java/shop/Cart.java", """
                        package shop;

                        public class Cart {
                            public int total(int[] prices) {
                                int sum = 0;
                                for (int p : prices) {
                                    sum += p;
                                }
                                return sum;
                            }
                        }
                        """)
                .write("web/src/Cart.jsx", "export function Cart({ items }) {\n  return <ul>{items.map(i => <li>{i}</li>)}</ul>;\n}\n")
                .commit("An", "an@x.vn", "cart");
        t.at("2026-09-03T08:00:00Z").write("src/main/java/shop/Cart.java", t.read("src/main/java/shop/Cart.java")
                        .replace("total(", "sum(").replace("int sum = 0;", "int sum = 0;\n        if (prices == null) {\n            return 0;\n        }"))
                .write("web/src/Cart.jsx", "export function Cart({ items }) {\n  if (!items.length) return <p>Trống</p>;\n"
                        + "  return <ul className=\"cart\">{items.map(i => <li key={i}>{i}</li>)}</ul>;\n}\n")
                .commit("Binh", "binh@x.vn", "empty cart");
    }

    @Test
    void secondRunReusesSavedResultsAndGivesTheSameReport() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            history(t);
            AnalysisOptions options = AnalysisOptions.defaults().withCacheDir(cacheDir);
            AnalysisReport plain = new Analyzer(AnalysisOptions.defaults()).analyze(dir);
            AnalysisReport first = new Analyzer(options).analyze(dir);
            AnalysisReport second = new Analyzer(options).analyze(dir);

            try (var files = Files.list(cacheDir)) {
                assertEquals(1, files.filter(f -> f.toString().endsWith(".bin")).count(), "một file cache cho repo");
            }
            assertFalse(first.notes().stream().anyMatch(n -> n.startsWith("Dùng lại")), first.notes().toString());
            assertTrue(second.notes().stream().anyMatch(n -> n.startsWith("Dùng lại")), second.notes().toString());
            assertEquals(plain.commits(), first.commits());
            assertEquals(first.commits(), second.commits());
            assertEquals(plain.members(), second.members(), "kể cả blame và dòng còn sống");
        }
    }

    @Test
    void aBrokenCacheFileIsIgnored() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            history(t);
            AnalysisOptions options = AnalysisOptions.defaults().withCacheDir(cacheDir).withBlame(false);
            new Analyzer(options).analyze(dir);
            try (var files = Files.list(cacheDir)) {
                Path file = files.filter(f -> f.toString().endsWith(".bin")).findFirst().orElseThrow();
                byte[] bytes = Files.readAllBytes(file);
                Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length / 2));
            }
            AnalysisReport again = new Analyzer(options).analyze(dir);
            AnalysisReport plain = new Analyzer(AnalysisOptions.defaults().withBlame(false)).analyze(dir);
            assertEquals(plain.commits(), again.commits());
            assertTrue(again.notes().stream().anyMatch(n -> n.startsWith("Không đọc được bộ nhớ đệm")), again.notes().toString());
        }
    }
}
