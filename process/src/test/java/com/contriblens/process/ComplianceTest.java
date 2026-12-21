package com.contriblens.process;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ComplianceTest {

    @TempDir
    Path tmp;

    @Test
    void ratesPerRuleAndWeightedPerMember() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.commit("An <an@x.vn>", "feat: one", "a.txt", "1");
            g.commit("An <an@x.vn>", "update", "a.txt", "2");
            g.commit("An <an@x.vn>", "fix stuff", "a.txt", "3");
            g.commit("An <an@x.vn>", "feat: four\n\nRefs #4", "a.txt", "4");
            g.commit("Binh <binh@x.vn>", "feat: password", ".env", "DB_PASSWORD=Hunter22x\n");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules:
                  - {id: FORMAT, type: commit-message-format, severity: minor}
                  - {id: ISSUE, type: commit-references-issue, severity: info}
                  - {id: SECRET, type: secret-in-diff, severity: critical}
                waivers:
                  - {rule: FORMAT, member: an@x.vn, reason: "học cách viết message", approved_by: thầy}
                """);
        ProcessReport.Tally format = Harness.tally(p, "FORMAT", "an@x.vn");
        assertEquals(4, format.opportunities());
        assertEquals(0, format.findings());
        assertEquals(2, format.waived());
        assertEquals(1.0, format.compliance());

        ProcessReport.MemberCompliance binh = p.memberCompliance().stream().filter(m -> m.memberId().equals("binh@x.vn"))
                .findFirst().orElseThrow();
        assertEquals(1, binh.critical());
        assertEquals(1 - 5.0 / (5 + 1), binh.compliance(), 1e-4, "1 − (5×1) / (1×1 + 5×1): info không có trọng số");

        ProcessReport.RuleCompliance issue = p.ruleCompliance().stream().filter(r -> r.ruleId().equals("ISSUE"))
                .findFirst().orElseThrow();
        assertEquals(5, issue.opportunities());
        assertEquals(4, issue.findings());
        assertEquals(0.2, issue.compliance());
        assertNull(Compliance.rate(0, 0));
    }
}
