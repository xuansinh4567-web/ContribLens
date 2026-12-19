package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.GitBlame;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.git.Person;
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
        try (GitRepository repo = GitRepository.open(repoDir)) {
            List<CommitInfo> history = repo.history();
            List<String> notes = new ArrayList<>();

            List<Person> people = new ArrayList<>();
            for (CommitInfo c : history) {
                people.add(c.author());
                people.addAll(CoAuthors.parse(c.message()));
            }
            IdentityResolver identities = IdentityResolver.build(people, options.aliases(), options.mergeByName());
            notes.addAll(identities.notes());
            FileClassifier classifier = new FileClassifier(options.ignoreGlobs());

            CommitScorer scorer = new CommitScorer(repo, classifier, options.weights(),
                    options.refactorings() ? new RefactoringDetector() : null);
            List<CommitReport> commits = new ArrayList<>();
            for (CommitInfo c : history) {
                Member author = identities.resolve(c.author());
                List<String> coAuthors = CoAuthors.parse(c.message()).stream()
                        .map(identities::resolve).map(Member::id)
                        .filter(id -> !id.equals(author.id())).distinct().toList();

                CommitScorer.Scored scored = scorer.score(c);
                commits.add(new CommitReport(c.sha(), author.id(), coAuthors, c.authoredAt(), c.subject(),
                        c.isMerge(), options.inWindow(c.authoredAt()), scored.files(), scored.contribution(),
                        scored.reasons(), scored.refactorings()));
            }
            Reverts.apply(commits, history);

            Map<String, long[]> baseline = new HashMap<>(); // commits, lines, blame lines
            Map<String, Contribution> contributions = new HashMap<>();
            for (CommitReport report : commits) {
                if (report.inWindow() && !report.merge()) {
                    long[] b = baseline.computeIfAbsent(report.memberId(), k -> new long[3]);
                    b[0]++;
                    b[1] += report.linesChanged();
                    List<String> credited = report.creditedIds();
                    Contribution share = report.contribution().times(1.0 / credited.size());
                    for (String id : credited) {
                        contributions.merge(id, share, Contribution::plus);
                    }
                }
            }

            Map<String, Long> surviving = new HashMap<>();
            boolean blameAvailable = false;
            if (options.blame()) {
                if (repo.workTree() != null && GitBlame.available()) {
                    blameAvailable = true;
                    GitBlame blame = new GitBlame(repo.workTree());
                    String head = repo.head();
                    for (GitRepository.TrackedFile f : repo.filesAtHead()) {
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
                } else {
                    notes.add("Không chạy được git blame (không có git dòng lệnh hoặc repo bare): bỏ qua các chỉ số dựa trên blame.");
                }
            }

            List<MemberReport> members = new ArrayList<>();
            for (var e : identities.identities().entrySet()) {
                long[] b = baseline.getOrDefault(e.getKey().id(), new long[3]);
                members.add(new MemberReport(e.getKey(), List.copyOf(e.getValue()), new Baselines(b[0], b[1], b[2]),
                        contributions.getOrDefault(e.getKey().id(), Contribution.ZERO),
                        surviving.getOrDefault(e.getKey().id(), 0L)));
            }
            return new AnalysisReport(AnalysisReport.ALGORITHM_VERSION, options.weights(), repoDir.toAbsolutePath().normalize().toString(),
                    repo.head(), Instant.now(), options.since(), options.until(), blameAvailable,
                    members, commits, notes);
        }
    }
}
