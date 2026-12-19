package com.contriblens.core.analysis;

import java.time.Instant;
import java.util.List;

/**
 * Một commit sau khi phân tích.
 *
 * @param memberId thành viên đứng tên commit
 * @param coAuthorIds các thành viên ghi trong {@code Co-authored-by}
 * @param inWindow commit nằm trong khoảng thời gian được tính
 */
public record CommitReport(String sha, String memberId, List<String> coAuthorIds, Instant authoredAt,
                           String subject, boolean merge, boolean inWindow, List<FileReport> files) {

    public String shortSha() {
        return sha.substring(0, Math.min(7, sha.length()));
    }

    public long linesChanged() {
        return files.stream().mapToLong(f -> f.linesAdded() + f.linesDeleted()).sum();
    }
}
