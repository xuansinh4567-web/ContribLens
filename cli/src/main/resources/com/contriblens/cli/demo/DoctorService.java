package clinic;

import java.util.ArrayList;
import java.util.List;

public class DoctorService {
    private final List<String> doctors = new ArrayList<>();

    public void add(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Thiếu tên bác sĩ");
        }
        doctors.add(name.trim());
    }

    public List<String> search(String text) {
        return doctors.stream().filter(d -> d.toLowerCase().contains(text.toLowerCase())).toList();
    }
}
