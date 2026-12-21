package com.contriblens.bench;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.MemberReport;
import com.contriblens.core.analysis.Weights;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Độ nhạy của trọng số (giả thuyết H3): nhân từng trọng số với 0,5 và 1,5, chấm lại repo không có Mallory, so thứ
 * hạng các thành viên theo ContribLens tổng với thứ hạng dùng trọng số mặc định bằng Kendall τ.
 */
public final class Sensitivity {

    /** Ngưỡng của giả thuyết H3: trung vị τ từ 0,8 trở lên. */
    static final double H3_THRESHOLD = 0.8;

    static final double[] FACTORS = {0.5, 1.5};

    /**
     * @param weight tên trọng số
     * @param factor hệ số nhân
     * @param tau Kendall τ so với trọng số mặc định
     * @param maxShift thay đổi lớn nhất của phần trăm một thành viên, tính bằng điểm phần trăm
     */
    public record Variant(String weight, double factor, double tau, double maxShift) {
    }

    public record Result(int members, List<Variant> variants, double median, double min) {

        public boolean h3() {
            return median >= H3_THRESHOLD;
        }
    }

    private Sensitivity() {
    }

    /** Chạy trên thư mục repo {@code dir}; trọng số bằng 0 (vd. hệ số xóa) không có gì để nhân nên bị bỏ qua. */
    public static Result run(Path dir, AnalysisOptions options, java.util.function.Consumer<Variant> onVariant)
            throws IOException {
        Map<String, Double> base = shares(dir, options);
        List<Variant> variants = new ArrayList<>();
        for (RecordComponent c : Weights.class.getRecordComponents()) {
            if (value(options.weights(), c) == 0) {
                continue;
            }
            for (double f : FACTORS) {
                Map<String, Double> s = shares(dir, options.withWeights(scale(options.weights(), c.getName(), f)));
                double[] x = new double[base.size()];
                double[] y = new double[base.size()];
                double shift = 0;
                int i = 0;
                for (var e : base.entrySet()) {
                    x[i] = e.getValue();
                    y[i] = s.getOrDefault(e.getKey(), 0.0);
                    shift = Math.max(shift, Math.abs(x[i] - y[i]));
                    i++;
                }
                Variant v = new Variant(c.getName(), f, Benchmark.kendallTau(x, y), shift);
                variants.add(v);
                onVariant.accept(v);
            }
        }
        double[] taus = variants.stream().mapToDouble(Variant::tau).sorted().toArray();
        double median = taus.length == 0 ? 1 : taus.length % 2 == 1 ? taus[taus.length / 2]
                : (taus[taus.length / 2 - 1] + taus[taus.length / 2]) / 2;
        return new Result(base.size(), variants, median, taus.length == 0 ? 1 : taus[0]);
    }

    private static Map<String, Double> shares(Path dir, AnalysisOptions options) throws IOException {
        AnalysisReport r = new Analyzer(options).analyze(dir);
        Map<String, Double> result = new LinkedHashMap<>();
        for (MemberReport m : r.people()) {
            result.put(m.id(), r.share(m, x -> x.contribution().total()));
        }
        return result;
    }

    /** Bản sao của {@code w} với trọng số {@code name} nhân {@code factor}. */
    static Weights scale(Weights w, String name, double factor) {
        RecordComponent[] cs = Weights.class.getRecordComponents();
        Object[] args = new Object[cs.length];
        Class<?>[] types = new Class<?>[cs.length];
        boolean found = false;
        for (int i = 0; i < cs.length; i++) {
            double v = value(w, cs[i]);
            found |= cs[i].getName().equals(name);
            args[i] = cs[i].getName().equals(name) ? v * factor : v;
            types[i] = cs[i].getType();
        }
        if (!found) {
            throw new IllegalArgumentException("Không có trọng số " + name);
        }
        try {
            return Weights.class.getDeclaredConstructor(types).newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double value(Weights w, RecordComponent c) {
        try {
            return ((Number) c.getAccessor().invoke(w)).doubleValue();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static String markdown(Result r) {
        StringBuilder b = new StringBuilder("## Độ nhạy của trọng số\n\n");
        b.append("Nhân từng trọng số với 0,5 và 1,5 rồi chấm lại repo (không có Mallory). τ là Kendall τ giữa thứ hạng ")
                .append(r.members()).append(" thành viên theo ContribLens tổng và thứ hạng dùng trọng số mặc định; ")
                .append("\"lệch tối đa\" là thay đổi lớn nhất của phần trăm một thành viên.\n\n");
        b.append("| Trọng số | τ khi ×0,5 | lệch tối đa | τ khi ×1,5 | lệch tối đa |\n|---|---|---|---|---|\n");
        Map<String, List<Variant>> by = new LinkedHashMap<>();
        r.variants().forEach(v -> by.computeIfAbsent(v.weight(), k -> new ArrayList<>()).add(v));
        for (var e : by.entrySet()) {
            b.append("| ").append(e.getKey()).append(" |");
            for (Variant v : e.getValue()) {
                b.append(String.format(Locale.ROOT, " %.3f | %.1f đpt |", v.tau(), v.maxShift()));
            }
            b.append('\n');
        }
        b.append(String.format(Locale.ROOT, "%nTrung vị τ = **%.3f**, nhỏ nhất = %.3f. Giả thuyết H3 (trung vị τ ≥ %.1f): **%s**.%n",
                r.median(), r.min(), H3_THRESHOLD, r.h3() ? "đạt" : "không đạt"));
        return b.toString();
    }
}
