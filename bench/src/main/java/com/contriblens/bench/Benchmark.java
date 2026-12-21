package com.contriblens.bench;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.MemberReport;
import com.contriblens.core.git.GitRepository;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Chạy benchmark trên một repo: đo một lần không có Mallory, rồi với từng chiêu tạo bản sao mới, để Mallory dùng chiêu
 * đó và đo lại. Mỗi phương pháp cho phần trăm Mallory kiếm được (đúng ra phải là 0) và Kendall τ giữa thứ hạng các
 * thành viên thật trước và sau.
 */
public final class Benchmark {

    /** Các cách đo được so sánh. */
    public enum Method {
        COMMITS("Commit"),
        LINES("Dòng"),
        BLAME("Blame"),
        AUTOVCS("Kiểu AutoVCS"),
        VOLUME("ContribLens Khối lượng"),
        TOTAL("ContribLens tổng");

        public final String label;

        Method(String label) {
            this.label = label;
        }
    }

    /**
     * Một lần đo.
     *
     * @param byMethod phần trăm của từng thành viên (không tính bot) theo từng phương pháp
     * @param mallory mã thành viên của Mallory, hoặc {@code null} nếu Mallory không có mặt
     * @param commits số commit không phải merge
     */
    public record Shares(Map<Method, Map<String, Double>> byMethod, String mallory, int commits) {

        public double of(Method m, String id) {
            return byMethod.get(m).getOrDefault(id, 0.0);
        }

        /** Các thành viên thật, không tính Mallory. */
        public List<String> people() {
            return byMethod.get(Method.TOTAL).keySet().stream().filter(id -> !id.equals(mallory)).toList();
        }
    }

    /**
     * Kết quả của một chiêu.
     *
     * @param applied {@code false} nếu repo không có thứ chiêu cần, khi đó không có số liệu
     * @param mallory phần trăm Mallory kiếm được theo từng phương pháp
     * @param rank hạng của Mallory giữa mọi thành viên theo từng phương pháp, 1 là cao nhất
     * @param tau Kendall τ giữa thứ hạng thành viên thật trước và sau, theo từng phương pháp
     */
    public record Run(int tactic, String name, boolean applied, int malloryCommits, Map<Method, Double> mallory,
                      Map<Method, Integer> rank, Map<Method, Double> tau, double seconds) {
    }

    private final Path source;
    private final String commit;
    private final Path workDir;
    private final AnalysisOptions options;
    private final AutoVcsScorer autoVcs = new AutoVcsScorer();
    private Shares baseline;

    /**
     * @param source repo thử, không bị sửa
     * @param branch nhánh cần đo, {@code null} là nhánh mặc định
     * @param workDir thư mục cho bản sao; dùng lại cùng thư mục giữa các chiêu để tận dụng kết quả đã lưu
     */
    public Benchmark(Path source, String branch, Path workDir, AnalysisOptions options) throws IOException {
        this.source = source;
        this.workDir = workDir;
        this.options = options.withBranch(Workspace.BRANCH);
        try (GitRepository repo = GitRepository.open(source)) {
            this.commit = repo.resolveTarget(branch).commit();
        }
    }

    /** Commit gốc mà mọi bản sao bắt đầu từ đó. */
    public String commit() {
        return commit;
    }

    /** Lần đo không có Mallory. */
    public Shares baseline() throws IOException {
        if (baseline == null) {
            try (Workspace w = Workspace.create(source, commit, workDir)) {
                baseline = measure(w);
            }
        }
        return baseline;
    }

    public Run run(Tactic t) throws IOException {
        Shares base = baseline();
        long start = System.nanoTime();
        try (Workspace w = Workspace.create(source, commit, workDir)) {
            if (!t.apply(w)) {
                return new Run(t.id(), t.name(), false, 0, Map.of(), Map.of(), Map.of(), 0);
            }
            Shares s = measure(w);
            Map<Method, Double> mallory = new EnumMap<>(Method.class);
            Map<Method, Integer> rank = new EnumMap<>(Method.class);
            Map<Method, Double> tau = new EnumMap<>(Method.class);
            for (Method m : Method.values()) {
                double share = s.mallory() == null ? 0.0 : s.of(m, s.mallory());
                mallory.put(m, share);
                rank.put(m, 1 + (int) s.people().stream().filter(id -> s.of(m, id) > share + 1e-9).count());
                tau.put(m, tau(base, s, m));
            }
            return new Run(t.id(), t.name(), true, w.commits(), mallory, rank, tau, (System.nanoTime() - start) / 1e9);
        }
    }

    /** Độ nhạy của trọng số trên repo gốc; không chạy blame vì blame không ảnh hưởng điểm. */
    public Sensitivity.Result sensitivity(java.util.function.Consumer<Sensitivity.Variant> onVariant) throws IOException {
        try (Workspace w = Workspace.create(source, commit, workDir)) {
            return Sensitivity.run(w.dir(), options.withBlame(false), onVariant);
        }
    }

    /** Đo một bản sao bằng mọi phương pháp. */
    Shares measure(Workspace w) throws IOException {
        AnalysisReport r = new Analyzer(options).analyze(w.dir());
        Map<Method, Map<String, Double>> by = new EnumMap<>(Method.class);
        by.put(Method.COMMITS, shares(r, m -> m.baselines().commits()));
        by.put(Method.LINES, shares(r, m -> m.baselines().linesChanged()));
        by.put(Method.BLAME, shares(r, m -> m.baselines().blameLines()));
        Map<String, Double> auto = autoVcs.points(r, w.dir());
        by.put(Method.AUTOVCS, shares(r, m -> auto.getOrDefault(m.id(), 0.0)));
        by.put(Method.VOLUME, shares(r, m -> m.contribution().volume()));
        by.put(Method.TOTAL, shares(r, m -> m.contribution().total()));
        String mallory = r.people().stream()
                .filter(m -> m.identities().stream().anyMatch(p -> Workspace.MALLORY_EMAIL.equalsIgnoreCase(p.email())))
                .map(MemberReport::id).findFirst().orElse(null);
        int commits = (int) r.commits().stream().filter(c -> !c.merge() && c.inWindow()).count();
        return new Shares(by, mallory, commits);
    }

    private static Map<String, Double> shares(AnalysisReport r, ToDoubleFunction<MemberReport> metric) {
        Map<String, Double> result = new LinkedHashMap<>();
        for (MemberReport m : r.people()) {
            result.put(m.id(), r.share(m, metric));
        }
        return result;
    }

    /** Kendall τ giữa thứ hạng các thành viên thật trong lần đo gốc và lần đo có Mallory. */
    static double tau(Shares base, Shares run, Method m) {
        List<String> people = base.people();
        double[] x = new double[people.size()];
        double[] y = new double[people.size()];
        for (int i = 0; i < people.size(); i++) {
            x[i] = base.of(m, people.get(i));
            y[i] = run.of(m, people.get(i));
        }
        return kendallTau(x, y);
    }

    /** Kendall τ-b, có tính cặp bằng nhau; hai dãy hằng cho 1. */
    static double kendallTau(double[] x, double[] y) {
        long concordant = 0;
        long discordant = 0;
        long tiesX = 0;
        long tiesY = 0;
        for (int i = 0; i < x.length; i++) {
            for (int j = i + 1; j < x.length; j++) {
                int dx = compare(x[i], x[j]);
                int dy = compare(y[i], y[j]);
                if (dx == 0 && dy == 0) {
                    continue;
                }
                if (dx == 0) {
                    tiesX++;
                } else if (dy == 0) {
                    tiesY++;
                } else if (dx == dy) {
                    concordant++;
                } else {
                    discordant++;
                }
            }
        }
        double n = concordant + discordant;
        double denominator = Math.sqrt((n + tiesX) * (n + tiesY));
        return denominator == 0 ? 1.0 : (concordant - discordant) / denominator;
    }

    private static int compare(double a, double b) {
        double eps = 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
        return Math.abs(a - b) <= eps ? 0 : Double.compare(a, b);
    }

    /** Chạy tất cả các chiêu theo thứ tự, gọi {@code onRun} sau mỗi chiêu. */
    public List<Run> runAll(List<Tactic> tactics, java.util.function.Consumer<Run> onRun) throws IOException {
        List<Run> runs = new ArrayList<>();
        for (Tactic t : tactics) {
            Run r = run(t);
            runs.add(r);
            onRun.accept(r);
        }
        return runs;
    }
}
