package com.contriblens.core.filter;

/** Loại file, quyết định file được đo bằng cách nào. */
public enum FileKind {
    /** Mã Java chính: phân tích AST. */
    JAVA,
    /** Mã Java trong thư mục test: phân tích AST, tính vào chiều Kiểm thử. */
    JAVA_TEST,
    /** Mã nguồn ngôn ngữ khác (JS, TS, CSS, HTML, JSP, SQL…): đếm dòng đã chuẩn hóa, gắn nhãn "phân tích thô". */
    OTHER_CODE,
    /** Mã test ngôn ngữ khác (vd. *.test.js). */
    OTHER_TEST,
    /** Cấu hình, build (pom.xml, package.json, yml…). */
    CONFIG,
    /** Tài liệu (README, *.md, docs/). */
    DOC,
    /** Bị loại khỏi phép đo, xem {@link IgnoreReason}. */
    IGNORED;

    public boolean isCode() {
        return this == JAVA || this == JAVA_TEST || this == OTHER_CODE || this == OTHER_TEST;
    }

    public boolean isTest() {
        return this == JAVA_TEST || this == OTHER_TEST;
    }
}
