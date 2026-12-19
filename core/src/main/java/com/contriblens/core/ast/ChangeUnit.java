package com.contriblens.core.ast;

/**
 * Một câu lệnh hoặc khai báo bị thêm, xóa hoặc sửa.
 *
 * @param nodeType loại nút AST (vd. {@code IfStatement}, {@code MethodDeclaration})
 * @param owner nơi chứa thay đổi, dạng {@code Class.method} hoặc {@code Class}
 */
public record ChangeUnit(UnitKind kind, String nodeType, String owner) {
}
