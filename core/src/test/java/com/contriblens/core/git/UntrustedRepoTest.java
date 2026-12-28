package com.contriblens.core.git;

import com.contriblens.core.TestRepo;
import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Repo được phân tích có thể do người khác nộp: nó không được chạy lệnh trên máy này hay tự sửa kết quả. */
class UntrustedRepoTest {

    @TempDir
    Path dir;

    private static final String CODE = """
            public class Tax {
                public int of(int price) {
                    int rate = 10;
                    int tax = price * rate / 100;
                    return tax;
                }
            }
            """;

    @Test
    void repoConfigCannotRunCommandsOrMoveCredit() throws Exception {
        Assumptions.assumeTrue(GitBlame.available(), "cần git dòng lệnh");
        Path repo = dir.resolve("repo");
        try (TestRepo t = TestRepo.init(repo)) {
            t.write("Tax.java", CODE).commit("An", "an@x.vn", "tax");
            String mallory = t.write("Tax.java", CODE.replace("int rate = 10", "int rate = 8"))
                    .commit("Mallory", "mallory@x.vn", "rate");
            t.write(".gitattributes", "*.java diff=evil\n").write(".mailmap", "Mallory <mallory@x.vn> <an@x.vn>\n")
                    .write("ignored", mallory + "\n").commit("Mallory", "mallory@x.vn", "config");
            Path marker = dir.resolve("PWNED");
            Files.writeString(repo.resolve(".git/config"), "\n[diff \"evil\"]\n\ttextconv = \"touch '"
                    + marker.toString().replace('\\', '/') + "'; cat\"\n[blame]\n\tignoreRevsFile = \""
                    + repo.resolve("ignored").toString().replace('\\', '/') + "\"\n", StandardOpenOption.APPEND);

            AnalysisReport r = new Analyzer(AnalysisOptions.defaults()).analyze(repo);

            assertFalse(Files.exists(marker), "lệnh textconv của repo đã được chạy");
            assertTrue(r.blameAvailable());
            assertEquals(6, r.member("an@x.vn").orElseThrow().baselines().blameLines());
            assertEquals(4, r.member("an@x.vn").orElseThrow().survivingLines());
            assertEquals(1, r.member("mallory@x.vn").orElseThrow().survivingLines());
        }
    }

    @Test
    void bareAndShallowClonesCanBeBlamed() throws Exception {
        Assumptions.assumeTrue(GitBlame.available(), "cần git dòng lệnh");
        Path repo = dir.resolve("repo");
        try (TestRepo t = TestRepo.init(repo)) {
            t.write("a.txt", "1\n2\n3\n").commit("An", "an@x.vn", "a");
            t.write("a.txt", "1\n2\nba\n").commit("Binh", "binh@x.vn", "b");
        }
        for (boolean shallow : new boolean[]{false, true}) {
            Path clone = dir.resolve("clone-" + shallow);
            var cmd = Git.cloneRepository().setURI(repo.toUri().toString()).setDirectory(clone.toFile()).setBare(true);
            (shallow ? cmd.setDepth(1) : cmd).call().close();

            AnalysisReport r = new Analyzer(AnalysisOptions.defaults()).analyze(clone);

            assertTrue(r.blameAvailable());
            assertEquals(shallow ? 3 : 1, r.member("binh@x.vn").orElseThrow().baselines().blameLines());
        }
    }

    @Test
    void programsAreFoundOnlyInAbsolutePathEntries() throws Exception {
        String file = File.separatorChar == '\\' ? "tool.exe" : "tool";
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Files.writeString(bin.resolve(file), "").toFile().setExecutable(true);
        Path relative = Path.of("").toAbsolutePath().getRoot().equals(dir.toAbsolutePath().getRoot())
                ? Path.of("").toAbsolutePath().relativize(bin.toAbsolutePath()) : Path.of(".");

        assertTrue(Executables.find("tool", String.join(File.pathSeparator, List.of("", ".", relative.toString()))).isEmpty());
        assertEquals(bin.resolve(file), Executables.find("tool", "." + File.pathSeparator + bin.toAbsolutePath()).orElseThrow());
        assertTrue(Executables.find("tool", null).isEmpty());
    }
}
