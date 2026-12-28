package clinic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public class AppointmentService {
    private static final int SLOT_MINUTES = 30;
    private final List<Appointment> appointments = new ArrayList<>();

    public Appointment book(String patient, String doctor, LocalDateTime start, LocalDateTime now) {
        if (start.isBefore(now)) {
            throw new IllegalArgumentException("Không đặt được lịch trong quá khứ");
        }
        for (Appointment a : appointments) {
            if (a.doctor().equals(doctor) && a.overlaps(start, SLOT_MINUTES)) {
                throw new IllegalStateException("Bác sĩ đã có lịch lúc " + a.start());
            }
        }
        Appointment created = new Appointment(patient, doctor, start);
        appointments.add(created);
        return created;
    }

    public List<LocalTime> freeSlots(String doctor, LocalDate day) {
        List<LocalTime> free = new ArrayList<>();
        LocalTime slot = LocalTime.of(8, 0);
        while (slot.isBefore(LocalTime.of(17, 0))) {
            LocalDateTime start = day.atTime(slot);
            boolean taken = appointments.stream()
                    .anyMatch(a -> a.doctor().equals(doctor) && a.overlaps(start, SLOT_MINUTES));
            if (!taken) {
                free.add(slot);
            }
            slot = slot.plusMinutes(SLOT_MINUTES);
        }
        return free;
    }
}
