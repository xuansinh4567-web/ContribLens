package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisOptions;
import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.Analyzer;
import com.contriblens.core.analysis.MemberReport;
import com.contriblens.core.identity.Aliases;
import com.contriblens.forge.ForgeData;
import com.contriblens.process.ProcessChecker;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.RepoFacts;
import com.contriblens.process.weekly.Week;
import com.contriblens.process.weekly.Weekly;
import com.contriblens.process.weekly.WeeklyReport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Lệnh {@code weekly}: bản tin tuần cho giảng viên và trưởng nhóm. */
final class WeeklyCommand {

    static final String USAGE = """
            Cách dùng: contriblens weekly <thư mục repo> [tùy chọn]
              Ghi bản tin một tuần gồm cờ cảnh báo, đóng góp và mức tuân thủ quy ước của từng người.

            Tùy chọn:
              --week <tuần>         tuần theo ISO, vd. 2026-W51 (mặc định: tuần có ngày hôm qua, nên chạy vào
                                    Chủ nhật hay thứ Hai đều ra tuần vừa rồi)
              --out <thư mục>       nơi ghi bản tin (mặc định: contriblens-weekly). Giữ nguyên thư mục này giữa
                                    các tuần để phát hiện lịch sử bị viết lại
              --aliases <file>      file ghép danh tính; có file này mới báo được danh tính lạ và người chưa có commit
              --policy <file>       file quy tắc dùng cho toàn bộ lịch sử (mặc định: .contriblens.yml trong repo)
              --branch <nhánh>      nhánh cần xem
              --no-name-merge       không tự gộp các danh tính trùng tên
              --no-cache            không dùng kết quả phân tích đã lưu
              --quiet               không in tiến độ
            """ + GitHubArgs.USAGE;

    private WeeklyCommand() {
    }

    static int run(List<String> args, PrintStream out, PrintStream err) {
        Path repo = null;
        Path dir = Path.of("contriblens-weekly");
        Path aliasFile = null;
        Path policy = null;
        String branch = null;
        Week week = Week.of(Instant.now().minus(Duration.ofDays(1)));
        boolean mergeByName = true;
        boolean cache = true;
        boolean quiet = false;
        GitHubArgs.Builder gh = new GitHubArgs.Builder();
        try {
            for (int i = 0; i < args.size(); i++) {
                String a = args.get(i);
                int used = gh.accept(args, i);
                if (used >= 0) {
                    i = used;
                    continue;
                }
                switch (a) {
                    case "--week" -> week = Week.parse(ProcessCommand.value(args, ++i, a));
                    case "--out" -> dir = Path.of(ProcessCommand.value(args, ++i, a));
                    case "--aliases" -> aliasFile = Path.of(ProcessCommand.value(args, ++i, a));
                    case "--policy" -> policy = Path.of(ProcessCommand.value(args, ++i, a));
                    case "--branch" -> branch = ProcessCommand.value(args, ++i, a);
                    case "--no-name-merge" -> mergeByName = false;
                    case "--no-cache" -> cache = false;
                    case "--quiet" -> quiet = true;
                    default -> {
                        if (a.startsWith("-") || repo != null) {
                            throw new IllegalArgumentException("Tham số không hợp lệ: " + a);
                        }
                        repo = Path.of(a);
                    }
                }
            }
            if (repo == null) {
                throw new IllegalArgumentException("Thiếu thư mục repo.");
            }
            Aliases aliases = aliasFile == null ? Aliases.empty() : Aliases.parse(Files.readString(aliasFile, StandardCharsets.UTF_8));
            AnalysisOptions options = AnalysisOptions.defaults().withAliases(aliases).withMergeByName(mergeByName).withBranch(branch)
                    .withBlame(false).withCacheDir(cache ? Path.of(System.getProperty("user.home"), ".contriblens", "cache") : null)
                    .withProgress(quiet ? null : new ConsoleProgress(err, System.console() != null));
            GitHubArgs github = gh.build();
            ForgeData forge = github.on() ? github.load(repo, err, quiet) : null;
            Result result = report(repo, dir, week, policy, aliases, mergeByName, options, forge);

            Files.createDirectories(dir);
            String name = repo.toAbsolutePath().normalize().getFileName().toString();
            WeeklyReport r = result.report();
            Path html = dir.resolve(week.id() + ".html");
            Files.writeString(dir.resolve(week.id() + ".json"), r.json(), StandardCharsets.UTF_8);
            Files.writeString(html, WeeklyHtml.page(r, name, result.webUrl()), StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(week.id() + ".md"), WeeklyHtml.markdown(r, name), StandardCharsets.UTF_8);
            out.println(WeeklyHtml.markdown(r, name));
            out.println("Đã ghi " + html.toAbsolutePath().normalize() + " (kèm bản .md và .json).");
            return 0;
        } catch (IllegalArgumentException | ProcessCommand.PolicyException e) {
            err.println(e.getMessage());
            err.println("Gõ contriblens weekly --help để xem cách dùng.");
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Lỗi: " + e.getMessage());
            return 1;
        }
    }

    private record Result(WeeklyReport report, String webUrl) {
    }

    private static Result report(Path repo, Path dir, Week week, Path policy, Aliases aliases, boolean mergeByName,
                                       AnalysisOptions options, ForgeData forge) throws IOException {
        AnalysisReport analysis = new Analyzer(forge == null ? options : options.withSquashMerges(GitHubArgs.squashMerges(forge)))
                .analyze(repo);
        Map<String, Double> points = ProcessCommand.points(analysis);
        try (RepoFacts facts = RepoFacts.load(repo, options.branch())) {
            ProcessCommand.Rules rules = ProcessCommand.rules(facts, policy);
            ProcessReport all = ProcessCommand.check(facts, rules, new ProcessChecker(), aliases, mergeByName, points, forge);
            List<ProcessReport> weekly = new ArrayList<>();
            for (int k = Weekly.BEFORE; k >= 0; k--) {
                Week w = week.minus(k);
                weekly.add(ProcessCommand.check(facts, rules, new ProcessChecker().within(w::contains), aliases, mergeByName, points, forge));
            }
            Previous previous = previous(dir, week, facts.target()).orElse(null);
            Optional<Set<String>> fresh = previous == null ? Optional.of(Set.of()) : facts.since(previous.head());
            Set<String> unknown = aliases.isEmpty() ? Set.of() : analysis.people().stream()
                    .filter(m -> m.identities().stream().noneMatch(aliases::knows)).map(MemberReport::id).collect(Collectors.toSet());
            List<String> absent = new ArrayList<>(aliases.names());
            analysis.members().forEach(m -> absent.remove(m.member().displayName()));
            return new Result(Weekly.of(new Weekly.Input(week, analysis, all, weekly, forge, previous == null ? null : previous.week(),
                    fresh.isEmpty(), fresh.orElse(Set.of()), unknown, absent)), facts.webUrl().orElse(null));
        }
    }

    private record Previous(String week, String head) {
    }

    /** Bản tin gần nhất trước tuần này trong cùng thư mục và cùng nhánh. */
    private static Optional<Previous> previous(Path dir, Week week, String branch) throws IOException {
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().matches("\\d{4}-W\\d{2}\\.json")).sorted().toList();
        }
        Previous best = null;
        for (Path p : files) {
            String id = p.getFileName().toString().replace(".json", "");
            if (Week.parse(id).compareTo(week) >= 0) {
                break;
            }
            JsonNode n = new ObjectMapper().readTree(p.toFile());
            if (branch.equals(n.path("branch").asText()) && n.path("head").asText().matches("[0-9a-f]{40}")) {
                best = new Previous(id, n.path("head").asText());
            }
        }
        return Optional.ofNullable(best);
    }
}
