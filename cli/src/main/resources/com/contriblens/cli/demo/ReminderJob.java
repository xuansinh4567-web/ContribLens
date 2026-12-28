package clinic;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

public class ReminderJob {
    private final Set<String> sent = new HashSet<>();
    private final BiConsumer<String, String> mailer;

    public ReminderJob(BiConsumer<String, String> mailer) {
        this.mailer = mailer;
    }

    public int run(List<Appointment> appointments, LocalDateTime now) {
        int count = 0;
        for (Appointment a : appointments) {
            Duration left = Duration.between(now, a.start());
            if (left.isNegative() || left.toHours() >= 24) {
                continue;
            }
            String key = a.patient() + a.start();
            if (sent.add(key)) {
                mailer.accept(a.patient(), "Bạn có lịch khám lúc " + a.start() + " với bác sĩ " + a.doctor());
                count++;
            }
        }
        return count;
    }
}
