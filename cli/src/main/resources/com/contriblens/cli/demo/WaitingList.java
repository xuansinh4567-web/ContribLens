package clinic;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class WaitingList {
    private final Map<String, Deque<String>> waiting = new HashMap<>();

    public int join(String patient, String doctor, LocalDate day) {
        Deque<String> queue = waiting.computeIfAbsent(doctor + "/" + day, k -> new ArrayDeque<>());
        if (queue.contains(patient)) {
            throw new IllegalStateException(patient + " đã ở trong hàng chờ");
        }
        queue.addLast(patient);
        return queue.size();
    }

    public Optional<String> next(String doctor, LocalDate day) {
        Deque<String> queue = waiting.get(doctor + "/" + day);
        if (queue == null || queue.isEmpty()) {
            return Optional.empty();
        }
        String patient = queue.removeFirst();
        if (queue.isEmpty()) {
            waiting.remove(doctor + "/" + day);
        }
        return Optional.of(patient);
    }
}
