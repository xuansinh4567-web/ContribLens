package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageRulesTest {

    @TempDir
    Path tmp;

    Path repo(String... messages) throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "initial commit, never judged", "a.txt", "0");
            int i = 1;
            for (String m : messages) {
                g.commit("An <an@x.vn>", m, "a.txt", String.valueOf(i++));
            }
        }
        return tmp.resolve("r");
    }

    @Test
    void conventionalFormat() throws Exception {
        Path r = repo("feat(auth): add login form", "Add login", "feature: add login form",
                "fix: " + "x".repeat(80), "docs: readme\nbody without blank line",
                "Revert \"feat(auth): add login form\"\n\nThis reverts commit 1234567.");
        ProcessReport p = Harness.run(r, "main", """
                policy: {name: t, version: 1}
                rules: [{id: F, type: commit-message-format}]
                """);
        List<String> subjects = Harness.evidence(p, "F", "subject");
        assertEquals(List.of("Add login", "feature: add login form", "fix: " + "x".repeat(80), "docs: readme"), subjects);
        assertEquals(5, Harness.tally(p, "F", "an@x.vn").opportunities(), "commit đầu và revert do git tạo không bị xét");
        assertEquals("Commit message type \"feature\" không có trong danh sách feat, fix, chore, docs, refactor, test, style, ci, "
                + "perf, build, revert", p.findings().stream().filter(f -> f.evidence().get("subject").startsWith("feature"))
                .findFirst().orElseThrow().message());
    }

    @Test
    void vagueMessages() throws Exception {
        Path r = repo("update", "fix: bug", "sửa lỗi", "feat: add booking calendar", "sửa lỗi đăng nhập khi sai mật khẩu");
        ProcessReport p = Harness.run(r, "main", """
                policy: {name: t, version: 1}
                rules: [{id: V, type: commit-message-vague}]
                """);
        assertEquals(List.of("update", "fix: bug", "sửa lỗi"), Harness.evidence(p, "V", "subject"));
    }

    @Test
    void languageAndIssueReferences() throws Exception {
        Path r = repo("feat: thêm trang đặt sân #12", "feat: add booking page", "docs: cập nhật README", "fix: sửa lỗi SWP-7");
        ProcessReport lang = Harness.run(r, "main", """
                policy: {name: t, version: 1}
                rules: [{id: L, type: commit-message-language, params: {language: vi}}]
                """);
        assertEquals(List.of("feat: add booking page"), Harness.evidence(lang, "L", "subject"));
        ProcessReport issue = Harness.run(r, "main", """
                policy: {name: t, version: 1}
                rules: [{id: I, type: commit-references-issue}]
                """);
        assertEquals(List.of("feat: add booking page"), Harness.evidence(issue, "I", "subject"));
        assertEquals(3, Harness.tally(issue, "I", "an@x.vn").opportunities(), "commit docs được miễn");
    }
}
