package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.git.Person;
import com.contriblens.core.identity.AiAgents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiDetectionTest {

    @TempDir
    Path dir;

    private final AnalysisOptions options = AnalysisOptions.defaults().withBlame(false).withRefactorings(false);

    @Test
    void recognizesAgentsByNameEmailAndMessage() {
        assertEquals(Optional.of("Claude"), AiAgents.agentOf(new Person("Claude Opus 4.7 (1M context)", "noreply@anthropic.com")));
        assertEquals(Optional.of("GitHub Copilot"), AiAgents.agentOf(new Person("Copilot", "198982749+Copilot@users.noreply.github.com")));
        assertEquals(Optional.of("Cursor"), AiAgents.agentOf(new Person("Cursor Agent", "cursoragent@cursor.com")));
        assertEquals(Optional.empty(), AiAgents.agentOf(new Person("Nguyễn Văn An", "an@fpt.edu.vn")));
        assertEquals(Optional.empty(), AiAgents.agentOf(new Person("Claudia Tran", "claudia@fpt.edu.vn")), "tên người có chữ claud");

        Person an = new Person("An", "an@fpt.edu.vn");
        assertEquals(Set.of("Claude"), AiAgents.inCommit(an, List.of(), "feat: x\n\n🤖 Generated with [Claude Code](https://claude.com/claude-code)"));
        assertEquals(Set.of("Aider"), AiAgents.inCommit(new Person("An (aider)", "an@fpt.edu.vn"), List.of(), "fix: y"));
        assertTrue(AiAgents.inCommit(an, List.of(), "fix: viết tay").isEmpty());
    }

    @Test
    void findsAgentConfigFiles() {
        assertEquals(Optional.of("CLAUDE.md"), AiAgents.configRoot("CLAUDE.md"));
        assertEquals(Optional.of(".agents/"), AiAgents.configRoot(".agents/skills/dataviz/SKILL.md"));
        assertEquals(Optional.of("Backend/.claude/"), AiAgents.configRoot("Backend/.claude/settings.json"));
        assertEquals(Optional.of(".github/copilot-instructions.md"), AiAgents.configRoot(".github/copilot-instructions.md"));
        assertEquals(Optional.empty(), AiAgents.configRoot("src/main/java/shop/AgentService.java"));
    }

    @Test
    void aiCoAuthorTakesNoShareButMarksTheCommit() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("src/main/java/shop/PriceService.java", ScoringTest.SERVICE)
                    .commit("An", "an@x.vn", "feat: price\n\nCo-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>");
            t.write("src/main/java/shop/PriceService.java", ScoringTest.SERVICE.replace("percent > 100", "percent >= 100"))
                    .commit("Binh", "binh@x.vn", "fix: bound");
            t.write("CLAUDE.md", "# Quy ước\n").commit("Binh", "binh@x.vn", "chore: agent notes");

            AnalysisReport r = new Analyzer(options).analyze(dir);
            CommitReport first = r.commits().get(0);
            assertEquals(List.of("Claude"), first.aiAgents());
            assertTrue(first.coAuthorIds().isEmpty(), "AI không được chia điểm");
            assertTrue(r.commits().get(1).aiAgents().isEmpty());

            MemberReport an = r.member("an@x.vn").orElseThrow();
            assertEquals(4.0, an.contribution().volume(), 1e-9, "An giữ trọn điểm");
            assertEquals(4.0, an.aiAssisted().volume(), 1e-9);
            assertTrue(r.member("ai:Claude").orElseThrow().member().ai());

            List<MemberSummary> s = MemberSummary.of(r);
            MemberSummary anSummary = s.stream().filter(x -> x.id().equals("an@x.vn")).findFirst().orElseThrow();
            assertEquals(100.0, anSummary.aiAssistedPct(), 1e-9);
            assertTrue(r.notes().stream().anyMatch(n -> n.contains("CLAUDE.md") && n.contains("Binh")), r.notes().toString());
        }
    }

    @Test
    void anAgentAsAuthorIsNotATeamMember() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("a.txt", "a\n").commit("An", "an@x.vn", "init");
            t.write("b.txt", "b\n").commit("Copilot", "198982749+Copilot@users.noreply.github.com", "Initial plan");
            AnalysisReport r = new Analyzer(options).analyze(dir);
            MemberReport copilot = r.member("ai:GitHub Copilot").orElseThrow();
            assertTrue(copilot.member().bot());
            assertEquals(100.0, r.share(r.member("an@x.vn").orElseThrow(), m -> m.baselines().commits()), 1e-9);
        }
    }

    @Test
    void saysPlainlyWhenNoTraceIsFound() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("a.txt", "a\n").commit("An", "an@x.vn", "init");
            AnalysisReport r = new Analyzer(options).analyze(dir);
            assertTrue(r.notes().stream().anyMatch(n -> n.contains("không chứng minh")), r.notes().toString());
            assertFalse(r.notes().stream().anyMatch(n -> n.contains("file cấu hình")));
        }
    }
}
