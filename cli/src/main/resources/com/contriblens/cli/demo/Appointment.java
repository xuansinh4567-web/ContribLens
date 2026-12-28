package clinic;

import java.time.LocalDateTime;

public class Appointment {
    private final String patient;
    private final String doctor;
    private final LocalDateTime start;
    private boolean cancelled;

    public Appointment(String patient, String doctor, LocalDateTime start) {
        this.patient = patient;
        this.doctor = doctor;
        this.start = start;
    }

    public String patient() {
        return patient;
    }

    public String doctor() {
        return doctor;
    }

    public LocalDateTime start() {
        return start;
    }

    public boolean overlaps(LocalDateTime other, int minutes) {
        return !cancelled && start.isBefore(other.plusMinutes(minutes)) && other.isBefore(start.plusMinutes(minutes));
    }

    public void cancel(LocalDateTime now) {
        if (now.isAfter(start.minusHours(2))) {
            throw new IllegalStateException("Chỉ hủy được trước giờ khám 2 tiếng");
        }
        cancelled = true;
    }
}
