package com.contriblens.forge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubClientTest {

    @TempDir
    Path tmp;

    static final class FakeClock implements GitHubClient.Clock {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        final List<Duration> slept = new ArrayList<>();

        public Instant now() {
            return now;
        }

        public void sleep(Duration d) {
            slept.add(d);
            now = now.plus(d);
        }
    }

    private GitHubClient client(FakeGitHub gh, boolean offline, FakeClock clock) {
        GitHubClient.Options o = GitHubClient.Options.defaults("tok-secret", tmp.resolve("cache"))
                .baseUrl(gh.base()).offline(offline);
        return new GitHubClient(o, clock);
    }

    @Test
    void pagesAreFollowedAndCachedWithEtags() throws Exception {
        try (FakeGitHub gh = new FakeGitHub()) {
            gh.json("/repos/o/r/pulls?state=all&per_page=100", "[{\"number\":1},{\"number\":2}]",
                    "ETag", "\"p1\"", "Link", "<{base}/repos/o/r/pulls?state=all&per_page=100&page=2>; rel=\"next\"");
            gh.json("/repos/o/r/pulls?state=all&per_page=100&page=2", "[{\"number\":3}]", "ETag", "\"p2\"");
            FakeClock clock = new FakeClock();
            assertEquals(3, client(gh, false, clock).list("/repos/o/r/pulls?state=all").size());
            assertEquals("Bearer tok-secret", gh.authorizations.get(0));

            GitHubClient again = client(gh, false, clock);
            assertEquals(3, again.list("/repos/o/r/pulls?state=all").size());
            assertEquals(new GitHubClient.Stats(2, 2, 0), again.stats(), "lần hai GitHub trả 304 cho cả hai trang");

            GitHubClient offline = client(gh, true, clock);
            int before = gh.seen.size();
            assertEquals(3, offline.list("/repos/o/r/pulls?state=all").size());
            assertEquals(before, gh.seen.size(), "ngoại tuyến không gọi mạng");
            ForgeException e = assertThrows(ForgeException.class, () -> offline.get("/repos/o/r/issues/9"));
            assertTrue(e.getMessage().contains("/repos/o/r/issues/9"));
        }
    }

    @Test
    void waitsForTheRateLimitToReset() throws Exception {
        try (FakeGitHub gh = new FakeGitHub()) {
            FakeClock clock = new FakeClock();
            long reset = clock.now.plusSeconds(30).getEpochSecond();
            gh.json("/repos/o/r", "{\"id\":1}", "X-RateLimit-Remaining", "2", "X-RateLimit-Reset", String.valueOf(reset));
            gh.json("/repos/o/next", "{}");
            GitHubClient c = client(gh, false, clock);
            c.get("/repos/o/r");
            assertEquals(List.of(), clock.slept, "đã có dữ liệu thì không chờ vô ích");
            c.get("/repos/o/next");
            assertEquals(List.of(Duration.ofSeconds(31)), clock.slept);

            gh.status("/repos/o/x", 403, "{\"message\":\"API rate limit exceeded\"}", "X-RateLimit-Remaining", "0",
                    "X-RateLimit-Reset", String.valueOf(clock.now.plusSeconds(3600).getEpochSecond()));
            ForgeException e = assertThrows(ForgeException.class, () -> client(gh, false, clock).get("/repos/o/x"));
            assertTrue(e.getMessage().contains("Hết hạn mức"), e.getMessage());
        }
    }

    @Test
    void aFullPageWithoutANextLinkIsFollowedByAProbe() throws Exception {
        try (FakeGitHub gh = new FakeGitHub()) {
            String full = "[" + String.join(",", java.util.Collections.nCopies(100, "{}")) + "]";
            gh.json("/repos/o/r/issues?per_page=100", full, "ETag", "\"a\"");
            gh.json("/repos/o/r/issues?per_page=100&page=2", "[]");
            assertEquals(100, client(gh, false, new FakeClock()).list("/repos/o/r/issues").size());
            // Mục thứ 101 xuất hiện: trang 1 không đổi nên GitHub trả 304, bản trong cache không có link sang trang 2.
            gh.json("/repos/o/r/issues?per_page=100&page=2", "[{}]");
            assertEquals(101, client(gh, false, new FakeClock()).list("/repos/o/r/issues").size());
        }
    }

    @Test
    void aRepeatedSecondaryLimitIsNotMistakenForAMissingPermission() throws Exception {
        try (FakeGitHub gh = new FakeGitHub()) {
            FakeClock clock = new FakeClock();
            gh.status("/repos/o/r", 403, "{\"message\":\"You have exceeded a secondary rate limit\"}", "Retry-After", "20");
            ForgeException e = assertThrows(ForgeException.class, () -> client(gh, false, clock).get("/repos/o/r"));
            assertEquals(429, e.status());
            assertEquals(List.of(Duration.ofSeconds(21)), clock.slept);
        }
    }

    @Test
    void redirectsAreOnlyFollowedOnTheSameServer() throws Exception {
        try (FakeGitHub gh = new FakeGitHub(); FakeGitHub other = new FakeGitHub()) {
            gh.status("/repos/o/old", 301, "", "Location", "{base}/repositories/1");
            gh.json("/repositories/1", "{\"id\":1}");
            assertEquals(1, client(gh, false, new FakeClock()).get("/repos/o/old").get("id").asInt());

            other.json("/steal", "{}");
            gh.status("/repos/o/evil", 302, "", "Location", other.base() + "/steal");
            assertThrows(ForgeException.class, () -> client(gh, false, new FakeClock()).get("/repos/o/evil"));
            assertEquals(List.of(), other.seen, "token không được gửi sang máy chủ khác");
        }
    }

    @Test
    void errorsExplainWithoutLeakingTheToken() throws Exception {
        try (FakeGitHub gh = new FakeGitHub()) {
            gh.status("/repos/o/private", 401, "{\"message\":\"Bad credentials\"}");
            ForgeException e = assertThrows(ForgeException.class, () -> client(gh, false, new FakeClock()).get("/repos/o/private"));
            assertEquals(401, e.status());
            assertTrue(e.getMessage().contains("Bad credentials") && e.getMessage().contains("token sai"));
            assertFalse(e.getMessage().contains("tok-secret"));
            assertTrue(client(gh, false, new FakeClock()).find("/repos/o/missing").isEmpty());
        }
    }

    @Test
    void parsesRemoteUrls() {
        assertEquals(new RepoRef("nhom", "do-an"), RepoRef.parse("git@github.com:nhom/do-an.git").orElseThrow());
        assertEquals(new RepoRef("nhom", "do-an"), RepoRef.parse("https://github.com/nhom/do-an").orElseThrow());
        assertEquals(new RepoRef("nhom", "do-an"), RepoRef.parse("nhom/do-an").orElseThrow());
        assertTrue(RepoRef.parse("https://gitlab.com/nhom/do-an").isEmpty());
    }
}
