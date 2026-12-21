package com.contriblens.process;

import com.contriblens.process.policy.Severity;

import java.util.List;

/**
 * Kết quả kiểm tra quy trình. Cùng dấu vân tay (HEAD, policy, phiên bản bộ kiểm tra) thì báo cáo giống hệt từng byte.
 */
public record ProcessReport(Fingerprint fingerprint, String branch, List<PolicyVersion> policies, List<RuleInfo> rules,
                            List<MemberInfo> members, List<Finding> findings, List<Tally> tallies, List<String> notes) {

    /** Phiên bản bộ kiểm tra quy trình; đổi khi cách phát hiện của quy tắc thay đổi. */
    public static final String ENGINE_VERSION = "0.4.0";

    public record Fingerprint(String head, String policySha256, String engineVersion) {
    }

    /**
     * @param commit commit chứa phiên bản policy, {@code null} nếu policy lấy từ file ngoài repo
     * @param from thời điểm bắt đầu hiệu lực (ISO-8601), {@code null} với phiên bản đầu
     */
    public record PolicyVersion(int version, String name, String commit, String from, String sha256) {
    }

    public record RuleInfo(String id, String type, Severity severity, String description, int policyVersion) {
    }

    public record MemberInfo(String id, String name) {
    }

    /** Số lần xét, số vi phạm (chưa miễn) và số vi phạm đã miễn của một người với một quy tắc. */
    public record Tally(String ruleId, String memberId, int opportunities, int findings, int waived) {
    }

    public ProcessReport {
        policies = List.copyOf(policies);
        rules = List.copyOf(rules);
        members = List.copyOf(members);
        findings = List.copyOf(findings);
        tallies = List.copyOf(tallies);
        notes = List.copyOf(notes);
    }
}
