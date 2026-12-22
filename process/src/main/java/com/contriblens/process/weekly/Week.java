package com.contriblens.process.weekly;

import com.contriblens.process.policy.PolicyLoader;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

/**
 * Một tuần từ thứ Hai tới hết Chủ nhật, giờ Việt Nam.
 *
 * @param start thứ Hai đầu tuần
 */
public record Week(LocalDate start) implements Comparable<Week> {

    private static final ZoneId ZONE = ZoneId.of(PolicyLoader.DEFAULT_TIMEZONE);

    public Week {
        start = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    public static Week of(Instant t) {
        return new Week(t.atZone(ZONE).toLocalDate());
    }

    /** Đọc mã tuần ISO, vd. {@code 2026-W51}. */
    public static Week parse(String id) {
        if (!id.matches("\\d{4}-W\\d{2}")) {
            throw new IllegalArgumentException("Tuần phải có dạng 2026-W51, nhận được: " + id);
        }
        try {
            // Ngày 4 tháng 1 luôn thuộc tuần 1 theo ISO.
            Week w = new Week(LocalDate.of(Integer.parseInt(id.substring(0, 4)), 1, 4)
                    .with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, Long.parseLong(id.substring(6))));
            if (w.id().equals(id)) {
                return w;
            }
        } catch (DateTimeException e) {
            // báo chung bên dưới
        }
        throw new IllegalArgumentException("Không có tuần " + id);
    }

    public String id() {
        return String.format(Locale.ROOT, "%d-W%02d", start.get(IsoFields.WEEK_BASED_YEAR), start.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    /** Chủ nhật cuối tuần. */
    public LocalDate end() {
        return start.plusDays(6);
    }

    public Week minus(int weeks) {
        return new Week(start.minusWeeks(weeks));
    }

    public boolean contains(Instant t) {
        return !t.isBefore(from()) && t.isBefore(until());
    }

    public Instant from() {
        return start.atStartOfDay(ZONE).toInstant();
    }

    /** Lúc bắt đầu tuần sau. */
    public Instant until() {
        return start.plusWeeks(1).atStartOfDay(ZONE).toInstant();
    }

    @Override
    public int compareTo(Week o) {
        return start.compareTo(o.start);
    }
}
