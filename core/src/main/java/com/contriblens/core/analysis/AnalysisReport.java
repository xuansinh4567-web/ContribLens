package com.contriblens.core.analysis;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;

/**
 * Toàn bộ kết quả một lần phân tích. Cùng repo, cùng commit đầu nhánh, cùng {@link #algorithmVersion()} và tùy chọn
 * thì luôn cho cùng kết quả (trừ {@link #analyzedAt()} và {@link #timings()}).
 *
 * <p>{@code head} là commit ở đầu nhánh được phân tích ({@code branch}), không nhất thiết là HEAD của thư mục làm việc.
 * {@code timings} là số giây của từng bước, theo thứ tự chạy. {@code aiConfig} là các file cấu hình trợ lý AI từng có
 * trong lịch sử, kèm mọi lần thêm và xóa.
 */
public record AnalysisReport(String algorithmVersion, Weights weights, String repository, String head, Instant analyzedAt,
                             Instant since, Instant until, boolean blameAvailable,
                             List<MemberReport> members, List<CommitReport> commits, List<String> notes,
                             String branch, java.util.Map<String, Double> timings, List<AiConfig> aiConfig) {

    /**
     * Phiên bản cách tính điểm, tăng mỗi khi điểm của cùng một repo có thể đổi. 0.2.0: diff cú pháp JS/TS/CSS,
     * chiều Giao diện, dữ liệu (file dịch, SQL INSERT), dump dữ liệu, di chuyển file, trần viết lại liên tục, xóa code
     * không tính điểm (chiều Dọn dẹp).
     */
    public static final String ALGORITHM_VERSION = "0.3.1";

    public Optional<MemberReport> member(String id) {
        return members.stream().filter(m -> m.id().equals(id)).findFirst();
    }

    /** Thành viên là người (không phải bot): phần trăm chỉ tính trong nhóm này. */
    public List<MemberReport> people() {
        return members.stream().filter(m -> !m.member().bot()).toList();
    }

    /**
     * Phần trăm (0–100) của một thành viên theo một chỉ số, so với tổng của mọi thành viên là người.
     * Trả về 0 nếu tổng bằng 0.
     */
    public double share(MemberReport m, ToDoubleFunction<MemberReport> metric) {
        double total = people().stream().mapToDouble(metric).sum();
        return total <= 0 || m.member().bot() ? 0 : 100.0 * metric.applyAsDouble(m) / total;
    }
}
