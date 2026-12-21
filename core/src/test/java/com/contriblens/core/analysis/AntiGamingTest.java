package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.ast.UnitKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Các chiêu làm phồng số liệu mà ContribLens phải không tính, hoặc tính rất ít. */
class AntiGamingTest {

    static final String ORDER = """
            package shop;

            public class OrderService {
                public int total(int[] prices) {
                    int sum = 0;
                    for (int p : prices) {
                        sum += p;
                    }
                    return sum;
                }

                public int totalWithTax(int[] prices) {
                    int base = total(prices);
                    int tax = base / 10;
                    return base + tax;
                }

                public String label(int[] prices) {
                    return "Tổng: " + total(prices);
                }
            }
            """;

    static final String REPORT = """
            package shop;

            public class ReportService {
                public String header() {
                    return "Báo cáo";
                }
            }
            """;

    static final String ORDER_PATH = "src/main/java/shop/OrderService.java";
    static final String REPORT_PATH = "src/main/java/shop/ReportService.java";

    @TempDir
    Path dir;

    private final AnalysisOptions options = AnalysisOptions.defaults().withBlame(false);

    private AnalysisReport twoCommits(String orderAfter, String reportAfter) throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write(ORDER_PATH, ORDER).write(REPORT_PATH, REPORT).commit("An", "an@x.vn", "base");
            t.write(ORDER_PATH, orderAfter).write(REPORT_PATH, reportAfter).commit("Binh", "binh@x.vn", "change");
        }
        return new Analyzer(options).analyze(dir);
    }

    @Test
    void renamingAMethodEverywhereEarnsOnlyTheRefactoringCredit() throws Exception {
        AnalysisReport r = twoCommits(ORDER.replace("total(", "sumOf("), REPORT);
        CommitReport c = r.commits().get(1);

        assertTrue(c.refactorings().stream().anyMatch(s -> s.startsWith("Rename Method")), c.refactorings().toString());
        FileReport f = c.files().get(0);
        assertEquals(0, f.units().getOrDefault(UnitKind.LOGIC, 0), f.units().toString());
        assertTrue(f.units().getOrDefault(UnitKind.REFACTORING, 0) >= 3, f.units().toString());
        assertEquals(1.0, c.contribution().volume(), 1e-9, "1 refactoring = 1 điểm");
        assertTrue(c.linesChanged() >= 6, "đếm dòng thì thấy nhiều dòng bị sửa");
    }

    @Test
    void renameCreditIsCapped() throws Exception {
        StringBuilder before = new StringBuilder("package shop;\n\npublic class Many {\n");
        for (int i = 0; i < 15; i++) {
            before.append("    public int value").append(i).append("(int x) {\n        int y = x * ").append(i + 2)
                    .append(";\n        return y + ").append(i).append(";\n    }\n\n");
        }
        before.append("}\n");
        String after = before.toString().replaceAll("value(\\d+)\\(", "compute$1(");
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/Many.java", before.toString()).commit("An", "an@x.vn", "base");
            t.write("src/main/java/shop/Many.java", after).commit("Binh", "binh@x.vn", "rename all");
        }
        CommitReport c = new Analyzer(options).analyze(dir).commits().get(1);
        assertEquals(10.0, c.contribution().volume(), 1e-9);
    }

    @Test
    void movingAMethodToAnotherClassEarnsOnlyTheRefactoringCredit() throws Exception {
        String label = """

                    public String label(int[] prices) {
                        return "Tổng: " + total(prices);
                    }
                """;
        String orderAfter = ORDER.replace(label, "\n");
        String reportAfter = REPORT.replace("    }\n}\n", "    }\n" + label + "}\n");
        CommitReport c = twoCommits(orderAfter, reportAfter).commits().get(1);

        assertEquals(0, c.files().stream().mapToDouble(x -> x.contribution().total()).sum(), 1e-9, c.files().toString());
        assertEquals(1.0, c.contribution().total(), 1e-9, "Move Method = 1 điểm");
        assertTrue(c.reasons().stream().anyMatch(s -> s.contains("Chỉ di chuyển")), c.reasons().toString());
    }

    @Test
    void copyingAnExistingMethodBodyIsAlmostWorthless() throws Exception {
        String copy = """
                    public int sumAll(int[] values) {
                        int sum = 0;
                        for (int p : values) {
                            sum += p;
                        }
                        return sum;
                    }
                }
                """;
        String reportAfter = REPORT.replace("    }\n}\n", "    }\n\n" + copy);
        CommitReport c = twoCommits(ORDER, reportAfter).commits().get(1);

        FileReport f = c.files().stream().filter(x -> x.path().equals(REPORT_PATH)).findFirst().orElseThrow();
        assertEquals(5, f.units().get(UnitKind.DUPLICATE), f.units().toString()); // method + 4 câu lệnh
        assertEquals(5 * 0.1, c.contribution().volume(), 1e-9);
        assertTrue(c.reasons().stream().anyMatch(s -> s.contains("ReportService.sumAll")), c.reasons().toString());
    }

    @Test
    void copyingAWholeClassUnderANewNameIsAlmostWorthless() throws Exception {
        String bigger = ORDER.replace("    public String label(int[] prices) {", """
                    private final java.util.List<String> history = new java.util.ArrayList<>();

                    public void remember(String entry) {
                        history.add(entry);
                    }

                    public String label(int[] prices) {""");
        try (TestRepo t = TestRepo.init(dir)) {
            t.write(ORDER_PATH, bigger).commit("An", "an@x.vn", "base");
            t.write("src/main/java/shop/OrderServiceV2.java", bigger.replace("OrderService", "OrderServiceV2"))
                    .commit("Binh", "binh@x.vn", "feat: v2");
            t.write("src/main/java/shop/InvoiceService.java", bigger.replace("OrderService", "InvoiceService")
                            .replace("sum += p;", "sum += p * 2;").replace("base / 10", "base / 8")
                            .replace("history.add(entry);", "history.add(entry.trim());")
                            .replace("\"Tổng: \"", "\"Hóa đơn: \""))
                    .commit("Binh", "binh@x.vn", "feat: invoice");
        }
        AnalysisReport r = new Analyzer(options).analyze(dir);
        CommitReport copy = r.commits().get(1);
        FileReport f = copy.files().get(0);
        assertEquals(0, f.units().getOrDefault(UnitKind.LOGIC, 0) + f.units().getOrDefault(UnitKind.STRUCTURE, 0),
                f.units().toString());
        assertTrue(copy.reasons().stream().anyMatch(s -> s.startsWith("File chép gần nguyên từ " + ORDER_PATH)),
                copy.reasons().toString());
        assertTrue(r.commits().get(2).reasons().stream().noneMatch(s -> s.startsWith("File chép")),
                "sửa nhiều dòng sau khi chép thì không còn là chép nguyên: " + r.commits().get(2).reasons());
        assertTrue(copy.contribution().total() < 0.25 * r.commits().get(0).contribution().total());
    }

    @Test
    void generatedSampleDataIsCappedPerCommit() throws Exception {
        StringBuilder seed = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            seed.append("INSERT INTO booking (id, note) VALUES (").append(i).append(", 'row ").append(i).append("');\n");
        }
        try (TestRepo t = TestRepo.init(dir)) {
            t.write(ORDER_PATH, ORDER).commit("An", "an@x.vn", "base");
            t.write("src/main/resources/db/seed-demo.sql", seed.toString()).commit("Binh", "binh@x.vn", "chore: demo data");
        }
        CommitReport c = new Analyzer(options).analyze(dir).commits().get(1);
        assertEquals(Weights.defaults().dataCapPerCommit(), c.contribution().data(), 1e-9, c.reasons().toString());
        assertTrue(c.reasons().stream().anyMatch(s -> s.startsWith("Dữ liệu mẫu được 100 điểm")), c.reasons().toString());
    }

    @Test
    void shortMethodsAreNotFlaggedAsDuplicates() throws Exception {
        String reportAfter = REPORT.replace("    }\n}\n", "    }\n\n    public String footer() {\n        return \"Báo cáo\";\n    }\n}\n");
        CommitReport c = twoCommits(ORDER, reportAfter).commits().get(1);
        assertEquals(0.5 + 1.0, c.contribution().volume(), 1e-9);
    }

    @Test
    void revertAndRevertedCommitCancelOut() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write(ORDER_PATH, ORDER).commit("An", "an@x.vn", "base");
            String bad = t.write(ORDER_PATH, ORDER.replace("int tax = base / 10;", "int tax = base / 5;"))
                    .commit("Binh", "binh@x.vn", "change tax");
            t.write(ORDER_PATH, ORDER).commit("An", "an@x.vn", "Revert \"change tax\"\n\nThis reverts commit " + bad + ".\n");
        }
        AnalysisReport r = new Analyzer(options).analyze(dir);
        assertEquals(0, r.commits().get(1).contribution().total(), 1e-9);
        assertEquals(0, r.commits().get(2).contribution().total(), 1e-9);
        assertTrue(r.commits().get(1).reasons().get(0).contains("revert"));
        assertEquals(0, r.member("binh@x.vn").orElseThrow().contribution().total(), 1e-9);
        assertEquals(1, r.member("binh@x.vn").orElseThrow().baselines().commits(), "đếm commit thì vẫn thấy");
    }

    @Test
    void refactoringDetectionCanBeTurnedOff() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write(ORDER_PATH, ORDER).commit("An", "an@x.vn", "base");
            t.write(ORDER_PATH, ORDER.replace("total(", "sumOf(")).commit("Binh", "binh@x.vn", "rename");
        }
        CommitReport c = new Analyzer(options.withRefactorings(false)).analyze(dir).commits().get(1);
        assertTrue(c.refactorings().isEmpty());
        assertTrue(c.contribution().volume() > 1.0);
    }

    static final String LOGIN = """
            import { useState } from 'react';

            export function Login({ onSubmit }) {
              const [email, setEmail] = useState('');
              const [password, setPassword] = useState('');
              function submit(e) {
                e.preventDefault();
                onSubmit(email, password);
              }
              return (
                <form onSubmit={submit}>
                  <input value={email} onChange={e => setEmail(e.target.value)} />
                  <input value={password} onChange={e => setPassword(e.target.value)} />
                  <button>Đăng nhập</button>
                </form>
              );
            }
            """;

    @Test
    void fileMovedAcrossTwoCommitsIsCreditedOnlyForItsChanges() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T03:00:00Z").write("web/src/pages/Login.jsx", LOGIN).commit("An", "an@x.vn", "login");
            t.at("2026-09-03T03:00:00Z")
                    .write("web/src/features/auth/Login.jsx", LOGIN.replace("useState('');\n  const [password",
                            "useState('demo@x.vn');\n  const [password"))
                    .commit("Binh", "binh@x.vn", "move login to features");
            t.delete("web/src/pages/Login.jsx").commit("Binh", "binh@x.vn", "remove old pages");
            AnalysisReport r = new Analyzer(options.withRefactorings(false)).analyze(dir);

            CommitReport copy = r.commits().get(1);
            CommitReport remove = r.commits().get(2);
            assertEquals(1.0, copy.contribution().total(), 1e-9, "chỉ một câu lệnh khác bản cũ");
            assertEquals("web/src/pages/Login.jsx", copy.files().get(0).oldPath());
            assertEquals(0, remove.contribution().total(), 1e-9);
            assertTrue(remove.reasons().stream().anyMatch(x -> x.startsWith("Xóa file đã chuyển")), remove.reasons().toString());
        }
    }

    @Test
    void similarityIgnoresWhitespaceAndCountsRepeatedLines() {
        var a = FileMoves.normalizedLines("a = 1;\n\n  b = 2;\nb = 2;\nc();\nd();\n");
        var b = FileMoves.normalizedLines("a=1;\nb = 2;\nc();\nd();\ne();\n");
        assertEquals(4.0 / 5, FileMoves.similarity(a, b), 1e-9);
        assertEquals(0, FileMoves.similarity(FileMoves.normalizedLines("x;\n"), FileMoves.normalizedLines("x;\n")), 1e-9,
                "file quá ngắn");

        String user = """
                package shop.dto;

                import lombok.AllArgsConstructor;
                import lombok.Builder;
                import lombok.Data;
                import lombok.NoArgsConstructor;

                @Data
                @Builder
                @NoArgsConstructor
                @AllArgsConstructor
                public class UserResponse {
                    private Long id;
                    private String username;
                    private String role;
                }
                """;
        String register = user.replace("UserResponse", "RegisterResponse")
                .replace("    private Long id;\n    private String username;\n    private String role;\n",
                        "    private String message;\n    private String email;\n");
        assertTrue(FileMoves.similarity(FileMoves.normalizedLines(user), FileMoves.normalizedLines(register))
                < FileMoves.MIN_SIMILARITY, "hai DTO khác nhau chỉ giống ở import, annotation, dấu ngoặc");
    }

    @Test
    void rewritingTheSameFileOverAndOverIsCappedAtItsSize() throws Exception {
        String calc = """
                package x;

                class Calc {
                    int f(int a) {
                        int b = a + 1;
                        int c = b * 2;
                        return c - 3;
                    }
                }
                """;
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T03:00:00Z").write("src/main/java/x/Calc.java", calc).commit("An", "an@x.vn", "v1");
            for (int i = 2; i <= 4; i++) {
                t.write("src/main/java/x/Calc.java", calc.replace("+ 1", "+ " + i).replace("* 2", "* " + (i + 1))
                        .replace("- 3", "- " + (i + 2))).commit("An", "an@x.vn", "v" + i);
            }
            t.at("2026-09-20T03:00:00Z").write("src/main/java/x/Calc.java",
                    calc.replace("+ 1", "+ 10").replace("* 2", "* 20").replace("- 3", "- 30")).commit("An", "an@x.vn", "later");
            AnalysisReport r = new Analyzer(options.withRefactorings(false)).analyze(dir);

            double size = r.commits().get(0).contribution().total();
            assertEquals(0.5 + 0.5 + 3, size, 1e-9, "class + method + 3 câu lệnh");
            double window = r.commits().subList(0, 4).stream().mapToDouble(c -> c.contribution().total()).sum();
            assertEquals(size, window, 1e-9, "trong 14 ngày chỉ được tính bằng kích thước file");
            assertTrue(r.commits().get(1).reasons().stream().anyMatch(x -> x.startsWith("Viết đi viết lại")),
                    r.commits().get(1).reasons().toString());
            assertEquals(3.0, r.commits().get(4).contribution().total(), 1e-9, "sau 14 ngày tính lại từ đầu");
        }
    }
}
