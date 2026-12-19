package com.contriblens.core.analysis;

/**
 * Điểm đóng góp theo từng chiều.
 *
 * @param volume khối lượng code chính (không tính test)
 * @param tests code kiểm thử
 * @param docs tài liệu: Javadoc và file tài liệu
 */
public record Contribution(double volume, double tests, double docs) {

    public static final Contribution ZERO = new Contribution(0, 0, 0);

    public Contribution plus(Contribution o) {
        return new Contribution(volume + o.volume, tests + o.tests, docs + o.docs);
    }

    public Contribution times(double k) {
        return new Contribution(volume * k, tests * k, docs * k);
    }

    public double total() {
        return volume + tests + docs;
    }
}
