package com.contriblens.process;

import com.contriblens.process.policy.Severity;
import com.contriblens.process.policy.Waiver;

import java.util.Map;
import java.util.TreeMap;

/**
 * Một vi phạm, kèm bằng chứng để người đọc tự kiểm tra lại.
 *
 * @param at thời điểm (ISO-8601) của commit hoặc sự kiện vi phạm
 * @param evidence bằng chứng dạng khóa–giá trị, khóa được sắp xếp để báo cáo luôn giống nhau
 * @param waiver miễn trừ đã duyệt, {@code null} nếu không có
 */
public record Finding(String ruleId, String ruleType, int policyVersion, Severity severity, Subject subject,
                      String memberId, String at, Map<String, String> evidence, String message, Waiver waiver) {

    public Finding {
        evidence = java.util.Collections.unmodifiableMap(new TreeMap<>(evidence));
    }

    public boolean waived() {
        return waiver != null;
    }

    Finding withWaiver(Waiver w) {
        return new Finding(ruleId, ruleType, policyVersion, severity, subject, memberId, at, evidence, message, w);
    }
}
