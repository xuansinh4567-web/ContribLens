package com.contriblens.process.policy;

import java.util.List;

/**
 * Một loại quy tắc trong danh mục.
 *
 * @param subject đối tượng mỗi lần xét: commit, nhánh hay thành viên
 * @param description mô tả ngắn tiếng Việt cho báo cáo
 * @param github cần dữ liệu GitHub (pull request, review, CI, issue); không có thì quy tắc bị bỏ qua kèm ghi chú
 * @param ai do AI đánh giá: chỉ chạy khi policy bật {@code llm.enabled} và người chạy cho phép
 */
public record RuleType(String type, Subject subject, String description, List<ParamSpec> params, boolean github,
                       boolean ai) {

    /** Đối tượng của một lần xét (opportunity). */
    public enum Subject {
        COMMIT, BRANCH, MEMBER, PULL_REQUEST, ISSUE
    }

    public RuleType {
        params = List.copyOf(params);
    }
}
