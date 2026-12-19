package com.contriblens.core.git;

import java.time.Instant;
import java.util.List;

/**
 * Một commit cùng danh sách file thay đổi so với commit cha đầu tiên.
 * Merge commit không được diff: {@link #changes()} rỗng.
 */
public record CommitInfo(String sha, Person author, Instant authoredAt, List<String> parents,
                         String message, List<FileChange> changes) {

    public CommitInfo {
        parents = List.copyOf(parents);
        changes = List.copyOf(changes);
    }

    public boolean isMerge() {
        return parents.size() > 1;
    }

    public String shortSha() {
        return sha.substring(0, Math.min(7, sha.length()));
    }

    /** Dòng đầu tiên của commit message. */
    public String subject() {
        int nl = message.indexOf('\n');
        return (nl < 0 ? message : message.substring(0, nl)).trim();
    }
}
