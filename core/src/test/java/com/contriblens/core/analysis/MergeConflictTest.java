package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MergeConflictTest {

    @TempDir
    Path dir;

    private final AnalysisOptions options = AnalysisOptions.defaults().withBlame(false);

    /**
     * Chi và Bình sửa cùng một dòng trên hai nhánh; An chuẩn bị merge nhánh feature của Bình vào main. An chưa sửa file
     * này lần nào, để trần viết lại liên tục không ảnh hưởng.
     */
    private void conflict(TestRepo t) {
        t.at("2026-09-01T08:00:00Z").write("app/cart.py", "def total(items):\n    return sum(items)\n")
                .commit("Chi", "chi@x.vn", "cart");
        t.branch("feature").write("app/cart.py", "def total(items):\n    return sum(i.price for i in items)\n")
                .commit("Binh", "binh@x.vn", "price");
        t.checkout("main").write("app/cart.py", "def total(items):\n    return round(sum(items), 2)\n")
                .commit("Chi", "chi@x.vn", "round");
        t.startMerge("feature");
    }

    private static CommitReport merge(AnalysisReport r) {
        return r.commits().stream().filter(CommitReport::merge).findFirst().orElseThrow();
    }

    @Test
    void linesWrittenToResolveAConflictGoToTheMerger() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            conflict(t);
            t.write("app/cart.py", "def total(items):\n    prices = [i.price for i in items]\n"
                    + "    return round(sum(prices), 2)\n").commit("An", "an@x.vn", "Merge branch 'feature'");
            AnalysisReport r = new Analyzer(options).analyze(dir);

            CommitReport m = merge(r);
            assertEquals(2 * 0.5, m.contribution().volume(), 1e-9, "hai dòng không có ở nhánh nào");
            assertTrue(m.reasons().stream().anyMatch(x -> x.startsWith("Giải quyết conflict") && x.contains("app/cart.py (2 dòng)")),
                    m.reasons().toString());
            MemberReport an = r.member("an@x.vn").orElseThrow();
            assertEquals(2 * 0.5, an.contribution().volume(), 1e-9, "điểm của merge commit được cộng cho người merge");
            assertEquals(0, an.baselines().commits(), "số commit vẫn không tính merge");
        }
    }

    @Test
    void linesCopiedFromAnotherFileAreNotOwnWork() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-08-01T08:00:00Z").write("app/helpers.py", "def discount(items):\n    return [i.price * 0.9 for i in items]\n")
                    .commit("Chi", "chi@x.vn", "helpers");
            conflict(t);
            t.write("app/cart.py", "def discount(items):\n    return [i.price * 0.9 for i in items]\n"
                    + "def total(items):\n    prices = [i.price for i in items]\n"
                    + "    return round(sum(prices), 2)\n").commit("An", "an@x.vn", "Merge branch 'feature'");
            CommitReport m = merge(new Analyzer(options).analyze(dir));

            assertEquals(2 * 0.5, m.contribution().volume(), 1e-9, "chỉ hai dòng tự viết");
            assertTrue(m.reasons().stream().anyMatch(x -> x.startsWith("Dòng trong merge chép từ file khác")
                    && x.contains("app/cart.py (2 dòng)")), m.reasons().toString());
        }
    }

    @Test
    void keepingLinesFromBothSidesIsNotNewWork() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            conflict(t);
            t.write("app/cart.py", "def total(items):\n    return sum(i.price for i in items)\n"
                    + "    return round(sum(items), 2)\n").commit("An", "an@x.vn", "Merge branch 'feature'");
            CommitReport m = merge(new Analyzer(options).analyze(dir));

            assertEquals(0, m.contribution().total(), 1e-9);
            assertTrue(m.files().isEmpty(), m.files().toString());
        }
    }

    @Test
    void committedConflictMarkersAreFlaggedAndNotScored() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            conflict(t);
            assertTrue(t.read("app/cart.py").contains("======="), t.read("app/cart.py"));
            t.commit("An", "an@x.vn", "Merge branch 'feature'");
            CommitReport m = merge(new Analyzer(options).analyze(dir));

            assertEquals(0, m.contribution().total(), 1e-9);
            assertTrue(m.reasons().stream().anyMatch(x -> x.startsWith("Merge còn để lại dấu conflict")
                    && x.contains("app/cart.py (3 dòng)")), m.reasons().toString());
        }
    }

    @Test
    void aMergeWithoutConflictScoresNothing() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T08:00:00Z").write("app/cart.py", "def total(items):\n    return sum(items)\n")
                    .commit("An", "an@x.vn", "cart");
            t.branch("feature").write("app/order.py", "def place(cart):\n    return cart\n").commit("Binh", "binh@x.vn", "order");
            t.checkout("main").write("app/cart.py", "def total(items):\n    return round(sum(items), 2)\n")
                    .commit("An", "an@x.vn", "round");
            t.merge("feature", "An", "an@x.vn");
            CommitReport m = merge(new Analyzer(options).analyze(dir));

            assertEquals(0, m.contribution().total(), 1e-9);
            assertTrue(m.files().isEmpty() && m.reasons().isEmpty(), m.files() + " " + m.reasons());
        }
    }
}
