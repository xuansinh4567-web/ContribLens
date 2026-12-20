package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.GitBlame;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.git.Person;
import com.contriblens.core.identity.AiAgents;
import com.contriblens.core.identity.CoAuthors;
import com.contriblens.core.identity.IdentityResolver;
import com.contriblens.core.identity.Member;
import com.contriblens.core.refactoring.RefactoringDetector;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Chạy toàn bộ phép đo trên một repo. */
public final class Analyzer {

    private final AnalysisOptions options;

    public Analyzer(AnalysisOptions options) {
        this.options = options;
    }

    public AnalysisReport analyze(Path repoDir) throws IOException {
        Progress progress = options.progress();
        Map<String, Double> timings = new java.util.LinkedHashMap<>();
        try (GitRepository repo = GitRepository.open(repoDir)) {
            List<String> notes = new ArrayList<>();
            GitRepository.Target target = repo.resolveTarget(options.branch());
            String current = repo.currentBranch();
            if (current != null && !target.name().equals(current) && !target.name().endsWith("/" + current)
                    && !target.commit().equals(current) && !"HEAD".equals(target.name())) {
                notes.add("Thư mục làm việc đang ở nhánh " + current + "; báo cáo phân tích nhánh " + target.name()
                        + ". Dùng --branch để chọn nhánh khác.");
            }

            long t = System.nanoTime();
            progress.start("Đọc lịch sử commit", -1);
            List<CommitInfo> history = repo.history(target.commit());
            t = lap(timings, "Đọc lịch sử và diff", t, progress);

            List<Person> people = new ArrayList<>();
            for (CommitInfo c : history) {
                people.add(c.author());
                people.addAll(CoAuthors.parse(c.message()));
            }
            IdentityResolver identities = IdentityResolver.build(people, options.aliases(), options.mergeByName());
            notes.addAll(identities.notes());
            FileClassifier classifier = new FileClassifier(options.ignoreGlobs());
            ResultCache cache = options.cacheDir() == null ? ResultCache.disabled()
                    : ResultCache.open(options.cacheDir(), repoDir);
            if (cache.loadError() != null) {
                notes.add("Không đọc được bộ nhớ đệm " + cache.file() + " (" + cache.loadError() + "): mọi thứ được tính lại.");
            }

            CommitScorer scorer = new CommitScorer(repo, classifier, options.weights(),
                    options.refactorings() ? RefactoringDetector::new : null, FileMoves.find(history, repo, classifier),
                    cache);
            List<CommitReport> commits = new ArrayList<>();
            Map<String, String> aiConfig = new java.util.LinkedHashMap<>(); // gốc cấu hình AI → ai thêm, khi nào
            progress.start("Chấm điểm từng commit", history.size());
            // ForkJoinPool: trong một commit, các file được diff song song trên cùng nhóm luồng (parallelStream), và luồng
            // đang chờ việc con thì làm hộ việc khác thay vì đứng yên.
            ForkJoinPool pool = new ForkJoinPool(THREADS);
            Deque<Future<CommitScorer.Prepared>> ahead = new ArrayDeque<>();
            int submitted = 0;
            try {
            for (CommitInfo c : history) {
                while (submitted < history.size() && ahead.size() < THREADS * LOOKAHEAD_PER_THREAD) {
                    CommitInfo next = history.get(submitted++);
                    ahead.add(pool.submit(() -> scorer.prepare(next)));
                }
                CommitScorer.Prepared prepared = await(ahead.poll());
                progress.advance();
                Member author = identities.resolve(c.author());
                List<Person> coPeople = CoAuthors.parse(c.message());
                // Trợ lý AI đồng tác giả không được chia điểm: commit được đánh dấu "có AI" thay vào đó.
                List<String> coAuthors = coPeople.stream()
                        .map(identities::resolve).filter(m -> !m.ai()).map(Member::id)
                        .filter(id -> !id.equals(author.id())).distinct().toList();
                List<String> agents = List.copyOf(AiAgents.inCommit(c.author(), coPeople, c.message()));

                CommitScorer.Scored scored = scorer.finish(prepared, author.id());
                commits.add(new CommitReport(c.sha(), author.id(), coAuthors, c.authoredAt(), c.subject(),
                        c.isMerge(), options.inWindow(c.authoredAt()), scored.files(), scored.contribution(),
                        scored.reasons(), scored.refactorings(), agents));
                for (var change : c.changes()) {
                    if (change.newPath() != null) {
                        AiAgents.configRoot(change.newPath()).ifPresent(root -> aiConfig.putIfAbsent(root,
                                author.displayName() + " ngày " + java.time.LocalDate.ofInstant(c.authoredAt(),
                                        java.time.ZoneId.systemDefault()) + " (commit " + c.shortSha() + ")"));
                    }
                }
            }
            } finally {
                pool.shutdownNow();
            }
            double rm = scorer.refactoringSeconds();
            double scoring = (System.nanoTime() - t) / 1e9;
            timings.put("Chấm điểm", round(scoring));
            if (options.refactorings()) {
                timings.put("RefactoringMiner (cộng các luồng)", round(rm));
            }
            progress.finish(scoring);
            t = System.nanoTime();
            boolean anyAi = commits.stream().anyMatch(c -> !c.aiAgents().isEmpty());
            if (!aiConfig.isEmpty()) {
                notes.add("Repo có file cấu hình trợ lý AI, dấu hiệu nhóm có dùng AI khi viết code: "
                        + aiConfig.entrySet().stream().map(e -> e.getKey() + " (thêm bởi " + e.getValue() + ")")
                        .collect(java.util.stream.Collectors.joining("; ")) + ".");
            }
            if (!anyAi) {
                notes.add("Không commit nào có dấu vết trợ lý AI (tác giả, Co-authored-by hay dòng \"Generated with\"). "
                        + "Điều này không chứng minh nhóm không dùng AI: dấu vết chỉ có khi công cụ AI tự ghi và không bị xóa.");
            }
            Reverts.apply(commits, history);

            Map<String, long[]> baseline = new HashMap<>(); // commits, lines, blame lines
            Map<String, Contribution> contributions = new HashMap<>();
            Map<String, Contribution> aiAssisted = new HashMap<>();
            for (CommitReport report : commits) {
                if (report.inWindow()) {
                    // Số commit và số dòng (các cách đo đối chứng) không tính merge, như git log --numstat. Điểm thì có:
                    // merge commit chỉ được điểm cho phần tự viết khi giải quyết conflict.
                    if (!report.merge()) {
                        long[] b = baseline.computeIfAbsent(report.memberId(), k -> new long[3]);
                        b[0]++;
                        b[1] += report.linesChanged();
                    }
                    List<String> credited = report.creditedIds();
                    Contribution share = report.contribution().times(1.0 / credited.size());
                    for (String id : credited) {
                        contributions.merge(id, share, Contribution::plus);
                        if (!report.aiAgents().isEmpty()) {
                            aiAssisted.merge(id, share, Contribution::plus);
                        }
                    }
                }
            }

            Map<String, Long> surviving = new HashMap<>();
            boolean blameAvailable = false;
            if (options.blame()) {
                if (repo.workTree() != null && GitBlame.available()) {
                    blameAvailable = true;
                    GitBlame blame = new GitBlame(repo.workTree());
                    String head = target.commit();
                    List<GitRepository.TrackedFile> files = repo.filesAt(head);
                    progress.start("git blame", files.size());
                    // Mỗi file một tiến trình git blame, chạy song song; kết quả được cộng theo đúng thứ tự file.
                    ExecutorService blamers = Executors.newFixedThreadPool(THREADS, daemon("contriblens-blame"));
                    try {
                        List<Future<ResultCache.BlameCounts>> blamed = new ArrayList<>();
                        for (GitRepository.TrackedFile f : files) {
                            blamed.add(f.binary() ? null : blamers.submit(() -> blame(blame, head, f, repo, classifier, cache)));
                        }
                        for (Future<ResultCache.BlameCounts> future : blamed) {
                            progress.advance();
                            if (future == null) {
                                continue;
                            }
                            ResultCache.BlameCounts b = await(future);
                            b.lines().forEach((person, n) ->
                                    baseline.computeIfAbsent(identities.resolve(person).id(), k -> new long[3])[2] += n);
                            b.surviving().forEach((person, n) ->
                                    surviving.merge(identities.resolve(person).id(), n, Long::sum));
                        }
                    } finally {
                        blamers.shutdownNow();
                    }
                    t = lap(timings, "git blame", t, progress);
                } else {
                    notes.add("Không chạy được git blame (không có git dòng lệnh hoặc repo bare): bỏ qua các chỉ số dựa trên blame.");
                }
            }

            if (cache.enabled()) {
                if (cache.hits() > 0) {
                    notes.add("Dùng lại " + cache.hits() + " kết quả diff và RefactoringMiner đã lưu từ lần chạy trước, tính mới "
                            + cache.misses() + ". Kết quả lưu theo nội dung file nên không phụ thuộc lần chạy.");
                }
                try {
                    cache.save(target.commit());
                } catch (IOException e) {
                    notes.add("Không ghi được bộ nhớ đệm " + cache.file() + ": " + e.getMessage());
                }
                t = lap(timings, "Ghi bộ nhớ đệm", t, Progress.NONE);
            }

            List<MemberReport> members = new ArrayList<>();
            for (var e : identities.identities().entrySet()) {
                long[] b = baseline.getOrDefault(e.getKey().id(), new long[3]);
                members.add(new MemberReport(e.getKey(), List.copyOf(e.getValue()), new Baselines(b[0], b[1], b[2]),
                        contributions.getOrDefault(e.getKey().id(), Contribution.ZERO),
                        aiAssisted.getOrDefault(e.getKey().id(), Contribution.ZERO),
                        surviving.getOrDefault(e.getKey().id(), 0L)));
            }
            return new AnalysisReport(AnalysisReport.ALGORITHM_VERSION, options.weights(), repoDir.toAbsolutePath().normalize().toString(),
                    target.commit(), Instant.now(), options.since(), options.until(), blameAvailable,
                    members, commits, notes, target.name(), timings);
        }
    }

    /**
     * Blame một file, đã đếm theo tác giả git: số dòng theo git blame thường, và nếu file là code thì số dòng code có
     * nghĩa còn sống (blame bỏ qua khoảng trắng, theo dấu code di chuyển). Lấy từ cache nếu đầu nhánh chưa đổi.
     */
    private static ResultCache.BlameCounts blame(GitBlame blame, String head, GitRepository.TrackedFile f,
                                                 GitRepository repo, FileClassifier classifier, ResultCache cache) {
        boolean code = classifier.classify(f.path(), false, repo.read(f.blob())).kind().isCode();
        String key = ResultCache.blameKey(head, f.path());
        ResultCache.BlameCounts cached = cache.blame(key);
        if (cached != null && (cached.code() || !code)) {
            return code ? cached : new ResultCache.BlameCounts(cached.lines(), Map.of(), false);
        }
        Map<Person, Long> lines = new java.util.LinkedHashMap<>();
        for (GitBlame.Line line : blame.blame(head, f.path(), false)) {
            lines.merge(line.author(), 1L, Long::sum);
        }
        Map<Person, Long> surviving = new java.util.LinkedHashMap<>();
        if (code) {
            for (GitBlame.Line line : blame.blame(head, f.path(), true)) {
                if (Survival.counts(line.content())) {
                    surviving.merge(line.author(), 1L, Long::sum);
                }
            }
        }
        ResultCache.BlameCounts counts = new ResultCache.BlameCounts(lines, surviving, code);
        cache.putBlame(key, counts);
        return counts;
    }

    /** Số luồng chạy song song phần chấm điểm và git blame. */
    static final int THREADS = Math.max(1, Integer.getInteger("contriblens.threads", Runtime.getRuntime().availableProcessors()));
    /** Mỗi luồng chuẩn bị trước tối đa chừng này commit, để không giữ quá nhiều kết quả trong bộ nhớ. */
    private static final int LOOKAHEAD_PER_THREAD = 16;

    /** Luồng nền: không giữ chương trình chạy khi luồng chính đã xong hoặc gặp lỗi. */
    static ThreadFactory daemon(String name) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    /** Chờ kết quả, đưa lỗi của luồng con ra như thể nó xảy ra ở đây. */
    static <T> T await(Future<T> f) {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private static long lap(Map<String, Double> timings, String stage, long start, Progress progress) {
        double seconds = (System.nanoTime() - start) / 1e9;
        timings.put(stage, round(seconds));
        progress.finish(seconds);
        return System.nanoTime();
    }

    private static double round(double seconds) {
        return Math.round(seconds * 10) / 10.0;
    }
}
