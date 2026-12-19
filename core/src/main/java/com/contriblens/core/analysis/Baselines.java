package com.contriblens.core.analysis;

/**
 * Các cách đo "ngây thơ" để đối chứng, không lọc gì.
 *
 * @param commits số commit (không tính merge) đứng tên tác giả
 * @param linesChanged tổng số dòng thêm và xóa trên mọi file, như {@code git log --numstat}
 * @param blameLines số dòng ở HEAD mà {@code git blame} gán cho người này, trên mọi file văn bản (kiểu RepoSense)
 */
public record Baselines(long commits, long linesChanged, long blameLines) {
}
