package com.contriblens.process;

import com.contriblens.process.policy.Severity;

import java.util.List;

/**
 * Kết quả kiểm tra quy trình. Cùng dấu vân tay (HEAD, policy, dữ liệu GitHub, phiên bản bộ kiểm tra) thì báo cáo giống
 * hệt từng byte.
 *
 * @param aiReviews đánh giá của AI, chờ người xác nhận; rỗng khi không bật AI
 * @param exceptions đề nghị miễn trừ ghi trong commit message
 * @param manualChecks quy ước người xem phải tự kiểm tra, từ phiên bản policy mới nhất
 * @param collaboration phần phối hợp của từng người đếm từ GitHub; rỗng khi không có dữ liệu GitHub
 */
public record ProcessReport(Fingerprint fingerprint, String branch, List<PolicyVersion> policies, List<RuleInfo> rules,
                            List<MemberInfo> members, List<Finding> findings, List<Tally> tallies,
                            List<RuleCompliance> ruleCompliance, List<MemberCompliance> memberCompliance,
                            List<Collaboration> collaboration, List<AiReview> aiReviews,
                            List<ExceptionRequest> exceptions, List<String> manualChecks,
                            List<String> notes) {

    /** Phiên bản bộ kiểm tra quy trình; đổi khi cách phát hiện của quy tắc thay đổi. */
    public static final String ENGINE_VERSION = "0.7.0";

    /** @param forgeSha256 SHA-256 của dữ liệu GitHub đã dùng, {@code null} nếu không dùng */
    public record Fingerprint(String head, String policySha256, String forgeSha256, String engineVersion) {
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

    /**
     * Số lần xét, số vi phạm (chưa miễn) và số vi phạm đã miễn của một người với một quy tắc.
     *
     * @param compliance {@code 1 − findings / opportunities}; vi phạm đã miễn không tính; {@code null} khi chưa được xét
     */
    public record Tally(String ruleId, String memberId, int opportunities, int findings, int waived, Double compliance) {

        public Tally(String ruleId, String memberId, int opportunities, int findings, int waived) {
            this(ruleId, memberId, opportunities, findings, waived, Compliance.rate(findings, opportunities));
        }
    }

    /** Một quy tắc trên cả nhóm. */
    public record RuleCompliance(String ruleId, Severity severity, int opportunities, int findings, int waived,
                                 Double compliance) {
    }

    /**
     * Tóm tắt một người, chỉ để tham khảo: bảng theo quy tắc mới là kết quả chính.
     *
     * @param compliance {@code 1 − Σ(trọng số × vi phạm) / Σ(trọng số × lần xét)} trên các quy tắc người đó được xét;
     *                   trọng số theo mức độ (info 0, minor 1, major 3, critical 5); {@code null} nếu chỉ có quy tắc info
     * @param critical số vi phạm mức critical chưa miễn, luôn hiện đầu báo cáo dù tỉ lệ cao
     */
    public record MemberCompliance(String memberId, int opportunities, int findings, int waived, Double compliance,
                                   int critical) {
    }

    /** Thêm ghi chú lên đầu, vd. phiên bản policy bị bỏ qua khi đọc lịch sử. */
    public ProcessReport withNotes(List<String> extra) {
        List<String> all = new java.util.ArrayList<>(extra);
        all.addAll(notes);
        return new ProcessReport(fingerprint, branch, policies, rules, members, findings, tallies, ruleCompliance,
                memberCompliance, collaboration, aiReviews, exceptions, manualChecks, all);
    }

    public ProcessReport {
        policies = List.copyOf(policies);
        rules = List.copyOf(rules);
        members = List.copyOf(members);
        findings = List.copyOf(findings);
        tallies = List.copyOf(tallies);
        ruleCompliance = List.copyOf(ruleCompliance);
        memberCompliance = List.copyOf(memberCompliance);
        collaboration = List.copyOf(collaboration);
        aiReviews = List.copyOf(aiReviews);
        exceptions = List.copyOf(exceptions);
        manualChecks = List.copyOf(manualChecks);
        notes = List.copyOf(notes);
    }
}
