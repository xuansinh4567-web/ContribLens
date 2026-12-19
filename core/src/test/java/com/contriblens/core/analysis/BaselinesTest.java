package com.contriblens.core.analysis;

import com.contriblens.core.TestRepo;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.filter.IgnoreReason;
import com.contriblens.core.git.GitBlame;
import com.contriblens.core.identity.Aliases;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BaselinesTest {

    @TempDir
    Path dir;

    @Test
    void analyzesTheMainBranchEvenWhenAFeatureBranchIsCheckedOut() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("App.java", "class App {}\n").commit("An", "an@x.vn", "init");
            t.branch("feature/x").write("B.java", "class B {}\n").commit("Binh", "binh@x.vn", "unmerged work");

            java.util.List<String> stages = new java.util.ArrayList<>();
            Progress recorder = new Progress() {
                public void start(String stage, int total) { stages.add(stage + ":" + total); }
                public void advance() { }
                public void finish(double seconds) { }
            };
            AnalysisReport r = new Analyzer(AnalysisOptions.defaults().withBlame(false).withProgress(recorder)).analyze(dir);
            assertEquals("main", r.branch());
            assertEquals(1, r.commits().size(), "commit chưa merge không được tính");
            assertTrue(r.member("binh@x.vn").isEmpty());
            assertTrue(r.notes().stream().anyMatch(n -> n.contains("đang ở nhánh feature/x")), r.notes().toString());
            assertTrue(stages.contains("Chấm điểm từng commit:1"), stages.toString());
            assertTrue(r.timings().containsKey("Chấm điểm (AST)"), r.timings().toString());

            AnalysisReport feature = new Analyzer(AnalysisOptions.defaults().withBlame(false).withBranch("feature/x")).analyze(dir);
            assertEquals(2, feature.commits().size());
            assertTrue(feature.notes().stream().noneMatch(n -> n.contains("đang ở nhánh")));
        }
    }

    @Test
    void countsCommitsAndLinesNaivelyPerMember() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("App.java", "class App {}\n").commit("An", "an@x.vn", "init");
            t.write("package-lock.json", "{\n}\n".repeat(50)).commit("Binh", "binh@x.vn", "deps");
            t.write("App.java", "class App {\n  int x;\n}\n").commit("An", "an@x.vn", "field");

            AnalysisReport r = new Analyzer(AnalysisOptions.defaults().withBlame(false)).analyze(dir);

            MemberReport an = r.member("an@x.vn").orElseThrow();
            MemberReport binh = r.member("binh@x.vn").orElseThrow();
            assertEquals(2, an.baselines().commits());
            assertEquals(1 + 4, an.baselines().linesChanged()); // 1 dòng, rồi -1 +3
            assertEquals(100, binh.baselines().linesChanged(), "đếm dòng ngây thơ tính cả file lock");
            assertEquals(100.0 * 100 / 105, r.share(binh, m -> m.baselines().linesChanged()), 1e-9);

            FileReport lock = r.commits().get(1).files().get(0);
            assertEquals(FileKind.IGNORED, lock.kind());
            assertEquals(IgnoreReason.LOCK_FILE, lock.ignoreReason());
            assertFalse(r.blameAvailable());
        }
    }

    @Test
    void creditsCoAuthorsAndAppliesAliasesAndWindow() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.at("2026-09-01T00:00:00Z").write("a.txt", "a\n").commit("An", "an@school.vn", "old work");
            t.at("2026-10-01T00:00:00Z").write("b.txt", "b\n")
                    .commit("An", "an@home.vn", "pair\n\nCo-authored-by: Binh <binh@x.vn>");

            AnalysisOptions opts = AnalysisOptions.defaults().withBlame(false)
                    .withAliases(Aliases.parse("An = an@school.vn, an@home.vn"))
                    .withWindow(Instant.parse("2026-09-15T00:00:00Z"), null);
            AnalysisReport r = new Analyzer(opts).analyze(dir);

            assertEquals(2, r.members().size());
            MemberReport an = r.member("alias:An").orElseThrow();
            assertEquals(1, an.baselines().commits(), "commit trước khoảng thời gian không được tính");
            CommitReport pair = r.commits().get(1);
            assertEquals("alias:An", pair.memberId());
            assertEquals(java.util.List.of("binh@x.vn"), pair.coAuthorIds());
            assertTrue(pair.inWindow());
            assertFalse(r.commits().get(0).inWindow());
        }
    }

    @Test
    void blameLinesUseTheCurrentVersion() throws Exception {
        Assumptions.assumeTrue(GitBlame.available(), "cần git dòng lệnh");
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("a.txt", "1\n2\n3\n4\n").commit("An", "an@x.vn", "a");
            t.write("a.txt", "1\n2\nba\nbon\n").commit("Binh", "binh@x.vn", "b");

            AnalysisReport r = new Analyzer(AnalysisOptions.defaults()).analyze(dir);
            assertTrue(r.blameAvailable());
            assertEquals(2, r.member("an@x.vn").orElseThrow().baselines().blameLines());
            assertEquals(2, r.member("binh@x.vn").orElseThrow().baselines().blameLines());
        }
    }
}
