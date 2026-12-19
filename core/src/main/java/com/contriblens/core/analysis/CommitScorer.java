package com.contriblens.core.analysis;

import com.contriblens.core.ast.JavaDiffer;
import com.contriblens.core.ast.JavaFileDiff;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Tính điểm từng file và cả commit. */
final class CommitScorer {

    private final GitRepository repo;
    private final FileClassifier classifier;
    private final Weights weights;
    private final JavaDiffer differ = new JavaDiffer();

    CommitScorer(GitRepository repo, FileClassifier classifier, Weights weights) {
        this.repo = repo;
        this.classifier = classifier;
        this.weights = weights;
    }

    /** Kết quả chấm một commit: các file và lý do điều chỉnh. */
    record Scored(List<FileReport> files, Contribution contribution, List<String> reasons) {
    }

    Scored score(CommitInfo c) {
        List<FileReport> files = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        Contribution total = Contribution.ZERO;
        for (FileChange f : c.changes()) {
            FileReport r = scoreFile(f);
            files.add(r);
            total = total.plus(r.contribution());
        }
        return new Scored(files, total, reasons);
    }

    private FileReport scoreFile(FileChange f) {
        String oldPath = f.type() == FileChange.Type.RENAME ? f.oldPath() : null;
        FileClassifier.FileClass fc = classifier.classify(f.path(), f.binary());
        if (fc.kind() != FileKind.IGNORED && f.newBlob() != null) {
            fc = classifier.classify(f.path(), false, repo.read(f.newBlob()));
        }
        if (fc.kind() == FileKind.IGNORED) {
            return FileReport.ignored(f.path(), oldPath, fc.kind(), fc.reason(), f.linesAdded(), f.linesDeleted());
        }
        if (fc.kind() == FileKind.JAVA || fc.kind() == FileKind.JAVA_TEST) {
            boolean test = fc.kind() == FileKind.JAVA_TEST;
            JavaFileDiff d = differ.diff(repo.read(f.oldBlob()), repo.read(f.newBlob()), test);
            if (!d.parseFailed()) {
                Map<UnitKind, Integer> counts = d.counts();
                double code = 0;
                for (var e : counts.entrySet()) {
                    if (e.getKey() != UnitKind.JAVADOC) {
                        code += weights.of(e.getKey()) * e.getValue();
                    }
                }
                double docs = weights.javadoc() * counts.getOrDefault(UnitKind.JAVADOC, 0);
                Contribution c = test ? new Contribution(0, code, docs) : new Contribution(code, 0, docs);
                return new FileReport(f.path(), oldPath, fc.kind(), null, f.linesAdded(), f.linesDeleted(),
                        counts, 0, false, false, c);
            }
        }
        int lines = repo.normalizedLinesChanged(f.oldBlob(), f.newBlob());
        Contribution c = switch (fc.kind()) {
            case JAVA, OTHER_CODE -> new Contribution(weights.otherCodeLine() * lines, 0, 0);
            case JAVA_TEST, OTHER_TEST -> new Contribution(0, weights.otherCodeLine() * lines, 0);
            case CONFIG -> new Contribution(weights.configLine() * lines, 0, 0);
            case DOC -> new Contribution(0, 0, weights.docLine() * lines);
            case IGNORED -> Contribution.ZERO;
        };
        boolean javaFailed = fc.kind() == FileKind.JAVA || fc.kind() == FileKind.JAVA_TEST;
        return new FileReport(f.path(), oldPath, fc.kind(), null, f.linesAdded(), f.linesDeleted(),
                Map.of(), lines, true, javaFailed, c);
    }
}
