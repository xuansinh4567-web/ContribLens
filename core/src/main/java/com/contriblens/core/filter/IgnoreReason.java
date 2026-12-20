package com.contriblens.core.filter;

/** Lý do một file bị loại khỏi phép đo. */
public enum IgnoreReason {
    LOCK_FILE("file lock của trình quản lý thư viện"),
    DEPENDENCY("thư viện hoặc công cụ chép vào repo"),
    BUILD_OUTPUT("kết quả build"),
    IDE("file cấu hình IDE hoặc hệ điều hành"),
    MINIFIED("file đã nén (minified) hoặc source map"),
    DATA_DUMP("dump dữ liệu (SQL, JSON, CSV có dòng rất dài)"),
    GENERATED("file sinh tự động"),
    BINARY("file nhị phân"),
    USER_RULE("khớp mẫu bỏ qua do người dùng cấu hình");

    private final String label;

    IgnoreReason(String label) {
        this.label = label;
    }

    /** Mô tả tiếng Việt dùng trong báo cáo. */
    public String label() {
        return label;
    }
}
