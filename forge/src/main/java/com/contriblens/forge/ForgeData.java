package com.contriblens.forge;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Dữ liệu GitHub dùng cho một lần chạy. Được ghi thành bản chụp cạnh báo cáo để người khác đối chứng mà không cần gọi
 * lại API.
 *
 * @param checks trạng thái CI theo commit (head của các pull request)
 * @param notes giới hạn gặp khi lấy dữ liệu, vd. không đọc được cấu hình bảo vệ nhánh
 */
public record ForgeData(String repo, Instant fetchedAt, List<PullRequest> pulls, List<Issue> issues,
                        Map<String, CheckStatus> checks, List<BranchProtection> protection, List<String> notes) {

    public ForgeData {
        pulls = List.copyOf(pulls);
        issues = List.copyOf(issues);
        checks = Map.copyOf(checks);
        protection = List.copyOf(protection);
        notes = List.copyOf(notes);
    }

    /** Một commit trong pull request, với tài khoản GitHub GitHub gán cho tác giả (nếu email khớp tài khoản). */
    public record PrCommit(String sha, String authorLogin, String authorName, String authorEmail, Instant authoredAt,
                           String message) {
    }

    /** @param state {@code APPROVED}, {@code CHANGES_REQUESTED}, {@code COMMENTED}, {@code DISMISSED} */
    public record Review(String author, String state, Instant submittedAt, String body, String commitSha) {
    }

    public record ReviewComment(String author, Instant createdAt, String body) {
    }

    /**
     * Sự kiện trên dòng thời gian của pull request.
     *
     * @param type {@code merged}, {@code closed}, {@code reopened}, {@code head_ref_force_pushed},
     *             {@code review_requested}, {@code ready_for_review}, {@code connected} (liên kết issue trên GitHub)
     * @param subject người được yêu cầu review với {@code review_requested}
     */
    public record Event(String type, String actor, Instant at, String subject) {
    }

    /**
     * @param state {@code open} hoặc {@code closed}
     * @param mergedBy người bấm merge (từ sự kiện {@code merged})
     */
    public record PullRequest(int number, String title, String body, String state, boolean draft, String author,
                              Instant createdAt, Instant closedAt, Instant mergedAt, String mergedBy, String headRef,
                              String headSha, String baseRef, String mergeCommitSha, List<PrCommit> commits,
                              List<Review> reviews, List<ReviewComment> comments, List<Event> events) {

        public PullRequest {
            commits = List.copyOf(commits);
            reviews = List.copyOf(reviews);
            comments = List.copyOf(comments);
            events = List.copyOf(events);
        }

        public boolean merged() {
            return mergedAt != null;
        }
    }

    /** @param closedBy người đóng issue, {@code null} nếu không biết */
    public record Issue(int number, String title, String state, String author, List<String> assignees,
                        Instant createdAt, Instant closedAt, String closedBy) {

        public Issue {
            assignees = List.copyOf(assignees);
        }
    }

    /**
     * Trạng thái CI gộp của một commit.
     *
     * @param state {@code success}, {@code failure}, {@code pending} hoặc {@code none} (không có check nào)
     * @param completedAt lúc check cuối cùng xong, {@code null} nếu còn chạy hoặc không có
     * @param failing tên các check thất bại
     */
    public record CheckStatus(String sha, String state, Instant completedAt, List<String> failing) {

        public CheckStatus {
            failing = List.copyOf(failing);
        }
    }

    /**
     * @param status {@code protected} hoặc {@code unprotected}
     * @param requiredApprovals số lượt duyệt bắt buộc, {@code null} khi không có quyền admin để đọc
     */
    public record BranchProtection(String branch, String status, Integer requiredApprovals) {
    }

    /** Pull request đã merge có commit merge (hoặc squash) là {@code sha}. */
    public Optional<PullRequest> pullMergedAs(String sha) {
        return pulls.stream().filter(p -> p.merged() && sha.equals(p.mergeCommitSha())).findFirst();
    }
}
