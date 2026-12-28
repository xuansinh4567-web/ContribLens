package clinic;

import java.time.DayOfWeek;
import java.time.LocalDateTime;

public class FeeCalculator {
    private static final long BASE = 200_000;

    public long fee(LocalDateTime start, int age, boolean insured) {
        long fee = BASE;
        if (start.getDayOfWeek() == DayOfWeek.SUNDAY) {
            fee = fee * 150 / 100;
        }
        if (start.getHour() >= 17) {
            fee += 50_000;
        }
        if (age < 6 || age >= 80) {
            fee = fee / 2;
        }
        if (insured) {
            long covered = Math.min(fee * 80 / 100, 300_000);
            fee -= covered;
        }
        return Math.max(fee, 0);
    }
}
