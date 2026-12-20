package com.contriblens.core.analysis;

/**
 * Điểm đóng góp theo từng chiều.
 *
 * @param volume khối lượng code chính (không tính test, không tính giao diện)
 * @param tests code kiểm thử
 * @param docs tài liệu: Javadoc và file tài liệu
 * @param ui giao diện: thẻ JSX, thuộc tính trình bày (className, style…) và file CSS, không tính trong test
 * @param cleanup dọn dẹp: những gì bị xóa mà không viết gì thay vào, tính theo trọng số như khi viết mới. Chỉ để
 *                đối chiếu, không cộng vào {@link #total()}: điểm cho việc xóa nằm trong các chiều kia, theo
 *                {@link Weights#deletion()}
 */
public record Contribution(double volume, double tests, double docs, double ui, double cleanup) {

    public static final Contribution ZERO = new Contribution(0, 0, 0, 0, 0);

    public Contribution(double volume, double tests, double docs, double ui) {
        this(volume, tests, docs, ui, 0);
    }

    public Contribution plus(Contribution o) {
        return new Contribution(volume + o.volume, tests + o.tests, docs + o.docs, ui + o.ui, cleanup + o.cleanup);
    }

    public Contribution times(double k) {
        return new Contribution(volume * k, tests * k, docs * k, ui * k, cleanup * k);
    }

    public Contribution withCleanup(double cleanup) {
        return new Contribution(volume, tests, docs, ui, cleanup);
    }

    /** Tổng điểm, không tính {@link #cleanup}. */
    public double total() {
        return volume + tests + docs + ui;
    }
}
