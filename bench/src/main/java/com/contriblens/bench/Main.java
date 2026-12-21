package com.contriblens.bench;

import com.contriblens.core.analysis.AnalysisOptions;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Lệnh {@code java -jar contriblens-bench.jar --repo <thư mục>}: chạy benchmark và ghi bảng kết quả. */
public final class Main {

    static final String USAGE = """
            Cách dùng: contriblens-bench --repo <thư mục repo> [tùy chọn]

            Thêm thành viên giả Mallory vào một bản sao của repo, mỗi lần dùng một chiêu thổi phồng, rồi đo phần trăm
            Mallory kiếm được theo từng phương pháp. Repo gốc không bị sửa.

            Tùy chọn:
              --branch <nhánh>      nhánh cần đo (mặc định: nhánh mặc định của remote, rồi main, master)
              --name <nhãn>         tên file kết quả (mặc định: tên thư mục repo)
              --description <câu>   mô tả repo in ở đầu bảng (mặc định: tên thư mục repo)
              --work <thư mục>      nơi tạo bản sao (mặc định: thư mục tạm của hệ thống)
              --out <thư mục>       nơi ghi <nhãn>.md và <nhãn>.json (mặc định: bench-results)
              --tactics <danh sách> chỉ chạy các chiêu này, vd. 1,2,5-9; "none" để không chạy chiêu nào
              --sensitivity         đo thêm độ nhạy trọng số (mỗi trọng số ×0,5 và ×1,5)
              --no-blame            không chạy git blame (cột Blame bằng 0, nhanh hơn)
              --no-refactorings     không chạy RefactoringMiner
              --no-cache            không dùng kết quả đã lưu ở ~/.contriblens/cache
            """;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, new PrintStream(System.out, true, StandardCharsets.UTF_8)));
    }

    static int run(String[] args, PrintStream out) {
        Path repo = null;
        String branch = null;
        String name = null;
        String description = null;
        Path work = null;
        Path outDir = Path.of("bench-results");
        Set<Integer> only = new TreeSet<>();
        boolean blame = true;
        boolean refactorings = true;
        boolean cache = true;
        boolean sensitivity = false;
        boolean noTactics = false;
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--repo" -> repo = Path.of(args[++i]);
                    case "--branch" -> branch = args[++i];
                    case "--name" -> name = args[++i];
                    case "--description" -> description = args[++i];
                    case "--work" -> work = Path.of(args[++i]);
                    case "--out" -> outDir = Path.of(args[++i]);
                    case "--tactics" -> {
                        String list = args[++i];
                        noTactics = list.equals("none");
                        if (!noTactics) {
                            only.addAll(parseList(list));
                        }
                    }
                    case "--sensitivity" -> sensitivity = true;
                    case "--no-blame" -> blame = false;
                    case "--no-refactorings" -> refactorings = false;
                    case "--no-cache" -> cache = false;
                    case "-h", "--help" -> {
                        out.print(USAGE);
                        return 0;
                    }
                    default -> throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + args[i]);
                }
            }
            if (repo == null) {
                throw new IllegalArgumentException("Thiếu --repo.");
            }
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            out.println(e instanceof ArrayIndexOutOfBoundsException ? "Thiếu giá trị cho tùy chọn cuối." : e.getMessage());
            out.print(USAGE);
            return 2;
        }
        String label = name != null ? name : repo.toAbsolutePath().normalize().getFileName().toString();
        Path workDir = work != null ? work : Path.of(System.getProperty("java.io.tmpdir"), "contriblens-bench", label);
        AnalysisOptions options = AnalysisOptions.defaults().withBlame(blame).withRefactorings(refactorings)
                .withCacheDir(cache ? Path.of(System.getProperty("user.home"), ".contriblens", "cache") : null);
        boolean none = noTactics;
        List<Tactic> tactics = Tactics.all().stream().filter(t -> !none && (only.isEmpty() || only.contains(t.id()))).toList();
        try {
            long start = System.nanoTime();
            Benchmark b = new Benchmark(repo, branch, workDir, options);
            out.println("Đo lần đầu, không có Mallory ...");
            Benchmark.Shares base = b.baseline();
            out.printf(Locale.ROOT, "  %d commit, %d thành viên thật.%n", base.commits(), base.people().size());
            List<Benchmark.Run> runs = new ArrayList<>(b.runAll(tactics, r -> out.println(line(r))));
            Sensitivity.Result sens = null;
            if (sensitivity) {
                out.println("Đo độ nhạy trọng số ...");
                sens = b.sensitivity(v -> out.printf(Locale.ROOT, "  %s ×%.1f: τ = %.3f%n", v.weight(), v.factor(), v.tau()));
                out.printf(Locale.ROOT, "  Trung vị τ = %.3f, nhỏ nhất %.3f%n", sens.median(), sens.min());
            }
            Results.write(outDir, new Results.Document(label, description != null ? description : label, b.commit(),
                    base.commits(), base.people().size(), runs, sens));
            out.printf(Locale.ROOT, "Xong sau %.1f giây: %s%n", (System.nanoTime() - start) / 1e9,
                    outDir.resolve(label + ".md").toAbsolutePath());
            return 0;
        } catch (IOException | RuntimeException e) {
            out.println("Lỗi: " + e.getMessage());
            return 1;
        }
    }

    private static String line(Benchmark.Run r) {
        if (!r.applied()) {
            return String.format(Locale.ROOT, "  Chiêu %d (%s): không áp dụng", r.tactic(), r.name());
        }
        return String.format(Locale.ROOT, "  Chiêu %d (%s): %.1f giây, Mallory: dòng %.1f%%, ContribLens %.1f%%",
                r.tactic(), r.name(), r.seconds(), r.mallory().get(Benchmark.Method.LINES),
                r.mallory().get(Benchmark.Method.TOTAL));
    }

    /** {@code 1,2,5-9} thành tập số. */
    static Set<Integer> parseList(String s) {
        Set<Integer> result = new TreeSet<>();
        for (String part : s.split(",")) {
            String p = part.trim();
            if (p.contains("-")) {
                String[] ends = p.split("-");
                for (int i = Integer.parseInt(ends[0]); i <= Integer.parseInt(ends[1]); i++) {
                    result.add(i);
                }
            } else if (!p.isEmpty()) {
                result.add(Integer.parseInt(p));
            }
        }
        return result;
    }
}
