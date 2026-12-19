package com.contriblens.core.git;

/**
 * Một file thay đổi trong một commit.
 *
 * @param oldBlob id nội dung trước khi đổi, {@code null} nếu file mới thêm
 * @param newBlob id nội dung sau khi đổi, {@code null} nếu file bị xóa
 * @param linesAdded số dòng thêm (0 nếu file nhị phân)
 * @param linesDeleted số dòng xóa (0 nếu file nhị phân)
 */
public record FileChange(Type type, String oldPath, String newPath, String oldBlob, String newBlob,
                         int linesAdded, int linesDeleted, boolean binary) {

    public enum Type { ADD, MODIFY, DELETE, RENAME, COPY }

    /** Đường dẫn hiện hành: đường dẫn mới, hoặc đường dẫn cũ nếu file bị xóa. */
    public String path() {
        return type == Type.DELETE ? oldPath : newPath;
    }

    public int linesChanged() {
        return linesAdded + linesDeleted;
    }
}
