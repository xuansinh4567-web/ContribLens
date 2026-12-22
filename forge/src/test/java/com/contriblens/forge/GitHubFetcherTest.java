package com.contriblens.forge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubFetcherTest {

    @TempDir
    Path tmp;

    static FakeGitHub fixture(FakeGitHub gh) {
        String r = "/repos/nhom/do-an";
        gh.json(r + "/pulls?state=all&sort=created&direction=asc&per_page=100", """
                [{"number": 2, "title": "Booking", "body": "Closes #5", "state": "closed", "draft": false,
                  "user": {"login": "binh"}, "created_at": "2026-10-01T08:00:00Z", "closed_at": "2026-10-01T09:00:00Z",
                  "merged_at": "2026-10-01T09:00:00Z", "head": {"ref": "feature/booking", "sha": "h2"},
                  "base": {"ref": "main"}, "merge_commit_sha": "m2"},
                 {"number": 1, "title": "WIP", "body": null, "state": "open", "draft": true, "user": {"login": "an"},
                  "created_at": "2026-09-30T08:00:00Z", "closed_at": null, "merged_at": null,
                  "head": {"ref": "feature/x", "sha": "h1"}, "base": {"ref": "main"}, "merge_commit_sha": null}]
                """);
        gh.json(r + "/pulls/2/commits?per_page=100", """
                [{"sha": "c1", "author": {"login": "binh"}, "commit": {"author": {"name": "Binh", "email": "binh@x.vn",
                  "date": "2026-10-01T07:00:00Z"}, "message": "feat: booking"}},
                 {"sha": "c2", "author": null, "commit": {"author": {"name": "Binh Laptop", "email": "binh@laptop",
                  "date": "2026-10-01T07:30:00Z"}, "message": "fix: booking"}}]
                """);
        gh.json(r + "/pulls/2/reviews?per_page=100", """
                [{"user": {"login": "an"}, "state": "APPROVED", "submitted_at": "2026-10-01T08:05:00Z", "body": "",
                  "commit_id": "c2"}]
                """);
        gh.json(r + "/pulls/2/comments?per_page=100", "[]");
        gh.json(r + "/issues/2/timeline?per_page=100", """
                [{"event": "review_requested", "actor": {"login": "binh"}, "created_at": "2026-10-01T08:01:00Z",
                  "requested_reviewer": {"login": "an"}},
                 {"event": "committed", "sha": "c1"},
                 {"event": "head_ref_force_pushed", "actor": {"login": "binh"}, "created_at": "2026-10-01T08:30:00Z"},
                 {"event": "merged", "actor": {"login": "an"}, "created_at": "2026-10-01T09:00:00Z"}]
                """);
        gh.json(r + "/pulls/1/commits?per_page=100", "[]");
        gh.json(r + "/pulls/1/reviews?per_page=100", "[]");
        gh.json(r + "/pulls/1/comments?per_page=100", "[]");
        gh.json(r + "/issues/1/timeline?per_page=100", "[]");
        gh.json(r + "/commits/h2/check-runs?per_page=100", """
                {"total_count": 2, "check_runs": [
                  {"name": "build", "status": "completed", "conclusion": "failure", "completed_at": "2026-10-01T08:50:00Z"},
                  {"name": "lint", "status": "completed", "conclusion": "success", "completed_at": "2026-10-01T08:40:00Z"}]}
                """);
        gh.json(r + "/commits/h2/status", "{\"state\": \"pending\", \"statuses\": []}");
        gh.json(r + "/issues?state=all&sort=created&direction=asc&per_page=100", """
                [{"number": 5, "title": "Đặt sân", "state": "closed", "user": {"login": "an"}, "assignees": [],
                  "created_at": "2026-09-01T00:00:00Z", "closed_at": "2026-10-01T09:00:00Z"},
                 {"number": 2, "title": "Booking", "pull_request": {}, "state": "closed"}]
                """);
        gh.json(r + "/issues/5", "{\"number\": 5, \"closed_by\": {\"login\": \"binh\"}}");
        gh.json(r, "{\"default_branch\": \"develop\"}");
        gh.json(r + "/branches/main", "{\"name\": \"main\", \"protected\": true}");
        gh.json(r + "/branches/develop", "{\"name\": \"develop\", \"protected\": false}");
        return gh;
    }

    @Test
    void fetchesPullRequestsReviewsChecksAndIssues() throws Exception {
        try (FakeGitHub gh = fixture(new FakeGitHub())) {
            GitHubClient client = new GitHubClient(GitHubClient.Options.defaults(null, tmp.resolve("cache")).baseUrl(gh.base()));
            ForgeData d = new GitHubFetcher(client, null).fetch(new RepoRef("nhom", "do-an"));

            assertEquals(List.of(1, 2), d.pulls().stream().map(ForgeData.PullRequest::number).toList());
            ForgeData.PullRequest p = d.pullMergedAs("m2").orElseThrow();
            assertEquals("an", p.mergedBy());
            assertEquals(List.of("review_requested", "head_ref_force_pushed", "merged"),
                    p.events().stream().map(ForgeData.Event::type).toList());
            assertEquals("an", p.events().get(0).subject());
            assertNull(p.commits().get(1).authorLogin());
            assertEquals("APPROVED", p.reviews().get(0).state());
            assertEquals("failure", d.checks().get("h2").state());
            assertEquals(List.of("build"), d.checks().get("h2").failing());
            assertEquals(1, d.issues().size(), "pull request không tính là issue");
            assertEquals("binh", d.issues().get(0).closedBy());
            assertEquals(List.of(new ForgeData.BranchProtection("develop", "unprotected", null),
                    new ForgeData.BranchProtection("main", "protected", null)), d.protection(),
                    "không phải admin thì GitHub trả 404: vẫn là nhánh được bảo vệ, chỉ không biết số lượt duyệt");

            Path snap = tmp.resolve(Snapshot.FILE);
            Snapshot.write(d, snap);
            assertEquals(d, Snapshot.read(snap));
            assertEquals(Snapshot.sha256(d), Snapshot.sha256(Snapshot.read(snap)));
        }
    }

    @Test
    void aTokenWithoutAccessToChecksStillGetsTheRestAndWorksOffline() throws Exception {
        try (FakeGitHub gh = fixture(new FakeGitHub())) {
            gh.status("/repos/nhom/do-an/commits/h2/check-runs?per_page=100", 403,
                    "{\"message\": \"Resource not accessible by personal access token\"}");
            GitHubClient.Options o = GitHubClient.Options.defaults("t", tmp.resolve("cache")).baseUrl(gh.base());
            ForgeData d = new GitHubFetcher(new GitHubClient(o), null).fetch(new RepoRef("nhom", "do-an"));
            assertEquals("none", d.checks().get("h2").state(), "không đọc được thì không kết luận CI xanh hay đỏ");
            assertTrue(d.notes().get(0).contains("không có quyền đọc kết quả CI"), d.notes().toString());

            int seen = gh.seen.size();
            ForgeData again = new GitHubFetcher(new GitHubClient(o.offline(true)), null).fetch(new RepoRef("nhom", "do-an"));
            assertEquals(seen, gh.seen.size());
            assertEquals(List.of(d.pulls(), d.issues(), d.checks(), d.protection(), d.notes()),
                    List.of(again.pulls(), again.issues(), again.checks(), again.protection(), again.notes()));
        }
    }
}
