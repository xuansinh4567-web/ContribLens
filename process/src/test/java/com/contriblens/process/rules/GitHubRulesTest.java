package com.contriblens.process.rules;

import com.contriblens.forge.ForgeData;
import com.contriblens.forge.ForgeData.CheckStatus;
import com.contriblens.forge.ForgeData.Event;
import com.contriblens.forge.ForgeData.Issue;
import com.contriblens.forge.ForgeData.PrCommit;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.forge.ForgeData.ReviewComment;
import com.contriblens.process.Collaboration;
import com.contriblens.process.Finding;
import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubRulesTest {

    @TempDir
    Path tmp;

    private static final String POLICY = """
            policy: {name: t, version: 1}
            rules:
              - {id: PR, type: pr-required, severity: major}
              - {id: AP, type: pr-approval, severity: major}
              - {id: SM, type: self-merge}
              - {id: SZ, type: pr-size, params: {max_meaningful_lines: 250}}
              - {id: DE, type: pr-description}
              - {id: LI, type: pr-links-issue}
              - {id: RS, type: rubber-stamp-review}
              - {id: RED, type: merge-on-red, severity: major}
              - {id: LAT, type: review-latency}
              - {id: LIFE, type: pr-lifetime}
              - {id: FP, type: force-push-after-review}
              - {id: IA, type: issue-assigned}
            """;

    static Instant t(String s) {
        return Instant.parse(s);
    }

    static String lines(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append("int value").append(i).append(" = ").append(i).append(";\n");
        }
        return b.toString();
    }

    @Test
    void pullRequestReviewCiAndIssueRules() throws Exception {
        Path dir = tmp.resolve("r");
        String cart;
        String cartMerge;
        String squash;
        String cuong;
        try (TestGit g = TestGit.init(dir)) {
            g.at("2026-09-01T08:00:00Z");
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.commit("An <an@x.vn>", "fix: hotfix on main", "a.txt", "1");
            g.branch("feature/cart");
            cart = g.at("2026-10-01T07:00:00Z").commit("Binh <binh@x.vn>", "feat: cart", "src/Cart.java", lines(300));
            g.checkout("main");
            cartMerge = g.at("2026-10-01T09:00:00Z").merge("An <an@x.vn>", "feature/cart",
                    "Merge pull request #2 from team/feature/cart");
            squash = g.at("2026-10-02T09:00:00Z").commit("Binh <binh@x.vn>", "feat: checkout (#3)", "src/Pay.java", "x");
            g.branch("feature/x");
            cuong = g.at("2026-10-03T09:00:00Z").commit("Cuong <cuong@x.vn>", "feat: report", "src/R.java", "r");
            g.checkout("main");
            g.at("2026-10-03T10:00:00Z").merge("Cuong <cuong@x.vn>", "feature/x", "Merge branch 'feature/x'");
        }

        PullRequest cartPr = new PullRequest(2, "Giỏ hàng", "Closes #5", "closed", false, "binh",
                t("2026-10-01T08:00:00Z"), t("2026-10-01T09:00:00Z"), t("2026-10-01T09:00:00Z"), "an", "feature/cart",
                cart, "main", cartMerge,
                List.of(new PrCommit(cart, "binh", "Binh", "binh@x.vn", t("2026-10-01T07:00:00Z"), "feat: cart")),
                List.of(new Review("an", "APPROVED", t("2026-10-01T08:02:00Z"), "", cart)), List.of(),
                List.of(new Event("review_requested", "binh", t("2026-10-01T08:01:00Z"), "an"),
                        new Event("merged", "an", t("2026-10-01T09:00:00Z"), null)));
        PullRequest checkoutPr = new PullRequest(3, "Thanh toán",
                "<!-- Mô tả thay đổi -->\nThêm trang thanh toán bằng thẻ, kiểm tra số dư trước khi trừ tiền.", "closed",
                false, "binh", t("2026-09-01T09:00:00Z"), t("2026-10-02T09:00:00Z"), t("2026-10-02T09:00:00Z"), "binh",
                "feature/pay", "h3", "main", squash, List.of(), List.of(), List.of(),
                List.of(new Event("merged", "binh", t("2026-10-02T09:00:00Z"), null)));
        PullRequest reportPr = new PullRequest(4, "Báo cáo", "## Mô tả\n- [ ] Đã viết test\n", "open", false, "cuong",
                t("2026-10-01T00:00:00Z"), null, null, null, "feature/x", cuong, "main", null,
                List.of(new PrCommit(cuong, "cuong", "Cuong", "cuong@x.vn", t("2026-10-03T09:00:00Z"), "feat: report")),
                List.of(), List.of(),
                List.of(new Event("review_requested", "cuong", t("2026-10-01T01:00:00Z"), "an")));
        PullRequest forcePr = new PullRequest(5, "Sửa giỏ hàng", "Sửa lỗi tính tổng tiền khi giỏ hàng trống, fixes #7",
                "closed", false, "binh", t("2026-10-04T08:00:00Z"), t("2026-10-04T12:00:00Z"), null, null, "fix/cart",
                "h5", "main", null, List.of(),
                List.of(new Review("an", "COMMENTED", t("2026-10-04T09:00:00Z"), "Đổi tên hàm thành calculateTotal nhé", "h4"),
                        new Review("teacher", "COMMENTED", t("2026-10-04T09:30:00Z"), "ok", "h4")),
                List.of(new ReviewComment("an", t("2026-10-04T09:00:00Z"), "tên hàm")),
                List.of(new Event("head_ref_force_pushed", "binh", t("2026-10-04T10:00:00Z"), null)));
        ForgeData forge = new ForgeData("team/r", t("2026-10-10T00:00:00Z"),
                List.of(cartPr, checkoutPr, reportPr, forcePr),
                List.of(new Issue(5, "Giỏ hàng", "closed", "an", List.of(), t("2026-09-01T00:00:00Z"),
                                t("2026-10-01T09:00:00Z"), "an"),
                        new Issue(6, "Thanh toán", "closed", "an", List.of("binh"), t("2026-09-01T00:00:00Z"),
                                t("2026-10-02T09:00:00Z"), "binh")),
                Map.of(cart, new CheckStatus(cart, "failure", t("2026-10-01T08:50:00Z"), List.of("build"))),
                List.of(), List.of());

        ProcessReport r = Harness.run(dir, "main", POLICY, null, forge);

        assertEquals(List.of("fix: hotfix on main", "Merge branch 'feature/x'"), Harness.evidence(r, "PR", "subject"));
        assertEquals(List.of("cuong@x.vn"), members(r, "PR").subList(1, 2));
        assertEquals(List.of("#3"), Harness.evidence(r, "AP", "pullRequest"));
        assertEquals(List.of("binh@x.vn"), members(r, "AP"), "tự merge: người merge chịu");
        assertEquals(1, Harness.tally(r, "AP", "an@x.vn").opportunities(), "An merge #2 với 1 lượt duyệt");
        assertEquals(List.of("#3"), Harness.evidence(r, "SM", "pullRequest"));
        assertEquals(List.of("#2"), Harness.evidence(r, "SZ", "pullRequest"));
        assertEquals(List.of("300"), Harness.evidence(r, "SZ", "lines"));
        assertEquals(List.of("#2", "#4"), sorted(Harness.evidence(r, "DE", "pullRequest")));
        assertEquals(List.of("#3", "#4"), sorted(Harness.evidence(r, "LI", "pullRequest")));
        assertEquals(List.of("an@x.vn"), members(r, "RS"));
        assertEquals(List.of("2"), Harness.evidence(r, "RS", "minutes"));
        assertEquals(List.of("an@x.vn"), members(r, "RED"));
        assertEquals(List.of("build"), Harness.evidence(r, "RED", "failing"));
        assertEquals(List.of("an@x.vn"), members(r, "LAT"));
        assertEquals(List.of("#3", "#4"), sorted(Harness.evidence(r, "LIFE", "pullRequest")));
        assertEquals(List.of("binh@x.vn"), members(r, "FP"));
        assertEquals(List.of("#5"), Harness.evidence(r, "IA", "issue"));
        assertEquals(List.of("an@x.vn"), members(r, "IA"));
        assertTrue(r.notes().stream().anyMatch(n -> n.contains("teacher")), r.notes().toString());

        assertEquals(List.of(
                new Collaboration("an@x.vn", 0, 0, 2, 1, 0, 0),
                new Collaboration("binh@x.vn", 3, 2, 0, 0, 0, 1),
                new Collaboration("cuong@x.vn", 1, 0, 0, 0, 0, 0)), r.collaboration(),
                "#2 chỉ bấm duyệt; #5 đóng nhờ #2; #7 không có trong danh sách issue đã đóng");
    }

    @Test
    void gitHubRulesAreSkippedWithANoteWithoutGitHubData() throws Exception {
        Path dir = tmp.resolve("s");
        try (TestGit g = TestGit.init(dir)) {
            g.commit("An <an@x.vn>", "chore: init", "a.txt", "0");
            g.commit("An <an@x.vn>", "feat: x", "a.txt", "1");
        }
        ProcessReport r = Harness.run(dir, "main", POLICY, null, null);
        assertTrue(r.findings().isEmpty());
        assertTrue(r.notes().get(0).startsWith("Cần dữ liệu GitHub"), r.notes().toString());
    }

    static List<String> members(ProcessReport r, String ruleId) {
        return r.findings().stream().filter(f -> f.ruleId().equals(ruleId)).map(Finding::memberId).toList();
    }

    static List<String> sorted(List<String> l) {
        return l.stream().sorted().toList();
    }
}
