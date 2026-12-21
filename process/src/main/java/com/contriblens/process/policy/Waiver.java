package com.contriblens.process.policy;

/**
 * Miễn trừ cho một vi phạm cụ thể. Phải có quy tắc, lý do, người duyệt và ít nhất một đối tượng (commit, nhánh,
 * pull request hoặc thành viên).
 *
 * @param commit mã commit (đủ hoặc rút gọn từ 7 ký tự)
 * @param pullRequest số pull request hoặc issue trên GitHub
 */
public record Waiver(String rule, String commit, String branch, Integer pullRequest, String member, String reason,
                     String approvedBy) {

    /** Miễn trừ áp dụng cho vi phạm này không. */
    public boolean covers(String ruleId, String sha, String branchName, Integer number, String memberId) {
        if (!rule.equals(ruleId)) {
            return false;
        }
        if (pullRequest != null && !pullRequest.equals(number)) {
            return false;
        }
        if (commit != null && (sha == null || !sha.startsWith(commit))) {
            return false;
        }
        if (branch != null && !branch.equals(branchName)) {
            return false;
        }
        return member == null || member.equalsIgnoreCase(memberId);
    }
}
