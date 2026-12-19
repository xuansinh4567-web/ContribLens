package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitBlame;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.git.Person;
import com.contriblens.core.identity.CoAuthors;
import com.contriblens.core.identity.IdentityResolver;
import com.contriblens.core.identity.Member;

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

            Map<String, long[]> baseline = new HashMap<>(); // commits, lines, blame lines
            List<CommitReport> commits = new ArrayList<>();
            for (CommitInfo c : history) {
                Member author = identities.resolve(c.author());
                List<String> coAuthors = CoAuthors.parse(c.message()).stream()
                        .map(identities::resolve).map(Member::id)
                        .filter(id -> !id.equals(author.id())).distinct().toList();
                boolean inWindow = options.inWindow(c.authoredAt());

                List<FileReport> files = new ArrayList<>();
                for (FileChange f : c.changes()) {
                    FileClassifier.FileClass fc = classify(repo, classifier, f);
                    files.add(new FileReport(f.path(), f.type() == FileChange.Type.RENAME ? f.oldPath() : null,
                            fc.kind(), fc.reason(), f.linesAdded(), f.linesDeleted()));
                }
                CommitReport report = new CommitReport(c.sha(), author.id(), coAuthors, c.authoredAt(), c.subject(),
                        c.isMerge(), inWindow, files);
                commits.add(report);

                if (inWindow && !c.isMerge()) {
                    long[] b = baseline.computeIfAbsent(author.id(), k -> new long[3]);
                    b[0]++;
                    b[1] += report.linesChanged();
                }
            }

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
                    }
                } else {
                    notes.add("Không chạy được git blame (không có git dòng lệnh hoặc repo bare): bỏ qua các chỉ số dựa trên blame.");
                }
            }

            List<MemberReport> members = new ArrayList<>();
            for (var e : identities.identities().entrySet()) {
                long[] b = baseline.getOrDefault(e.getKey().id(), new long[3]);
                members.add(new MemberReport(e.getKey(), List.copyOf(e.getValue()), new Baselines(b[0], b[1], b[2])));
            }
            return new AnalysisReport(AnalysisReport.ALGORITHM_VERSION, repoDir.toAbsolutePath().normalize().toString(),
                    repo.head(), Instant.now(), options.since(), options.until(), blameAvailable,
                    members, commits, notes);
        }
    }

    /** Phân loại theo đường dẫn; chỉ đọc nội dung khi cần nhận ra file sinh tự động hoặc đã nén. */
    private static FileClassifier.FileClass classify(GitRepository repo, FileClassifier classifier, FileChange f) {
        FileClassifier.FileClass byPath = classifier.classify(f.path(), f.binary());
        if (byPath.kind() == FileKind.IGNORED || f.newBlob() == null) {
            return byPath;
        }
        return classifier.classify(f.path(), false, repo.read(f.newBlob()));
    }
}
