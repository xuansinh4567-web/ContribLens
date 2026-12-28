package com.contriblens.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoCommandTest {

    @TempDir
    Path dir;

    private final ByteArrayOutputStream text = new ByteArrayOutputStream();

    private int run(Object... args) {
        PrintStream out = new PrintStream(text, true);
        return Main.run(java.util.Arrays.stream(args).map(Object::toString).toArray(String[]::new), out, out);
    }

    @Test
    void theDemoShowsWhatCountingLinesGetsWrong() throws Exception {
        Path repo = dir.resolve("demo");
        assertEquals(0, run("demo", repo), text::toString);
        assertEquals(0, run("analyze", repo, "--with-process", "--no-refactorings", "--no-cache", "--quiet", "--out", dir.resolve("out")), text::toString);

        JsonNode json = new ObjectMapper().readTree(Files.readString(dir.resolve("out/report.json")));
        Map<String, JsonNode> members = new HashMap<>();
        json.get("summary").forEach(m -> members.put(m.get("id").asText(), m));
        assertEquals(4, members.size());
        JsonNode chi = members.get("chi@example.com");
        assertTrue(chi.get("linesPct").asDouble() > 60, "Chi phải dẫn đầu khi đếm dòng: " + chi);
        assertTrue(chi.get("volumePct").asDouble() < 10, "nhưng gần như không viết code: " + chi);
        assertTrue(members.get("an@example.com").get("volumePct").asDouble() > 40, members.toString());

        assertEquals(0, run("weekly", repo, "--week", "2026-W42", "--out", dir.resolve("week")), text::toString);
        assertTrue(Files.readString(dir.resolve("week/2026-W42.md")).contains("Hồ Dũng"));
    }

    @Test
    void theHistoryIsTheSameEveryTimeAndNothingIsOverwritten() throws Exception {
        String[] heads = new String[2];
        for (int i = 0; i < 2; i++) {
            DemoCommand.create(dir.resolve("r" + i));
            try (Git git = Git.open(dir.resolve("r" + i).toFile())) {
                heads[i] = git.getRepository().resolve("main").name();
                assertTrue(git.status().call().isClean());
            }
        }
        assertEquals(heads[0], heads[1]);
        assertEquals(2, run("demo", dir.resolve("r0")));
        assertEquals(2, run("demo", dir.resolve("x"), "thừa"));
    }
}
