package com.contriblens.cli;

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

class ProcessCommandTest {

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        out.reset();
        err.reset();
        return Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    static final String POLICY = """
            policy: {name: nhóm A, version: 1}
            rules:
              - {id: FORMAT, type: commit-message-format, severity: minor}
              - {id: SECRET, type: secret-in-diff, severity: critical}
            """;

    private Path repo() throws Exception {
        Path dir = tmp.resolve("repo");
        try (Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()) {
            git.getRepository().getConfig().setString("remote", "origin", "url", "git@github.com:nhom/do-an.git");
            git.getRepository().getConfig().save();
            commit(git, dir, "README.md", "x\n", "An", "an@x.vn", "chore: init", 0);
            commit(git, dir, ".contriblens.yml", POLICY, "An", "an@x.vn", "chore: add policy", 1);
            commit(git, dir, "src/main/resources/application.properties", "spring.datasource.password=S3cretValue\n",
                    "Binh <b>", "binh@x.vn", "update <config>", 2);
        }
        return dir;
    }

    private static void commit(Git git, Path dir, String path, String content, String name, String email, String msg,
                               int hour) throws Exception {
        Path f = dir.resolve(path);
        Files.createDirectories(f.getParent() == null ? dir : f.getParent());
        Files.writeString(f, content);
        git.add().addFilepattern(".").call();
        PersonIdent who = new PersonIdent(name, email, Instant.parse("2026-10-01T00:00:00Z").plusSeconds(3600L * hour), ZoneOffset.UTC);
        git.commit().setAuthor(who).setCommitter(who).setMessage(msg).setSign(false).call();
    }

    @Test
    void gitHubRulesUseASnapshotAndWriteItNextToTheReport() throws Exception {
        Path policy = tmp.resolve("gh.yml");
        Files.writeString(policy, """
                policy: {name: gh, version: 1}
                rules:
                  - {id: SELF, type: self-merge, severity: major}
                  - {id: DESC, type: pr-description}
                """);
        Path dir = repo();
        String head;
        try (Git git = Git.open(dir.toFile())) {
            head = git.getRepository().resolve("HEAD").getName();
        }
        com.contriblens.forge.ForgeData data = new com.contriblens.forge.ForgeData("nhom/do-an",
                Instant.parse("2026-10-02T00:00:00Z"),
                java.util.List.of(new com.contriblens.forge.ForgeData.PullRequest(7, "Cấu hình", "", "closed", false,
                        "binh-dev", Instant.parse("2026-10-01T01:00:00Z"), Instant.parse("2026-10-01T03:00:00Z"),
                        Instant.parse("2026-10-01T03:00:00Z"), "binh-dev", "feature/config", head, "main", head,
                        java.util.List.of(new com.contriblens.forge.ForgeData.PrCommit(head, "binh-dev", "Binh <b>",
                                "binh@x.vn", Instant.parse("2026-10-01T02:00:00Z"), "update <config>")),
                        java.util.List.of(), java.util.List.of(), java.util.List.of())),
                java.util.List.of(), java.util.Map.of(), java.util.List.of(), java.util.List.of());
        Path snap = tmp.resolve("old-snapshot.json.gz");
        com.contriblens.forge.Snapshot.write(data, snap);

        Path report = tmp.resolve("gh-out");
        assertEquals(0, run("process", dir.toString(), "--policy", policy.toString(), "--github-snapshot", snap.toString(),
                "--out", report.toString(), "--quiet"), err.toString(StandardCharsets.UTF_8));
        String console = out.toString(StandardCharsets.UTF_8);
        assertTrue(console.contains("Dữ liệu GitHub của nhom/do-an lấy lúc 2026-10-02T00:00:00Z: 1 pull request"), console);
        JsonNode json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(report.resolve("process.json").toFile());
        assertEquals(2, json.get("findings").size(), json.toPrettyString());
        assertEquals("binh@x.vn", json.get("findings").get(0).get("memberId").asText());
        assertEquals(data, com.contriblens.forge.Snapshot.read(report.resolve("forge-snapshot.json.gz")));
        String html = Files.readString(report.resolve("process.html"));
        assertTrue(html.contains("https://github.com/nhom/do-an/pull/7") && html.contains("Phối hợp trên GitHub"));
        Path again = tmp.resolve("gh-again");
        assertEquals(0, run("process", dir.toString(), "--policy", policy.toString(), "--github-snapshot",
                report.resolve("forge-snapshot.json.gz").toString(), "--out", again.toString(), "--quiet"));
        assertEquals(Files.readString(report.resolve("process.json")), Files.readString(again.resolve("process.json")),
                "chạy lại bằng bản chụp của báo cáo trước cho kết quả giống hệt");

        assertEquals(0, run("process", dir.toString(), "--policy", policy.toString(), "--out", report.toString(), "--quiet"));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("Cần dữ liệu GitHub (chạy với --github), bỏ qua: SELF, DESC"));
        assertEquals(2, run("process", dir.toString(), "--offline", "--github-snapshot", snap.toString()));
    }

    @Test
    void analyzeSplitsASquashedPullRequestByWhoWroteWhat() throws Exception {
        Path dir = tmp.resolve("squash");
        String cart;
        String tax;
        String squash;
        try (Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()) {
            commit(git, dir, "README.md", "x\n", "An", "an@x.vn", "chore: init", 0);
            git.checkout().setCreateBranch(true).setName("feature/cart").call();
            commit(git, dir, "cart.py", "def a(x):\n    return x + 1\n\ndef b(x):\n    return x * 2\n\ndef c(x):\n    return x - 3\n",
                    "An", "an@x.vn", "feat: cart", 1);
            cart = git.getRepository().resolve("HEAD").getName();
            commit(git, dir, "tax.py", "def t(x):\n    return x / 10\n", "Binh", "binh@x.vn", "feat: tax", 2);
            tax = git.getRepository().resolve("HEAD").getName();
            git.checkout().setName("main").call();
            git.merge().include(git.getRepository().resolve("feature/cart")).setSquash(true).call();
            commit(git, dir, "empty.txt", "", "An", "an@x.vn", "feat: cart and tax (#3)", 3);
            squash = git.getRepository().resolve("HEAD").getName();
        }
        Instant t = Instant.parse("2026-10-01T03:00:00Z");
        com.contriblens.forge.ForgeData data = new com.contriblens.forge.ForgeData("nhom/do-an", t,
                java.util.List.of(new com.contriblens.forge.ForgeData.PullRequest(3, "Cart", "", "closed", false, "an", t, t, t,
                        "an", "feature/cart", tax, "main", squash, java.util.List.of(
                        new com.contriblens.forge.ForgeData.PrCommit(cart, "an", "An", "an@x.vn", t, "feat: cart"),
                        new com.contriblens.forge.ForgeData.PrCommit(tax, "binh", "Binh", "binh@x.vn", t, "feat: tax")),
                        java.util.List.of(), java.util.List.of(), java.util.List.of())),
                java.util.List.of(), java.util.Map.of(), java.util.List.of(), java.util.List.of());
        Path snap = tmp.resolve("squash.json.gz");
        com.contriblens.forge.Snapshot.write(data, snap);
        Path report = tmp.resolve("squash-out");
        assertEquals(0, run("analyze", dir.toString(), "--github-snapshot", snap.toString(), "--out", report.toString(),
                "--no-cache", "--no-blame", "--quiet"), err.toString(StandardCharsets.UTF_8));
        String html = Files.readString(report.resolve("report.html"));
        assertTrue(html.contains("(squash, được 80% điểm theo số dòng đã viết)"), html);
        assertTrue(html.contains("(squash, được 20% điểm theo số dòng đã viết)"));
        assertTrue(Files.exists(report.resolve("forge-snapshot.json.gz")));
    }

    @Test
    void processReadsThePolicyFromTheRepository() throws Exception {
        Path report = tmp.resolve("out");
        assertEquals(0, run("process", repo().toString(), "--out", report.toString(), "--quiet"), err.toString(StandardCharsets.UTF_8));
        String console = out.toString(StandardCharsets.UTF_8);
        assertTrue(console.contains("policy \"nhóm A\" phiên bản 1"), console);
        assertTrue(console.contains("! 1 vi phạm nghiêm trọng chưa được miễn"), console);

        String html = Files.readString(report.resolve("process.html"));
        assertFalse(html.contains("<config>") || html.contains("Binh <b>"), "phải escape");
        assertTrue(html.contains("update &lt;config&gt;"));
        assertTrue(html.contains("href=\"https://github.com/nhom/do-an/commit/"), "link tới commit trên GitHub");
        assertFalse(html.contains("S3cretValue"), "không in nguyên văn mật khẩu");
        assertTrue(html.contains("S3cr…"));

        JsonNode json = JsonReport.MAPPER.readTree(report.resolve("process.json").toFile());
        assertEquals(2, json.get("findings").size());
        assertEquals("critical", json.get("findings").get(0).get("severity").asText());
        String first = Files.readString(report.resolve("process.json"));
        assertEquals(0, run("process", tmp.resolve("repo").toString(), "--out", report.toString(), "--quiet"));
        assertEquals(first, Files.readString(report.resolve("process.json")), "chạy lại cho kết quả giống hệt từng byte");

        assertEquals(3, run("process", tmp.resolve("repo").toString(), "--out", report.toString(), "--quiet",
                "--fail-on", "critical"));
        assertEquals(0, run("process", tmp.resolve("repo").toString(), "--out", report.toString(), "--quiet",
                "--policy", writePolicy("policy: {name: lỏng, version: 1}\nrules: [{id: F, type: commit-message-format}]\n").toString(),
                "--fail-on", "critical"));
    }

    @Test
    void analyzeWithProcessAddsASection() throws Exception {
        Path report = tmp.resolve("out");
        assertEquals(0, run("analyze", repo().toString(), "--out", report.toString(), "--no-refactorings", "--no-cache",
                "--quiet", "--with-process"), err.toString(StandardCharsets.UTF_8));
        String html = Files.readString(report.resolve("report.html"));
        assertTrue(html.contains("<h2 id=\"process\">Quy trình làm việc</h2>"));
        JsonNode json = JsonReport.MAPPER.readTree(report.resolve("report.json").toFile());
        assertEquals(2, json.get("process").get("findings").size());
    }

    @Test
    void policyInitAndCheck() throws Exception {
        Path file = tmp.resolve("p.yml");
        assertEquals(0, run("policy", "init", "--preset", "github-flow", "--out", file.toString()));
        assertEquals(2, run("policy", "init", "--out", file.toString()), "không ghi đè khi thiếu --force");
        assertEquals(0, run("policy", "check", "--policy", file.toString()));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("hợp lệ"));
        assertEquals(2, run("policy", "init", "--preset", "khong-co", "--out", tmp.resolve("q.yml").toString()));
        assertEquals(1, run("policy", "check", "--policy", writePolicy("policy: {name: x}\nrules: [{id: A, type: nope}]\n").toString()));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("nope"), err.toString(StandardCharsets.UTF_8));
        assertEquals(2, run("process", tmp.toString(), "--policy", writePolicy("rules: [").toString()));
        assertEquals(2, run("process", ".", "--fail-on", "nhe"));
        assertEquals(0, run("process", "--help"));
    }

    private Path writePolicy(String text) throws Exception {
        Path f = Files.createTempFile(tmp, "policy", ".yml");
        Files.writeString(f, text);
        return f;
    }
}
