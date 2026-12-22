package com.contriblens.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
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

class WeeklyCommandTest {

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

    private static void commit(Git g, String day, String file, String text) throws Exception {
        Files.writeString(g.getRepository().getWorkTree().toPath().resolve(file), text);
        g.add().addFilepattern(".").call();
        PersonIdent p = new PersonIdent("An & Co", "an@x.vn", Instant.parse(day + "T03:00:00Z"), ZoneOffset.UTC);
        g.commit().setAuthor(p).setCommitter(p).setMessage("feat: " + file).setSign(false).call();
    }

    @Test
    void writesTheDigestAndNoticesARewrittenHistory() throws Exception {
        Path repo = tmp.resolve("repo");
        Path dir = tmp.resolve("weekly");
        String[] base = {"weekly", repo.toString(), "--out", dir.toString(), "--quiet", "--no-cache", "--week"};
        try (Git g = Git.init().setDirectory(repo.toFile()).setInitialBranch("main").call()) {
            commit(g, "2026-10-13", "A.java", "class A { int a(int x) { return x + 1; } }\n");
            commit(g, "2026-10-14", "B.java", "class B { int b(int x) { return x + 2; } }\n");
            assertEquals(0, run(with(base, "2026-W42")), out());
            assertTrue(out().contains("2 commit, 100% đóng góp"), out());

            commit(g, "2026-10-20", "application.properties", "spring.datasource.password=Sup3rS3cret\n");
            assertEquals(0, run(with(base, "2026-W43")), out());
            assertTrue(out().contains("**[Ngay]** Vi phạm nghiêm trọng, An & Co"), out());
            assertFalse(out().contains("Lịch sử bị viết lại"), out());
            assertFalse(out().contains("Sup3rS3cret"));
            String html = Files.readString(dir.resolve("2026-W43.html"));
            assertTrue(html.contains("An &amp; Co") && !html.contains("An & Co") && !html.contains("Sup3rS3cret"));
            assertEquals("2026-W42", new ObjectMapper().readTree(dir.resolve("2026-W43.json").toFile()).path("previousWeek").asText());

            g.reset().setMode(ResetCommand.ResetType.HARD).setRef("HEAD~2").call();
            commit(g, "2026-10-27", "C.java", "class C { int c(int x) { return x + 3; } }\n");
            assertEquals(0, run(with(base, "2026-W44")), out());
            assertTrue(out().contains("**[Ngay]** Lịch sử bị viết lại: Commit đầu nhánh của bản tin 2026-W43"), out());
        }
        assertEquals(2, run(with(base, "tuần này")));
    }

    private static String[] with(String[] head, String last) {
        String[] a = java.util.Arrays.copyOf(head, head.length + 1);
        a[head.length] = last;
        return a;
    }
}
