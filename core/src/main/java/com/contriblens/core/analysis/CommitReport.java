package com.contriblens.core.analysis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Một commit sau khi phân tích.
 *
 * @param memberId thành viên đứng tên commit
 * @param coAuthorIds các thành viên ghi trong {@code Co-authored-by}; điểm được chia đều cho tác giả và họ
 * @param inWindow commit nằm trong khoảng thời gian được tính
 * @param contribution tổng điểm của commit (trước khi chia cho đồng tác giả)
 * @param reasons các lý do điểm bị điều chỉnh, viết cho người đọc báo cáo
 * @param refactorings các refactoring RefactoringMiner tìm thấy
 * @param aiAgents các trợ lý AI có dấu vết trong commit (tác giả, đồng tác giả, dòng "Generated with")
 */
public record CommitReport(String sha, String memberId, List<String> coAuthorIds, Instant authoredAt,
                           String subject, boolean merge, boolean inWindow, List<FileReport> files,
                           Contribution contribution, List<String> reasons, List<String> refactorings,
                           List<String> aiAgents) {

    public CommitReport {
        coAuthorIds = List.copyOf(coAuthorIds);
        refactorings = List.copyOf(refactorings);
        aiAgents = aiAgents == null ? List.of() : List.copyOf(aiAgents);
        files = List.copyOf(files);
        reasons = List.copyOf(reasons);
    }

    public String shortSha() {
        return sha.substring(0, Math.min(7, sha.length()));
    }

    public long linesChanged() {
        return files.stream().mapToLong(f -> f.linesAdded() + f.linesDeleted()).sum();
    }

    /** Các thành viên được chia điểm commit này. */
    public List<String> creditedIds() {
        List<String> ids = new ArrayList<>();
        ids.add(memberId);
        ids.addAll(coAuthorIds);
        return ids;
    }

    CommitReport voided(String reason) {
        List<String> r = new ArrayList<>(reasons);
        r.add(reason);
        return new CommitReport(sha, memberId, coAuthorIds, authoredAt, subject, merge, inWindow, files,
                Contribution.ZERO, r, refactorings, aiAgents);
    }
}
