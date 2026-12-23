package com.contriblens.process.rules;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.identity.AiAgents;
import com.contriblens.core.identity.CoAuthors;
import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Quy tắc về thói quen làm việc: test đi kèm code, sửa lỗi dồn dập, dồn việc sát hạn, ghi công AI. */
public final class PracticeRules {

    private PracticeRules() {
    }

    static final Pattern FIX_SUBJECT = Pattern.compile("(?iu)^(fix|fixed|fixes|hotfix|bugfix|sửa)\\b");

    /** Commit sửa lỗi: kiểu {@code fix} của Conventional Commits, hoặc subject mở đầu bằng fix, hotfix, sửa. */
    static boolean fix(Commit c) {
        return Messages.parse(c.subject()).map(m -> m.type().equals("fix")).orElse(false)
                || FIX_SUBJECT.matcher(c.subject()).find();
    }

    /** {@code tests-with-code}: commit {@code feat}/{@code fix} sửa code chính mà không có test trong commit hay nhánh. */
    public static final class TestsWithCode implements Rule {
        public String type() {
            return "tests-with-code";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<Pattern> main = Globs.compile(spec.strings("main_globs"));
            List<Pattern> tests = Globs.compile(spec.strings("test_globs"));
            List<String> types = spec.strings("types");
            Map<String, Branch> branchOf = new HashMap<>();
            for (Branch b : ctx.facts().branches()) {
                b.commits().forEach(c -> branchOf.putIfAbsent(c.sha(), b));
            }
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                String type = Messages.parse(c.subject()).map(Messages.Conventional::type).orElse(fix(c) ? "fix" : null);
                if (m == null || c.merge() || type == null || !types.contains(type)) {
                    continue;
                }
                List<String> code = c.changes().stream().map(FileChange::path)
                        .filter(p -> Globs.any(main, p) && !Globs.any(tests, p)).toList();
                if (code.isEmpty()) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                if (touchesTests(c, tests)) {
                    continue;
                }
                Branch b = branchOf.get(c.sha());
                boolean branchHasTests = b != null && b.commits().stream()
                        .map(bc -> ctx.facts().commit(bc.sha()).orElse(bc)).anyMatch(bc -> touchesTests(bc, tests));
                if (!branchHasTests) {
                    sink.finding(m, s, c.authoredAt(), "Commit " + type + " sửa " + code.size()
                            + " file code mà không có test trong commit" + (b != null ? " hay trong nhánh " + name(b) : ""),
                            Map.of("code", ContentRules.list(code), "subject", c.subject()));
                }
            }
        }

        private static boolean touchesTests(Commit c, List<Pattern> tests) {
            return c.changes().stream().anyMatch(f -> f.newBlob() != null && Globs.any(tests, f.path()));
        }

        private static String name(Branch b) {
            return b.name() != null ? b.name() : "(merge " + b.mergeCommit().substring(0, 7) + ")";
        }
    }

    /** {@code fix-storm}: ít nhất {@code min_count} commit sửa lỗi liên tiếp trên cùng một file trong {@code window_hours}. */
    public static final class FixStorm implements Rule {
        private final FileClassifier classifier = new FileClassifier();

        public String type() {
            return "fix-storm";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int min = spec.integer("min_count");
            Duration window = Duration.ofHours(spec.integer("window_hours"));
            Map<String, List<Commit>> byFile = new TreeMap<>();
            List<Commit> ordered = ctx.commits().stream().filter(c -> !c.merge())
                    .sorted(Comparator.comparing(Commit::authoredAt)).toList();
            for (Commit c : ordered) {
                for (FileChange f : c.changes()) {
                    if (classifier.classify(f.path(), f.binary()).kind() != FileKind.IGNORED) {
                        byFile.computeIfAbsent(f.path(), k -> new ArrayList<>()).add(c);
                    }
                }
            }
            Map<String, TreeSet<String>> stormFiles = new LinkedHashMap<>();
            Map<String, List<String>> stormCommits = new HashMap<>();
            byFile.forEach((path, commits) -> {
                int start = 0;
                for (int i = 0; i <= commits.size(); i++) {
                    boolean extend = i < commits.size() && fix(commits.get(i))
                            && (i == start || !Duration.between(commits.get(start).authoredAt(), commits.get(i).authoredAt())
                            .minus(window).isPositive());
                    if (extend) {
                        continue;
                    }
                    if (i - start >= min) {
                        Commit last = commits.get(i - 1);
                        stormFiles.computeIfAbsent(last.sha(), k -> new TreeSet<>()).add(path);
                        stormCommits.merge(last.sha(), commits.subList(start, i).stream().map(Commit::shortSha).toList(),
                                (a, b) -> a.size() >= b.size() ? a : b);
                    }
                    start = i < commits.size() && fix(commits.get(i)) ? i : i + 1;
                }
            });
            for (Commit c : ordered) {
                String m = ctx.memberOf(c.author());
                if (m == null || !fix(c)) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                if (stormFiles.containsKey(c.sha())) {
                    List<String> shas = stormCommits.get(c.sha());
                    sink.finding(m, s, c.authoredAt(), shas.size() + " commit sửa lỗi liên tiếp trên "
                            + String.join(", ", stormFiles.get(c.sha())) + " trong " + spec.integer("window_hours") + " giờ",
                            Map.of("files", String.join(", ", stormFiles.get(c.sha())), "commits", String.join(", ", shas)));
                }
            }
        }
    }

    /**
     * {@code deadline-cramming}: hơn {@code max_share} khối lượng việc của một người trong một chặng rơi vào
     * {@code hours} giờ trước mốc nộp. Khối lượng là điểm đóng góp khi có; không có thì dùng số dòng có nghĩa và ghi rõ.
     */
    public static final class DeadlineCramming implements Rule {
        private final FileClassifier classifier = new FileClassifier();

        public String type() {
            return "deadline-cramming";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<Instant> deadlines = spec.strings("deadlines").stream().map(Instant::parse).sorted().toList();
            Duration before = Duration.ofHours(spec.integer("hours"));
            double maxShare = spec.number("max_share");
            boolean byPoints = ctx.points().isPresent();
            Map<String, Map<Instant, double[]>> work = new TreeMap<>();
            Map<String, Instant> lastAt = new TreeMap<>();
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.merge()) {
                    continue;
                }
                Instant t = c.authoredAt();
                Instant deadline = deadlines.stream().filter(d -> !t.isAfter(d)).findFirst().orElse(null);
                if (deadline == null) {
                    continue;
                }
                double w = byPoints ? ctx.points().get().getOrDefault(c.sha(), 0.0) : lines(ctx, c);
                double[] acc = work.computeIfAbsent(m, k -> new TreeMap<>()).computeIfAbsent(deadline, k -> new double[2]);
                acc[0] += w;
                if (!t.isBefore(deadline.minus(before))) {
                    acc[1] += w;
                }
                lastAt.merge(m, t, (a, b) -> a.isAfter(b) ? a : b);
            }
            String measure = byPoints ? "điểm đóng góp" : "số dòng có nghĩa (chưa có điểm đóng góp)";
            work.forEach((m, periods) -> {
                if (periods.values().stream().allMatch(a -> a[0] <= 0)) {
                    return;
                }
                Subject s = Subject.member(m);
                sink.opportunity(m, s);
                List<String> crammed = new ArrayList<>();
                Instant at = null;
                for (var e : periods.entrySet()) {
                    double[] a = e.getValue();
                    if (a[0] > 0 && a[1] / a[0] > maxShare) {
                        crammed.add(e.getKey() + ": " + String.format(Locale.ROOT, "%.0f%%", 100 * a[1] / a[0]));
                        at = at == null ? e.getKey() : at;
                    }
                }
                if (!crammed.isEmpty()) {
                    sink.finding(m, s, at, "Dồn việc sát hạn nộp ở " + crammed.size() + " mốc (quá "
                            + String.format(Locale.ROOT, "%.0f%%", 100 * maxShare) + " việc của chặng trong "
                            + spec.integer("hours") + " giờ cuối)", Map.of("deadlines", String.join("; ", crammed),
                            "measure", measure));
                }
            });
        }

        private double lines(RuleContext ctx, Commit c) {
            double n = 0;
            for (FileChange f : c.changes()) {
                FileKind kind = classifier.classify(f.path(), f.binary()).kind();
                if (kind != FileKind.IGNORED && kind != FileKind.DATA) {
                    n += f.linesChanged();
                }
            }
            return n;
        }
    }

    /**
     * {@code ai-trace-required}: commit thêm hay sửa file cấu hình trợ lý AI (dấu hiệu người viết đang dùng AI) phải có
     * dòng ghi công khớp {@code trailer_pattern}, trừ khi chính trợ lý AI đứng tên tác giả hay đồng tác giả.
     */
    public static final class AiTrace implements Rule {
        public String type() {
            return "ai-trace-required";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Pattern trailer = Pattern.compile(spec.string("trailer_pattern"));
            for (Commit c : ctx.commits()) {
                String m = ctx.memberOf(c.author());
                if (m == null || c.merge()) {
                    continue;
                }
                TreeSet<String> configs = new TreeSet<>();
                TreeSet<String> agents = new TreeSet<>();
                for (FileChange f : c.changes()) {
                    if (f.newBlob() != null) {
                        AiAgents.config(f.path()).ifPresent(r -> {
                            configs.add(r.path());
                            agents.add(r.agent());
                        });
                    }
                }
                if (configs.isEmpty()) {
                    continue;
                }
                Subject s = Subject.commit(c.sha());
                sink.opportunity(m, s);
                boolean credited = TeamPatterns.find(trailer, c.message())
                        || !AiAgents.inCommit(c.author(), CoAuthors.parse(c.message()), c.message()).isEmpty();
                if (!credited) {
                    sink.finding(m, s, c.authoredAt(), "Commit sửa cấu hình " + String.join(", ", agents)
                            + " nhưng không ghi công AI", Map.of("configs", String.join(", ", configs), "subject", c.subject()));
                }
            }
        }
    }
}
