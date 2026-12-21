package com.contriblens.process.policy;

import java.util.List;

/**
 * Một loại quy tắc trong danh mục.
 *
 * @param subject đối tượng mỗi lần xét: commit, nhánh hay thành viên
 * @param description mô tả ngắn tiếng Việt cho báo cáo
 */
public record RuleType(String type, Subject subject, String description, List<ParamSpec> params) {

    /** Đối tượng của một lần xét (opportunity). */
    public enum Subject {
        COMMIT, BRANCH, MEMBER
    }

    public RuleType {
        params = List.copyOf(params);
    }
}
