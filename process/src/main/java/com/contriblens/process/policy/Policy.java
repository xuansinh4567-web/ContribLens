package com.contriblens.process.policy;

import java.time.Instant;
import java.util.List;

/**
 * Bộ quy tắc của một nhóm, đọc từ {@code .contriblens.yml}.
 *
 * @param effectiveFrom commit trước thời điểm này không bị xét; {@code null} là xét mọi commit
 * @param source văn bản gốc viết bằng lời, nếu có
 * @param sourceSha256 SHA-256 của văn bản gốc lúc quy tắc được duyệt
 * @param protectedBranches nhánh được bảo vệ, vd. {@code main}
 * @param ignoreAuthors tên hoặc email không bị xét (bot)
 * @param manualChecks quy ước mà máy không kiểm tra được (vd. "họp nhóm mỗi tuần"), in ra để người xem tự kiểm tra
 * @param llm cho phép dùng AI để đánh giá các quy tắc {@code llm-judge} hay không
 * @param sha256 SHA-256 của nội dung file policy, ghi vào dấu vân tay lần chạy
 */
public record Policy(String name, int version, Instant effectiveFrom, List<String> approvedBy, String source,
                     String sourceSha256, List<String> protectedBranches, List<String> ignoreAuthors,
                     List<RuleSpec> rules, List<Waiver> waivers, List<String> manualChecks, Llm llm, String sha256) {

    /** Model mặc định cho quy tắc AI đánh giá. */
    public static final String DEFAULT_MODEL = "claude-opus-5-6";

    /** Khối {@code llm} trong file policy. Mặc định tắt. */
    public record Llm(boolean enabled, String model) {
        public static final Llm OFF = new Llm(false, DEFAULT_MODEL);
    }

    public Policy {
        approvedBy = List.copyOf(approvedBy);
        protectedBranches = List.copyOf(protectedBranches);
        ignoreAuthors = List.copyOf(ignoreAuthors);
        rules = List.copyOf(rules);
        waivers = List.copyOf(waivers);
        manualChecks = List.copyOf(manualChecks);
    }

    public boolean isProtected(String branch) {
        return protectedBranches.contains(branch);
    }
}
