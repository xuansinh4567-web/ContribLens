package com.contriblens.process;

import com.contriblens.process.policy.Policy;

import java.time.Instant;
import java.util.List;

/**
 * Các phiên bản policy theo thời gian. Commit được xét theo phiên bản có hiệu lực lúc commit được viết; commit có trước
 * phiên bản đầu tiên được xét theo phiên bản đầu (muốn bỏ qua thì đặt {@code effective_from}).
 */
public record PolicyTimeline(List<Entry> entries) {

    /**
     * @param from lúc phiên bản bắt đầu có hiệu lực (lúc thay đổi file policy vào nhánh), {@code null} nếu không biết;
     *             với phiên bản đầu chỉ để ghi lại, commit có trước đó vẫn xét theo phiên bản đầu
     * @param commit commit chứa phiên bản này, {@code null} nếu policy được đưa vào từ file bên ngoài
     */
    public record Entry(Instant from, String commit, Policy policy) {
    }

    public PolicyTimeline {
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("Cần ít nhất một phiên bản policy");
        }
        entries = List.copyOf(entries);
    }

    /** Một policy cho toàn bộ lịch sử, vd. khi dùng {@code --policy <file>}. */
    public static PolicyTimeline single(Policy p) {
        return new PolicyTimeline(List.of(new Entry(null, null, p)));
    }

    public Policy latest() {
        return entries.get(entries.size() - 1).policy();
    }

    /** Khoảng hiệu lực của phiên bản thứ {@code i} có chứa thời điểm {@code t} không. */
    boolean covers(int i, Instant t) {
        boolean afterStart = i == 0 || !t.isBefore(entries.get(i).from());
        boolean beforeEnd = i == entries.size() - 1 || t.isBefore(entries.get(i + 1).from());
        return afterStart && beforeEnd;
    }
}
