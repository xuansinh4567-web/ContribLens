package com.contriblens.forge;

import com.contriblens.forge.ForgeData.BranchProtection;
import com.contriblens.forge.ForgeData.CheckStatus;
import com.contriblens.forge.ForgeData.Event;
import com.contriblens.forge.ForgeData.Issue;
import com.contriblens.forge.ForgeData.PrCommit;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.forge.ForgeData.ReviewComment;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Lấy pull request, review, CI, issue và cấu hình bảo vệ nhánh của một repo. */
public final class GitHubFetcher {

    private static final Set<String> EVENTS = Set.of("merged", "closed", "reopened", "head_ref_force_pushed", "connected",
            "review_requested", "ready_for_review");
    private static final Set<String> FAILED = Set.of("failure", "timed_out", "cancelled", "action_required", "startup_failure");

    private final GitHubClient client;
    private final Consumer<String> progress;

    public GitHubFetcher(GitHubClient client, Consumer<String> progress) {
        this.client = client;
        this.progress = progress == null ? s -> { } : progress;
    }

    public ForgeData fetch(RepoRef repo, List<String> protectedBranches) {
        String base = repo.path();
        List<String> notes = new ArrayList<>();
        List<JsonNode> rawPulls = client.list(base + "/pulls?state=all&sort=created&direction=asc");
        List<PullRequest> pulls = new ArrayList<>();
        int i = 0;
        for (JsonNode p : rawPulls) {
            progress.accept("pull request " + (++i) + "/" + rawPulls.size());
            pulls.add(pull(base, p));
        }
        pulls.sort(Comparator.comparingInt(PullRequest::number));

        Map<String, CheckStatus> checks = new TreeMap<>();
        for (PullRequest p : pulls) {
            if (p.merged() && p.headSha() != null && !checks.containsKey(p.headSha())) {
                checks.put(p.headSha(), checks(base, p.headSha()));
            }
        }

        progress.accept("issue");
        List<Issue> issues = new ArrayList<>();
        for (JsonNode n : client.list(base + "/issues?state=all&sort=created&direction=asc")) {
            if (n.has("pull_request")) {
                continue;
            }
            String closedBy = null;
            if ("closed".equals(text(n, "state"))) {
                closedBy = client.find(base + "/issues/" + n.get("number").asInt())
                        .map(full -> login(full.get("closed_by"))).orElse(null);
            }
            List<String> assignees = new ArrayList<>();
            if (n.has("assignees")) {
                n.get("assignees").forEach(a -> assignees.add(login(a)));
            }
            issues.add(new Issue(n.get("number").asInt(), text(n, "title"), text(n, "state"), login(n.get("user")),
                    assignees, time(n, "created_at"), time(n, "closed_at"), closedBy));
        }
        issues.sort(Comparator.comparingInt(Issue::number));

        List<BranchProtection> protection = new ArrayList<>();
        for (String b : protectedBranches) {
            try {
                JsonNode n = client.get(base + "/branches/" + b + "/protection");
                JsonNode reviews = n.path("required_pull_request_reviews");
                protection.add(new BranchProtection(b, "protected", reviews.isMissingNode() ? null
                        : reviews.path("required_approving_review_count").asInt(0)));
            } catch (ForgeException e) {
                if (e.status() == 404) {
                    protection.add(new BranchProtection(b, "unprotected", null));
                } else {
                    protection.add(new BranchProtection(b, "unknown", null));
                    notes.add("Không đọc được cấu hình bảo vệ nhánh " + b + " (cần quyền admin của repo).");
                }
            }
        }
        return new ForgeData(repo.toString(), Instant.now(), pulls, issues, checks, protection, notes);
    }

    private PullRequest pull(String base, JsonNode p) {
        int n = p.get("number").asInt();
        List<PrCommit> commits = new ArrayList<>();
        for (JsonNode c : client.list(base + "/pulls/" + n + "/commits")) {
            JsonNode a = c.path("commit").path("author");
            commits.add(new PrCommit(text(c, "sha"), login(c.get("author")), text(a, "name"), text(a, "email"),
                    time(a, "date"), c.path("commit").path("message").asText(null)));
        }
        List<Review> reviews = new ArrayList<>();
        for (JsonNode r : client.list(base + "/pulls/" + n + "/reviews")) {
            reviews.add(new Review(login(r.get("user")), text(r, "state"), time(r, "submitted_at"), text(r, "body"),
                    text(r, "commit_id")));
        }
        List<ReviewComment> comments = new ArrayList<>();
        for (JsonNode c : client.list(base + "/pulls/" + n + "/comments")) {
            comments.add(new ReviewComment(login(c.get("user")), time(c, "created_at"), text(c, "body")));
        }
        List<Event> events = new ArrayList<>();
        String mergedBy = null;
        for (JsonNode e : client.list(base + "/issues/" + n + "/timeline")) {
            String type = text(e, "event");
            if (type == null || !EVENTS.contains(type)) {
                continue;
            }
            String actor = login(e.get("actor"));
            events.add(new Event(type, actor, time(e, "created_at"), login(e.get("requested_reviewer"))));
            if (type.equals("merged")) {
                mergedBy = actor;
            }
        }
        return new PullRequest(n, text(p, "title"), text(p, "body"), text(p, "state"), p.path("draft").asBoolean(false),
                login(p.get("user")), time(p, "created_at"), time(p, "closed_at"), time(p, "merged_at"), mergedBy,
                p.path("head").path("ref").asText(null), p.path("head").path("sha").asText(null),
                p.path("base").path("ref").asText(null), text(p, "merge_commit_sha"), commits, reviews, comments, events);
    }

    /** Gộp check run (GitHub Actions…) và commit status (dịch vụ CI cũ) của một commit. */
    private CheckStatus checks(String base, String sha) {
        List<String> failing = new ArrayList<>();
        boolean pending = false;
        boolean any = false;
        Instant done = null;
        for (JsonNode r : client.list(base + "/commits/" + sha + "/check-runs")) {
            any = true;
            if (!"completed".equals(text(r, "status"))) {
                pending = true;
            } else if (FAILED.contains(text(r, "conclusion"))) {
                failing.add(text(r, "name"));
            }
            done = later(done, time(r, "completed_at"));
        }
        JsonNode status = client.find(base + "/commits/" + sha + "/status").orElse(null);
        if (status != null && status.path("statuses").size() > 0) {
            for (JsonNode s : status.get("statuses")) {
                any = true;
                String st = text(s, "state");
                if ("pending".equals(st)) {
                    pending = true;
                } else if ("failure".equals(st) || "error".equals(st)) {
                    failing.add(text(s, "context"));
                }
                done = later(done, time(s, "updated_at"));
            }
        }
        String state = !any ? "none" : !failing.isEmpty() ? "failure" : pending ? "pending" : "success";
        return new CheckStatus(sha, state, pending ? null : done, failing);
    }

    private static Instant later(Instant a, Instant b) {
        return a == null ? b : b == null ? a : a.isAfter(b) ? a : b;
    }

    private static String login(JsonNode user) {
        return user == null || user.isNull() || !user.has("login") ? null : user.get("login").asText();
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Instant time(JsonNode n, String field) {
        String s = text(n, field);
        return s == null ? null : Instant.parse(s);
    }
}
