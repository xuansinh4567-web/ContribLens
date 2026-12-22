package com.contriblens.cli;

import com.contriblens.process.AiDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiCommandTest {

    @TempDir
    Path tmp;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private int run(String... args) {
        out.reset();
        PrintStream p = new PrintStream(out, true, StandardCharsets.UTF_8);
        return Main.run(args, p, p);
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void confirmsAndRejectsByRuleAndSubject() throws Exception {
        String sha = "abcdef1234567890abcdef1234567890abcdef12";
        Path report = tmp.resolve("process.json");
        Files.writeString(report, """
                {"aiReviews": [
                  {"ruleId": "AI", "subject": {"kind": "COMMIT", "id": "%s"}, "memberId": "an@x.vn", "at": "2026-10-01T00:00:00Z",
                   "verdict": "fail", "quotes": ["update"], "reason": "quá chung", "model": "m", "decision": null},
                  {"ruleId": "RV", "subject": {"kind": "PULL_REQUEST", "id": "12"}, "memberId": "an@x.vn", "at": "2026-10-01T00:00:00Z",
                   "verdict": "pass", "quotes": [], "reason": "", "model": "m", "decision": null},
                  {"ruleId": "RV", "subject": {"kind": "PULL_REQUEST", "id": "12"}, "memberId": "binh@x.vn", "at": "2026-10-01T00:00:00Z",
                   "verdict": "pass", "quotes": [], "reason": "", "model": "m", "decision": null}
                ]}
                """.formatted(sha));
        Path file = tmp.resolve("d.json");
        String[] base = {"--report", report.toString(), "--file", file.toString(), "--by", "GV"};

        assertEquals(0, run("ai", "list", "--report", report.toString(), "--file", file.toString()));
        assertTrue(out().contains("AI  commit abcdef1  AI: chưa đạt  quá chung") && out().contains("3 kết luận chờ"), out());
        assertEquals(2, run(with(base, "ai", "confirm", "--rule", "AI", "--subject", "abc")), "mã commit quá ngắn");
        assertEquals(2, run(with(base, "ai", "reject", "--rule", "RV", "--subject", "#12")));
        assertTrue(out().contains("--member: an@x.vn, binh@x.vn"), out());

        assertEquals(0, run(with(base, "ai", "confirm", "--rule", "AI", "--subject", "ABCDEF1")), out());
        assertEquals(0, run(with(base, "ai", "reject", "--rule", "AI", "--subject", "abcdef1", "--note", "đủ rõ")), out());
        assertEquals(0, run(with(base, "ai", "confirm", "--rule", "RV", "--subject", "12", "--member", "binh@x.vn")), out());
        List<AiDecision> d = AiDecision.parse(Files.readString(file));
        assertEquals(2, d.size(), "quyết định sau thay quyết định trước của cùng mục");
        assertEquals("đủ rõ", d.get(0).note());
        assertTrue(!d.get(0).confirmed() && !d.get(0).violation());
        assertTrue(out().contains("đồng ý với AI 1/2 mục"), out());
    }

    private static String[] with(String[] tail, String... head) {
        List<String> all = new java.util.ArrayList<>(List.of(head));
        all.addAll(List.of(tail));
        return all.toArray(String[]::new);
    }
}
