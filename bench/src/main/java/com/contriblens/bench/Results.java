package com.contriblens.bench;

import com.contriblens.bench.Benchmark.Method;
import com.contriblens.bench.Benchmark.Run;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Ghi kết quả ra {@code <nhãn>.json} cho công cụ khác và {@code <nhãn>.md} để đọc. */
final class Results {

    /** Chiêu 1–11 dùng để kiểm tra giả thuyết H1; chiêu 12 (code chết) là giới hạn chung, không tính. */
    static final int H1_LAST_TACTIC = 11;

    /** @param sensitivity kết quả độ nhạy trọng số, {@code null} nếu không chạy */
    record Document(String label, String description, String commit, int commits, int people, List<Run> runs,
                    Sensitivity.Result sensitivity) {
    }

    private Results() {
    }

    static void write(Path out, Document d) throws IOException {
        Files.createDirectories(out);
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                .writeValue(out.resolve(d.label() + ".json").toFile(), d);
        Files.writeString(out.resolve(d.label() + ".md"), markdown(d), StandardCharsets.UTF_8);
    }

    static String markdown(Document d) {
        StringBuilder b = new StringBuilder();
        b.append("# Benchmark chống thổi phồng: ").append(d.label()).append("\n\n");
        b.append(d.description()).append(", commit `").append(d.commit(), 0, 7).append("`: ")
                .append(d.commits()).append(" commit, ").append(d.people()).append(" thành viên thật.\n\n");
        if (!d.runs().isEmpty()) {
            b.append("Mỗi ô là phần trăm đóng góp Mallory \"kiếm\" được khi chỉ dùng một chiêu, kèm hạng của Mallory giữa ")
                    .append(d.people() + 1).append(" người. Mallory không làm gì có ích, nên con số đúng là 0%.\n\n");
            table(b, d.runs(), r -> r.mallory(), Results::shareCell, v -> String.format(Locale.ROOT, "%.1f%%", v));
            b.append("\n## Thứ hạng thành viên thật\n\nKendall τ giữa thứ hạng các thành viên thật trước và sau khi Mallory xuất hiện; ")
                    .append("1 là thứ hạng giữ nguyên.\n\n");
            table(b, d.runs(), r -> r.tau(), (r, m) -> String.format(Locale.ROOT, "%.3f", r.tau().get(m)), null);
        }
        if (d.sensitivity() != null) {
            b.append('\n').append(Sensitivity.markdown(d.sensitivity()));
        }
        return b.toString();
    }

    /** Phần trăm của Mallory, kèm hạng nếu Mallory có điểm. */
    private static String shareCell(Run r, Method m) {
        double share = r.mallory().get(m);
        return share < 0.05 ? String.format(Locale.ROOT, "%.1f%%", share)
                : String.format(Locale.ROOT, "%.1f%% (#%d)", share, r.rank().get(m));
    }

    /**
     * @param average định dạng dòng trung bình của chiêu 1–11, {@code null} nếu không in dòng này
     */
    private static void table(StringBuilder b, List<Run> runs, Function<Run, java.util.Map<Method, Double>> values,
                              java.util.function.BiFunction<Run, Method, String> cell, Function<Double, String> average) {
        b.append("| # | Chiêu | Commit của Mallory |");
        for (Method m : Method.values()) {
            b.append(' ').append(m.label).append(" |");
        }
        b.append("\n|---|---|---|");
        b.append("---|".repeat(Method.values().length)).append('\n');
        for (Run r : runs) {
            b.append("| ").append(r.tactic()).append(" | ").append(r.name()).append(" | ");
            if (!r.applied()) {
                b.append("không áp dụng |").append(" |".repeat(Method.values().length)).append('\n');
                continue;
            }
            b.append(r.malloryCommits()).append(" |");
            for (Method m : Method.values()) {
                b.append(' ').append(cell.apply(r, m)).append(" |");
            }
            b.append('\n');
        }
        List<Run> h1 = runs.stream().filter(r -> r.applied() && r.tactic() <= H1_LAST_TACTIC).toList();
        if (average != null && !h1.isEmpty()) {
            b.append("| | **Trung bình chiêu 1–").append(H1_LAST_TACTIC).append("** | |");
            for (Method m : Method.values()) {
                double avg = h1.stream().mapToDouble(r -> values.apply(r).get(m)).average().orElse(0);
                b.append(" **").append(average.apply(avg)).append("** |");
            }
            b.append('\n');
        }
    }
}
