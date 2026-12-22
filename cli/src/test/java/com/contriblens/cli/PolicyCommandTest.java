package com.contriblens.cli;

import com.contriblens.llm.Llm;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.PolicyLoader;
import com.contriblens.process.policy.RuleSpec;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyCommandTest {

    private static final String TEXT = """
            # Quy ước
            - Commit message theo dạng feat: mô tả hoặc fix: mô tả.
            - Mỗi commit không quá 50 dòng.
            - Họp nhóm mỗi tuần.
            """;
    private static final String ANSWER = """
            {"items": [
              {"quotes": ["Commit message theo dạng feat: mô tả hoặc fix: mô tả."], "mapping": "rule", "ruleType": "commit-message-format",
               "params": [], "severity": "minor", "note": "", "confidence": "high"},
              {"quotes": ["Mỗi commit không quá 50 dòng."], "mapping": "rule", "ruleType": "commit-size",
               "params": [{"name": "max_meaningful_lines", "values": ["50"]}], "severity": "minor", "note": "", "confidence": "low"},
              {"quotes": ["Họp nhóm mỗi tuần."], "mapping": "manual", "ruleType": "none", "params": [], "severity": "info",
               "note": "", "confidence": "high"}
            ], "protectedBranches": []}
            """;

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private final List<Llm.Question> asked = new ArrayList<>();
    private String home;
    private Path draft;
    private Path source;

    @BeforeEach
    void files() throws Exception {
        home = System.getProperty("user.home");
        System.setProperty("user.home", tmp.resolve("home").toString());
        source = tmp.resolve("quy-uoc.md");
        Files.writeString(source, TEXT);
        draft = tmp.resolve(".contriblens.draft.yml");
    }

    @AfterEach
    void restoreHome() {
        System.setProperty("user.home", home);
    }

    private int run(String... args) {
        out.reset();
        err.reset();
        return PolicyCommand.run(Arrays.asList(args), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), m -> new Llm() {
                    public String model() {
                        return m;
                    }

                    public Answer ask(Question q) {
                        asked.add(q);
                        try {
                            return Answer.ok(new ObjectMapper().readTree(ANSWER), 1000, 1000);
                        } catch (java.io.IOException e) {
                            throw new IllegalStateException(e);
                        }
                    }
                });
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8);
    }

    @Test
    void compileSendsNothingWithoutPermission() {
        assertEquals(2, run("compile", source.toString(), "--out", draft.toString()));
        assertTrue(err().contains("--allow-llm") && err().contains("--print-prompt"), err());
        assertEquals(List.of(), asked);
        assertFalse(Files.exists(draft));

        assertEquals(0, run("compile", source.toString(), "--print-prompt"));
        assertTrue(out().contains("commit-size") && out().contains("Mỗi commit không quá 50 dòng"));
        assertEquals(List.of(), asked);
    }

    @Test
    void compileWithAiTellsTheCostAndReusesTheAnswer() throws Exception {
        assertEquals(0, run("compile", source.toString(), "--allow-llm", "--out", draft.toString()), err());
        assertTrue(err().contains("gửi quy-uoc.md cho claude-opus-5-6, tốn nhiều nhất khoảng 0."), err());
        assertTrue(err().contains("tổng cộng đã gọi 1 lần, chi phí khoảng 0.024 USD"), err());
        assertTrue(out().contains("2 quy tắc máy kiểm tra") && out().contains("1 điều người phải tự kiểm tra"), out());
        assertEquals("quy-uoc.md", PolicyLoader.load(Files.readString(draft)).policy().source(), "không ghi đường dẫn máy cá nhân");

        assertEquals(2, run("compile", source.toString(), "--allow-llm", "--out", draft.toString()), "không ghi đè khi chưa có --force");
        assertEquals(0, run("compile", source.toString(), "--allow-llm", "--out", draft.toString(), "--force"));
        assertEquals(1, asked.size(), "lần hai lấy từ cache");
    }

    @Test
    void dryRunShowsCountsAndExamples() throws Exception {
        compile();
        Path repo = tmp.resolve("repo");
        try (Git g = Git.init().setDirectory(repo.toFile()).setInitialBranch("main").call()) {
            commit(g, repo, "chore: init", "");
            commit(g, repo, "feat: small", "class A {}\n");
            commit(g, repo, "update", "class A {\n" + " int a;\n".repeat(60) + "}\n");
            commit(g, repo, "sửa", "class A {\n" + " int a;\n".repeat(60) + " int b;\n}\n");
        }
        assertEquals(0, run("dry-run", repo.toString(), "--policy", draft.toString()), err());
        assertTrue(out().contains("COMMIT-MESSAGE-FORMAT: 2/3 lần xét vi phạm  <- hơn một nửa vi phạm"), out());
        assertTrue(out().contains("COMMIT-SIZE: 1/3 lần xét vi phạm\n") || out().contains("COMMIT-SIZE: 1/3 lần xét vi phạm\r\n"), out());
        assertTrue(out().contains(": update)"), "ví dụ phải cho thấy commit nào: " + out());
        assertTrue(out().contains("Người phải tự kiểm tra: Họp nhóm mỗi tuần."), out());
    }

    private static void commit(Git g, Path repo, String message, String text) throws Exception {
        Files.writeString(repo.resolve("A.java"), text);
        g.add().addFilepattern(".").call();
        PersonIdent p = new PersonIdent("An", "an@x.vn", Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC);
        g.commit().setAuthor(p).setCommitter(p).setMessage(message).setSign(false).call();
    }

    @Test
    void approveStampsTheApproverAndTheNextVersion() throws Exception {
        compile();
        assertEquals(2, run("approve", "--draft", draft.toString()), "phải có tên người duyệt");
        assertEquals(0, run("approve", "--draft", draft.toString(), "--by", "Trần \"An\"", "--by", "GV: Bình", "--effective-from",
                "2026-10-05"), err());
        Path target = tmp.resolve(".contriblens.yml");
        Policy v1 = PolicyLoader.load(Files.readString(target)).policy();
        assertEquals(1, v1.version());
        assertEquals(List.of("Trần \"An\"", "GV: Bình"), v1.approvedBy());
        assertEquals(Instant.parse("2026-10-04T17:00:00Z"), v1.effectiveFrom());
        assertFalse(Files.readString(target).contains("BẢN NHÁP") || Files.readString(target).contains("CẦN XEM KỸ"));
        assertTrue(Files.readString(target).contains("# “Mỗi commit không quá 50 dòng.”"), "giữ câu gốc cạnh quy tắc");

        Files.writeString(target, Files.readString(target) + "waivers:\n  - {rule: COMMIT-SIZE, commit: abcdef1, reason: khởi tạo, approved_by: GV}\n");
        Files.writeString(draft, Files.readString(draft).replace("max_meaningful_lines: 50", "max_meaningful_lines: 80"));
        assertEquals(0, run("approve", "--draft", draft.toString(), "--by", "An"), err());
        Policy v2 = PolicyLoader.load(Files.readString(target)).policy();
        assertEquals(2, v2.version());
        assertEquals(80, v2.rules().stream().filter(r -> r.type().equals("commit-size")).findFirst().map(RuleSpec::params)
                .orElseThrow().get("max_meaningful_lines"));
        assertTrue(out().contains("~ COMMIT-SIZE") && out().contains("1 miễn trừ của phiên bản cũ"), out());
        assertFalse(out().contains("COMMIT-MESSAGE-FORMAT"), "quy tắc không đổi thì không in: " + out());
    }

    @Test
    void approveRefusesWhenTheWrittenRulesChangedAfterTheDraft() throws Exception {
        compile();
        Files.writeString(source, TEXT + "- Thêm một điều.\n");
        assertEquals(2, run("approve", "--draft", draft.toString(), "--by", "An"));
        assertTrue(err().contains("quy-uoc.md đã đổi sau khi tạo bản nháp"), err());
        assertFalse(Files.exists(tmp.resolve(".contriblens.yml")));
    }

    private void compile() throws Exception {
        Path answer = tmp.resolve("answer.json");
        Files.writeString(answer, ANSWER);
        assertEquals(0, run("compile", source.toString(), "--answer", answer.toString(), "--out", draft.toString()), err());
        assertEquals(List.of(), asked);
    }
}
