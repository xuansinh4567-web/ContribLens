package com.contriblens.cli;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Tham số của lệnh {@code analyze}. */
record CliArgs(Path repo, Path out, Path aliases, List<String> ignore, Instant since, Instant until,
               boolean refactorings, boolean blame, boolean mergeByName, String branch, boolean quiet,
               boolean cache, boolean withProcess, Path policy, GitHubArgs github, LlmArgs llm) {

    static final String USAGE = """
            Cách dùng: contriblens analyze <thư mục repo> [tùy chọn]
                       contriblens process <thư mục repo> [tùy chọn]   (xem contriblens process --help)
                       contriblens policy init | check | compile | dry-run | approve
                                                                      (xem contriblens policy --help)
                       contriblens weekly <thư mục repo> [tùy chọn]    bản tin tuần (xem contriblens weekly --help)
                       contriblens ai list | confirm | reject         xác nhận kết luận của AI (xem contriblens ai --help)
                       contriblens demo [thư mục]                     tạo repo mẫu của một nhóm hư cấu để xem thử

            Tùy chọn:
              --branch <nhánh>      nhánh cần phân tích (mặc định: nhánh mặc định của remote,
                                    rồi main, master; không phụ thuộc nhánh đang checkout)
              --out <thư mục>       nơi ghi report.json và report.html (mặc định: contriblens-report)
              --aliases <file>      file ghép danh tính, mỗi dòng "Tên = email1, email2, @github"
              --ignore <glob>       bỏ qua thêm các file khớp mẫu, dùng nhiều lần được
                                    (vd. --ignore "src/main/webapp/template/**")
              --since <ngày>        chỉ tính commit từ ngày này (yyyy-MM-dd)
              --until <ngày>        chỉ tính commit trước ngày này (yyyy-MM-dd)
              --no-refactorings     không chạy RefactoringMiner (nhanh hơn, kém chính xác hơn)
              --no-blame            không chạy git blame (bỏ các cột Blame và Sống sót)
              --no-name-merge       không tự gộp các danh tính trùng tên
              --no-cache            không dùng và không lưu kết quả của lần chạy trước
                                    (mặc định lưu ở ~/.contriblens/cache, lần chạy sau nhanh hơn)
              --with-process        kiểm tra thêm quy trình làm việc theo policy (xem contriblens process --help)
              --policy <file>       file quy tắc cho --with-process (mặc định: lịch sử .contriblens.yml trong repo)
              --github, --use-gh, --offline, --github-repo, --github-snapshot
                                    dữ liệu GitHub cho --with-process (xem contriblens process --help)
              --allow-llm, --max-llm-calls
                                    cho phép AI đánh giá quy tắc llm-judge (xem contriblens process --help)
              --quiet               không in tiến độ
              -h, --help            in hướng dẫn này
              --version             in phiên bản
            """;

    static CliArgs parse(List<String> args) {
        Path repo = null;
        Path out = Path.of("contriblens-report");
        Path aliases = null;
        List<String> ignore = new ArrayList<>();
        Instant since = null;
        Instant until = null;
        boolean refactorings = true;
        boolean blame = true;
        boolean mergeByName = true;
        String branch = null;
        boolean quiet = false;
        boolean cache = true;
        boolean withProcess = false;
        Path policy = null;
        GitHubArgs.Builder github = new GitHubArgs.Builder();
        LlmArgs.Builder llm = new LlmArgs.Builder();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            int used = Math.max(github.accept(args, i), llm.accept(args, i));
            if (used >= 0) {
                i = used;
                continue;
            }
            switch (a) {
                case "--out" -> out = Path.of(value(args, ++i, a));
                case "--aliases" -> aliases = Path.of(value(args, ++i, a));
                case "--ignore" -> ignore.add(value(args, ++i, a));
                case "--since" -> since = date(value(args, ++i, a), a);
                case "--until" -> until = date(value(args, ++i, a), a);
                case "--no-refactorings" -> refactorings = false;
                case "--no-blame" -> blame = false;
                case "--no-name-merge" -> mergeByName = false;
                case "--branch" -> branch = value(args, ++i, a);
                case "--quiet" -> quiet = true;
                case "--no-cache" -> cache = false;
                case "--with-process" -> withProcess = true;
                case "--policy" -> policy = Path.of(value(args, ++i, a));
                default -> {
                    if (a.startsWith("-")) {
                        throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + a);
                    }
                    if (repo != null) {
                        throw new IllegalArgumentException("Chỉ phân tích một repo mỗi lần, thừa: " + a);
                    }
                    repo = Path.of(a);
                }
            }
        }
        if (repo == null) {
            throw new IllegalArgumentException("Thiếu thư mục repo cần phân tích");
        }
        if (since != null && until != null && !since.isBefore(until)) {
            throw new IllegalArgumentException("--since phải trước --until");
        }
        return new CliArgs(repo, out, aliases, List.copyOf(ignore), since, until, refactorings, blame, mergeByName,
                branch, quiet, cache, withProcess || policy != null || github.build().on(), policy, github.build(), llm.build());
    }

    private static String value(List<String> args, int i, String option) {
        if (i >= args.size() || args.get(i).startsWith("--")) {
            throw new IllegalArgumentException("Thiếu giá trị cho " + option);
        }
        return args.get(i);
    }

    private static Instant date(String s, String option) {
        try {
            return LocalDate.parse(s).atStartOfDay(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(option + " cần ngày dạng yyyy-MM-dd, nhận được: " + s);
        }
    }
}
