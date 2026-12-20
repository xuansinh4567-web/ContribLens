package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

            CommitScorer scorer = new CommitScorer(repo, classifier, options.weights(),
                    options.refactorings() ? new RefactoringDetector() : null, FileMoves.find(history, repo, classifier));
            List<CommitReport> commits = new ArrayList<>();
            Map<String, String> aiConfig = new java.util.LinkedHashMap<>(); // gốc cấu hình AI → ai thêm, khi nào
            progress.start("Chấm điểm từng commit", history.size());
            for (CommitInfo c : history) {
                progress.advance();
                Member author = identities.resolve(c.author());
                List<Person> coPeople = CoAuthors.parse(c.message());
                // Trợ lý AI đồng tác giả không được chia điểm: commit được đánh dấu "có AI" thay vào đó.
                List<String> coAuthors = coPeople.stream()
                        .map(identities::resolve).filter(m -> !m.ai()).map(Member::id)
                        .filter(id -> !id.equals(author.id())).distinct().toList();
                List<String> agents = List.copyOf(AiAgents.inCommit(c.author(), coPeople, c.message()));

                CommitScorer.Scored scored = scorer.score(c, author.id());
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
            double rm = scorer.refactoringSeconds();
            double scoring = (System.nanoTime() - t) / 1e9;
            timings.put("Chấm điểm (AST)", round(scoring - rm));
            if (options.refactorings()) {
                timings.put("RefactoringMiner", round(rm));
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
                if (report.inWindow() && !report.merge()) {
                    long[] b = baseline.computeIfAbsent(report.memberId(), k -> new long[3]);
                    b[0]++;
                    b[1] += report.linesChanged();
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
                    for (GitRepository.TrackedFile f : files) {
                        progress.advance();
                        if (f.binary()) {
                            continue;
                        }
                        for (GitBlame.Line line : blame.blame(head, f.path(), false)) {
                            baseline.computeIfAbsent(identities.resolve(line.author()).id(), k -> new long[3])[2]++;
                        }
                        FileKind kind = classifier.classify(f.path(), false, repo.read(f.blob())).kind();
                        if (kind.isCode()) {
                            for (GitBlame.Line line : blame.blame(head, f.path(), true)) {
                                if (Survival.counts(line.content())) {
                                    surviving.merge(identities.resolve(line.author()).id(), 1L, Long::sum);
                                }
                            }
                        }
                    }
                    t = lap(timings, "git blame", t, progress);
                } else {
                    notes.add("Không chạy được git blame (không có git dòng lệnh hoặc repo bare): bỏ qua các chỉ số dựa trên blame.");
                }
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
