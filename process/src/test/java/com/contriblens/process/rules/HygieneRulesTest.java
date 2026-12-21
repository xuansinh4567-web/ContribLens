package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HygieneRulesTest {

    @TempDir
    Path tmp;

    @Test
    void timestampAndIdentityRules() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.at("2026-10-01T09:00:00Z").committer("An <an@x.vn>", "2026-10-05T09:00:00Z");
            g.commit("An <an@x.vn>", "feat: backdated", "a.txt", "1");
            g.at("2026-10-02T09:00:00Z").committer("Binh <binh@x.vn>", "2026-10-09T09:00:00Z");
            g.commit("An <an@x.vn>", "feat: rebased by Binh", "a.txt", "2");
            for (int i = 0; i < 3; i++) {
                g.at("2026-10-03T10:00:00Z").commit("Cuong <cuong@x.vn>", "feat: batch " + i, "c.txt", String.valueOf(i));
            }
            g.at("2026-10-04T10:00:00Z").commit("Dung <dung@DESKTOP-7QK2.local>", "feat: from laptop", "d.txt", "1");
            g.at("2026-10-10T10:00:00Z").commit("An <an@x.vn>", "docs: notes", "e.txt", "1");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules:
                  - {id: TIME, type: timestamp-anomaly}
                  - {id: ID, type: identity-hygiene}
                """);
        List<String> timeSubjects = p.findings().stream().filter(f -> f.ruleId().equals("TIME")).map(f -> f.message()).toList();
        assertEquals(4, timeSubjects.size(), timeSubjects.toString());
        assertTrue(timeSubjects.get(0).contains("lệch ngày commit 96 giờ"), timeSubjects.toString());
        assertTrue(timeSubjects.stream().filter(m -> m.contains("3 commit của cùng người trong cùng một giây")).count() == 3);
        assertEquals(1, Harness.tally(p, "TIME", "an@x.vn").findings(), "commit rebase do Bình không bị tính lệch ngày");

        assertEquals(1, Harness.tally(p, "ID", "binh@x.vn").findings(), "Bình commit lại commit của An");
        assertEquals(1, p.tallies().stream().filter(t -> t.ruleId().equals("ID") && t.memberId().startsWith("dung"))
                .mapToInt(ProcessReport.Tally::findings).sum(), "email mặc định của máy");
        assertEquals(0, Harness.tally(p, "ID", "an@x.vn").findings());
        assertEquals(1, Harness.tally(p, "ID", "an@x.vn").opportunities());
    }
}
