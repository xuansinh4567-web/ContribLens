package com.contriblens.core.ast;

/**
 * Một câu lệnh hoặc khai báo bị thêm, xóa hoặc sửa.
 *
 * @param nodeType loại nút AST (vd. {@code IfStatement}, {@code MethodDeclaration})
 * @param owner nơi chứa thay đổi, dạng {@code Class.method} hoặc {@code Class}
 * @param deleted câu lệnh hoặc khai báo chỉ có ở bản cũ: bị xóa mà không có gì ghép được ở bản mới
 */
public record ChangeUnit(UnitKind kind, String nodeType, String owner, boolean deleted) {

    public ChangeUnit(UnitKind kind, String nodeType, String owner) {
        this(kind, nodeType, owner, false);
    }
}
