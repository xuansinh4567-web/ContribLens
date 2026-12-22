package com.contriblens.process;

import com.contriblens.core.identity.Aliases;
import com.contriblens.process.policy.PolicyLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Đề nghị miễn trừ trong commit, quyết định của người về kết quả AI, và giới hạn theo khoảng thời gian. */
class DecisionsTest {

    @TempDir
    Path dir;

    private static final String YAML = """
            policy: {name: t, version: 1}
            rules:
              - {id: FMT, type: commit-message-format, severity: minor}
              - {id: AI, type: llm-judge, severity: major, params: {question: "Đúng không?"}}
            %s
            """;

    @Test
    void exceptionTrailersAskButNeverWaive() throws Exception {
        String asked;
        String fine;
        try (TestGit g = TestGit.init(dir)) {
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            asked = g.commit("An <an@x.vn>", "nhập dữ liệu\n\nProcess-Exception: FMT công cụ tự tạo message", "a.txt", "1");
            fine = g.commit("An <an@x.vn>", "feat: ok\n\nProcess-Exception: FMT phòng xa\nProcess-Exception: FMT", "a.txt", "2");
        }
        ProcessReport r = Harness.run(dir, "main", YAML.formatted(""));
        assertEquals(List.of(new ExceptionRequest("FMT", asked, "an@x.vn", "công cụ tự tạo message", ExceptionRequest.Status.PENDING),
                new ExceptionRequest("FMT", fine, "an@x.vn", "phòng xa", ExceptionRequest.Status.NOT_NEEDED)), r.exceptions(),
                "trailer thiếu lý do thì bỏ qua");
        assertEquals(1, r.findings().stream().filter(f -> !f.waived()).count(), "đề nghị không tự miễn");

        r = Harness.run(dir, "main", YAML.formatted("waivers: [{rule: FMT, commit: \"" + asked.substring(0, 10)
                + "\", reason: ok, approved_by: GV}]"));
        assertEquals(ExceptionRequest.Status.APPROVED, r.exceptions().get(0).status());
    }

    @Test
    void humanDecisionsCountEvenWhenTheAiDoesNotRun() throws Exception {
        String a;
        String b;
        String c;
        try (TestGit g = TestGit.init(dir)) {
            a = g.commit("An <an@x.vn>", "feat: a", "a.txt", "0");
            b = g.commit("An <an@x.vn>", "feat: b", "a.txt", "1");
            c = g.commit("An <an@x.vn>", "feat: c", "a.txt", "2");
        }
        List<AiDecision> decisions = AiDecision.parse(AiDecision.write(List.of(
                decision(a, "fail", true), decision(b, "fail", false), decision(c, "pass", false),
                decision("f".repeat(40), "fail", true))));
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            PolicyTimeline t = PolicyTimeline.single(PolicyLoader.load(YAML.formatted("llm: {enabled: true}")).policy());
            ProcessReport r = new ProcessChecker().withDecisions(decisions).check(facts, t, Aliases.empty(), false);
            assertEquals(List.of(a, c), r.findings().stream().map(f -> f.subject().id()).toList(),
                    "AI nói chưa đạt và người đồng ý, hoặc AI nói đạt và người không đồng ý");
            assertEquals(new ProcessReport.Tally("AI", "an@x.vn", 3, 2, 0), Harness.tally(r, "AI", "an@x.vn"));

            AiEvaluator ai = (ctx, spec, notes) -> List.of(
                    new AiReview("AI", Subject.commit(a), "an@x.vn", "2026-10-01T08:00:00Z", "fail", List.of(), "x", "m"),
                    new AiReview("AI", Subject.commit(b), "an@x.vn", "2026-10-01T08:00:00Z", "pass", List.of(), "x", "m"));
            r = new ProcessChecker(ai).withDecisions(decisions).check(facts, t, Aliases.empty(), false);
            assertEquals("GV", r.aiReviews().get(0).decision().by());
            assertEquals(null, r.aiReviews().get(1).decision(), "AI đã đổi kết luận nên quyết định cũ không gắn vào");
        }
        assertThrows(com.fasterxml.jackson.core.JsonProcessingException.class,
                () -> AiDecision.parse(AiDecision.write(List.of(decision(a, "uncertain", true)))));
    }

    private static AiDecision decision(String sha, String verdict, boolean confirmed) {
        return new AiDecision("AI", Subject.commit(sha), "an@x.vn", "2026-10-01T08:00:00Z", verdict, "lý do", confirmed, "GV", null);
    }

    @Test
    void withinLimitsEverythingToThePeriod() throws Exception {
        try (TestGit g = TestGit.init(dir)) {
            g.at("2026-10-01T08:00:00Z").commit("An <an@x.vn>", "sai một", "a.txt", "0");
            g.at("2026-10-08T08:00:00Z").commit("An <an@x.vn>", "sai hai", "a.txt", "1");
            g.at("2026-10-09T08:00:00Z").commit("An <an@x.vn>", "feat: đúng", "a.txt", "2");
        }
        try (RepoFacts facts = RepoFacts.load(dir, "main")) {
            ProcessReport r = new ProcessChecker().within(t -> t.isAfter(Instant.parse("2026-10-05T00:00:00Z"))).check(facts,
                    PolicyTimeline.single(PolicyLoader.load(YAML.formatted("")).policy()), Aliases.empty(), false);
            assertEquals(new ProcessReport.Tally("FMT", "an@x.vn", 2, 1, 0), Harness.tally(r, "FMT", "an@x.vn"));
            assertTrue(r.memberCompliance().get(0).compliance() == 0.5);
        }
    }
}
