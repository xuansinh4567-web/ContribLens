package com.contriblens.process.weekly;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.identity.Aliases;
import com.contriblens.forge.ForgeData;
import com.contriblens.process.PolicyTimeline;
import com.contriblens.process.ProcessChecker;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.RepoFacts;
import com.contriblens.process.TestGit;
import com.contriblens.process.policy.PolicyLoader;
import com.contriblens.process.weekly.WeeklyReport.Flag;
import com.contriblens.process.weekly.WeeklyReport.Flag.Type;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeeklyTest {

    private static final Week W = Week.parse("2026-W43"); // 19/10 đến 25/10
    private static final String POLICY = """
            policy: {name: t, version: 1}
            rules:
              - {id: FMT, type: commit-message-format, severity: major}
              - {id: SEC, type: secret-in-diff, severity: critical}
            """;

    @TempDir
    Path dir;
    private int n;

    @Test
    void weeksStartOnMondayInVietnamTime() {
        assertEquals("2026-W43", Week.of(Instant.parse("2026-10-18T17:00:00Z")).id(), "0 giờ thứ Hai ở Việt Nam");
        assertEquals("2026-W42", Week.of(Instant.parse("2026-10-18T16:59:59Z")).id());
        assertEquals("2026-10-19", W.start().toString());
        assertEquals("2026-10-25", W.end().toString());
        assertEquals("2025-W52", Week.parse("2026-W01").minus(1).id());
        assertEquals("2026-W53", Week.parse("2026-W53").id());
        assertThrows(IllegalArgumentException.class, () -> Week.parse("2025-W53"));
        assertThrows(IllegalArgumentException.class, () -> Week.parse("2026-51"));
    }

    /** Một class mới có vài method, để có điểm đóng góp thật. */
    private void work(TestGit g, String who, String day, String message) throws Exception {
        n++;
        StringBuilder s = new StringBuilder("class C" + n + " {\n");
        for (int i = 0; i < 6; i++) {
            s.append("    int m").append(i).append("(int a) {\n        int b = a * ").append(n * 7 + i).append(";\n        if (b > ").append(n + i)
                    .append(") {\n            b -= a;\n        }\n        return b + ").append(i).append(";\n    }\n");
        }
        g.at(day + "T03:00:00Z").commit(who, message, "src/main/java/C" + n + ".java", s.append("}\n").toString());
    }

    private WeeklyReport report(ForgeData forge, boolean rewritten, Set<String> fresh) throws Exception {
        AnalysisReport a = new Analyzer(AnalysisOptions.defaults().withBlame(false)).analyze(dir);
        PolicyTimeline t = PolicyTimeline.single(PolicyLoader.load(POLICY).policy());
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            List<ProcessReport> weekly = new ArrayList<>();
            for (int k = 3; k >= 0; k--) {
                weekly.add(new ProcessChecker().within(W.minus(k)::contains).check(facts, t, Aliases.empty(), true, null, forge));
            }
            return Weekly.of(new Weekly.Input(W, a, new ProcessChecker().check(facts, t, Aliases.empty(), true, null, forge), weekly,
                    forge, "2026-W42", rewritten, fresh, Set.of("binh@x.vn"), List.of("Dung")));
        }
    }

    private static List<String> of(WeeklyReport r, Type type) {
        return r.flags().stream().filter(f -> f.type() == type).map(f -> String.valueOf(f.memberId())).toList();
    }

    @Test
    void flagsWhatTheTeamShouldTalkAbout() throws Exception {
        String old;
        try (TestGit g = TestGit.init(dir)) {
            work(g, "Cuong <cuong@x.vn>", "2026-09-30", "feat: start");
            for (int i = 0; i < 5; i++) {
                work(g, "An <an@x.vn>", "2026-10-0" + (5 + i % 3), "feat: part " + i);
            }
            old = g.at("2026-10-13T03:00:00Z").commit("An <an@x.vn>", "feat: config", "src/main/resources/application.properties",
                    "spring.datasource.password=Sup3rS3cret\n");
            work(g, "Binh <binh@x.vn>", "2026-10-14", "feat: hello");
            for (int i = 0; i < 5; i++) {
                work(g, "An <an@x.vn>", "2026-10-2" + i, "cập nhật " + i);
            }
            StringBuilder generated = new StringBuilder();
            for (int i = 0; i < 3000; i++) {
                generated.append("\n");
            }
            g.at("2026-10-21T03:00:00Z").commit("Binh <binh@x.vn>", "feat: big", "package-lock.json", "{\n" + generated + "}\n");
        }
        WeeklyReport r = report(null, false, Set.of());
        assertEquals(List.of("Dung", "cuong@x.vn"), of(r, Type.SILENT), "Dung chưa có commit nào; Cuong nghỉ hai tuần");
        assertTrue(r.flags().stream().anyMatch(f -> f.type() == Type.SILENT && f.message().contains("Commit gần nhất: tuần 2026-W40")));
        assertEquals(List.of("an@x.vn"), of(r, Type.COMPLIANCE_DROP));
        assertEquals(List.of("binh@x.vn"), of(r, Type.INFLATED));
        assertEquals(List.of("binh@x.vn"), of(r, Type.UNKNOWN_IDENTITY));
        assertEquals(List.of(), of(r, Type.LOAD), "nhóm ba người thì không báo lệch tải");
        assertEquals(List.of(), of(r, Type.CRITICAL), "mật khẩu đã báo ở tuần trước");
        assertEquals(4, r.weeks().size());
        WeeklyReport.MemberWeek an = r.weeks().get(3).members().get(0);
        assertEquals(5, an.commits());
        assertEquals(5, an.findings());
        assertEquals(r.json(), report(null, false, Set.of()).json(), "chạy lại cho kết quả giống hệt");

        r = report(null, true, Set.of(old));
        assertEquals(List.of("an@x.vn"), of(r, Type.CRITICAL), "commit cũ vừa được đưa lên nhánh vẫn được báo");
        assertEquals(List.of("null"), of(r, Type.HISTORY_REWRITTEN));
        assertTrue(r.flags().get(0).urgent());
    }

    @Test
    void flagsUnevenLoadAndUnreviewedPulls() throws Exception {
        try (TestGit g = TestGit.init(dir)) {
            work(g, "Binh <binh@x.vn>", "2026-10-12", "feat: b");
            work(g, "Cuong <cuong@x.vn>", "2026-10-13", "feat: c");
            work(g, "Dao <dao@x.vn>", "2026-10-13", "feat: d");
            for (int i = 0; i < 7; i++) {
                work(g, "An <an@x.vn>", i % 2 == 0 ? "2026-10-14" : "2026-10-20", "feat: a" + i);
            }
        }
        ForgeData forge = new ForgeData("nhom/do-an", Instant.parse("2026-10-26T00:00:00Z"), List.of(
                pull(1, "2026-10-20T03:00:00Z", null), pull(2, "2026-10-21T03:00:00Z", "2026-10-21T04:00:00Z"),
                pull(3, "2026-10-22T03:00:00Z", "2026-10-22T02:00:00Z"), pull(4, "2026-10-12T03:00:00Z", null)),
                List.of(), java.util.Map.of(), List.of(), List.of());
        WeeklyReport r = report(forge, false, Set.of());
        assertEquals(List.of("an@x.vn"), of(r, Type.LOAD));
        Flag f = r.flags().stream().filter(x -> x.type() == Type.REVIEW_SKIPPED).findFirst().orElseThrow();
        assertTrue(f.message().startsWith("2/3 pull request"), "review sau khi merge không tính: " + f.message());
        assertEquals(List.of("Dung"), of(r, Type.SILENT), "nghỉ một tuần chưa phải im lặng");
    }

    private static ForgeData.PullRequest pull(int number, String merged, String reviewed) {
        Instant m = Instant.parse(merged);
        return new ForgeData.PullRequest(number, "t", "", "closed", false, "an", m.minusSeconds(3600 * 20), m, m, "an", "f", "h", "main",
                "s" + number, List.of(), reviewed == null ? List.of() : List.of(new ForgeData.Review("binh", "APPROVED",
                Instant.parse(reviewed), "ok", "h")), List.of(), List.of());
    }
}
