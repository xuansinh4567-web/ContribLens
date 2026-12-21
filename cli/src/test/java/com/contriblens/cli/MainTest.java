package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisReport;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        return Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    private Path repo() throws Exception {
        Path dir = tmp.resolve("repo");
        try (Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()) {
            commit(git, dir, "src/main/java/shop/A.java",
                    "package shop;\nclass A {\n  int twice(int x) {\n    int y = x * 2;\n    return y;\n  }\n}\n",
                    "Tom & \"Jerry\"", "tom@x.vn", "feat: <script>alert(1)</script> A", 0);
            commit(git, dir, "web/package-lock.json", "{\n}\n".repeat(100), "Bình", "binh@x.vn", "chore: deps", 1);
            commit(git, dir, "db/seed.sql", "INSERT INTO a VALUES (1);\nINSERT INTO a VALUES (2);\n",
                    "Tom & \"Jerry\"", "tom@x.vn", "feat: seed", 2);
        }
        return dir;
    }

    private static void commit(Git git, Path dir, String path, String content, String name, String email, String msg, int hour) throws Exception {
        Path f = dir.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content);
        git.add().addFilepattern(".").call();
        PersonIdent who = new PersonIdent(name, email, Instant.parse("2026-10-01T00:00:00Z").plusSeconds(3600L * hour), ZoneOffset.UTC);
        git.commit().setAuthor(who).setCommitter(who).setMessage(msg).setSign(false).call();
    }

    @Test
    void analyzeWritesJsonAndEscapedHtml() throws Exception {
        Path report = tmp.resolve("out");
        int code = run("analyze", repo().toString(), "--out", report.toString(), "--no-refactorings", "--no-cache");
        assertEquals(0, code, err.toString(StandardCharsets.UTF_8));

        String console = out.toString(StandardCharsets.UTF_8);
        assertTrue(console.contains("Nghi thổi phồng"), console);

        String html = Files.readString(report.resolve("report.html"));
        assertFalse(html.contains("<script>alert"), "commit message phải được escape");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(html.contains("Tom &amp; &quot;Jerry&quot;"), "tên tác giả phải được escape");
        assertTrue(html.contains("file lock của trình quản lý thư viện"));
        assertTrue(html.contains("<h2 id=\"ai\">Dấu vết trợ lý AI</h2>") && html.contains("Không commit nào có dấu vết trợ lý AI"));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("* Không commit nào có dấu vết trợ lý AI."));
        assertTrue(html.contains("colspan=\"5\">ContribLens</th><th class=\"group\" colspan=\"3\">Phụ</th>")
                && html.contains("<th class=\"num\">Dữ liệu mẫu</th>"), "cột Dữ liệu mẫu thuộc nhóm Phụ");
        assertTrue(console.contains("Cách đếm thông thường") && console.contains("Dữ liệu"), console);
        assertTrue(html.contains("<h2>Phân tích thô: cách đo từng ngôn ngữ</h2>"));
        assertTrue(html.contains("<tr><td>Java</td><td class=\"small\"><code>.java</code></td><td>cây cú pháp</td>"));
        assertTrue(html.contains("<tr><td>SQL</td><td class=\"small\"><code>.sql</code></td><td>đếm dòng, câu lệnh dữ liệu"));

        JsonNode json = JsonReport.MAPPER.readTree(report.resolve("report.json").toFile());
        assertEquals("contriblens", json.get("tool").asText());
        assertEquals(2, json.get("summary").size());
        JsonNode tom = json.get("summary").get(0);
        assertEquals("tom@x.vn", tom.get("id").asText());
        assertEquals(100.0, tom.get("dataPct").asDouble(), 1e-9, "chỉ Tom có dữ liệu mẫu");
        assertEquals(AnalysisReport.ALGORITHM_VERSION, json.get("report").get("algorithmVersion").asText());
        assertTrue(json.get("report").get("commits").get(0).get("authoredAt").asText().startsWith("2026-10-01T00:00"));
        assertEquals(0.5 + 0.5 + 1 + 1, json.get("report").get("commits").get(0).get("contribution").get("volume").asDouble(), 1e-9);
    }

    @Test
    void usageErrorsExitWithTwo() throws Exception {
        assertEquals(2, run());
        assertEquals(2, run("blame", "."));
        assertEquals(2, run("analyze"));
        assertEquals(2, run("analyze", ".", "--since", "01/10/2026"));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("yyyy-MM-dd"));
        assertEquals(2, run("analyze", ".", "--wat"));
        assertEquals(2, run("analyze", ".", "--branch"));
        assertEquals(0, run("--help"));
        assertEquals(0, run("--version"));
    }

    @Test
    void notARepositoryExitsWithOne() {
        assertEquals(1, run("analyze", tmp.toString(), "--out", tmp.resolve("o").toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("Không tìm thấy repo git"));
    }
}
