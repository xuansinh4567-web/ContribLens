package com.contriblens.core.analysis;

import com.contriblens.core.ast.JavaDiffer;
import com.contriblens.core.ast.FileDiff;
import com.contriblens.core.ast.MethodBody;
import com.contriblens.core.ast.Renames;
import com.contriblens.core.ast.ScriptDiffer;
import com.contriblens.core.ast.SyntaxLanguage;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.refactoring.RefactoringDetector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tính điểm từng file và cả commit. Giữ trạng thái giữa các commit (chỉ mục thân method đã từng có)
 * nên phải được gọi theo thứ tự thời gian.
 */
final class CommitScorer {

    /** Thân method ngắn hơn ngưỡng này (số câu lệnh) không bị coi là nhân bản: quá dễ trùng một cách tự nhiên. */
    static final int MIN_DUPLICATE_STATEMENTS = 3;

    private final GitRepository repo;
    private final FileClassifier classifier;
    private final Weights weights;
    private final RefactoringDetector refactorings;
    private final FileMoves moves;
    private long refactoringNanos;
    private final JavaDiffer differ = new JavaDiffer();
    private final ScriptDiffer scriptDiffer = new ScriptDiffer();
    private final Set<Long> knownBodies = new HashSet<>();

    /**
     * @param refactorings bộ phát hiện refactoring, hoặc {@code null} để bỏ qua bước này
     * @param moves file di chuyển mà git không nhận ra, xem {@link FileMoves}
     */
    CommitScorer(GitRepository repo, FileClassifier classifier, Weights weights, RefactoringDetector refactorings,
                 FileMoves moves) {
        this.repo = repo;
        this.classifier = classifier;
        this.weights = weights;
        this.refactorings = refactorings;
        this.moves = moves;
    }

    /** Tổng thời gian đã dành cho RefactoringMiner, tính bằng giây. */
    double refactoringSeconds() {
        return refactoringNanos / 1e9;
    }

    /** Kết quả chấm một commit. */
    record Scored(List<FileReport> files, Contribution contribution, List<String> reasons, List<String> refactorings) {
    }

    /**
     * Một file có cây cú pháp đang chờ chấm.
     *
     * @param language ngôn ngữ ngoài Java, hoặc {@code null} với file Java
     */
    private record SyntaxFile(FileChange change, FileClassifier.FileClass fc, SyntaxLanguage language,
                            String before, String after) {
        boolean java() {
            return language == null;
        }

        boolean test() {
            return fc.kind().isTest();
        }
    }

    Scored score(CommitInfo c) {
        List<String> reasons = new ArrayList<>();
        Map<FileChange, FileReport> done = new LinkedHashMap<>();
        List<SyntaxFile> java = new ArrayList<>();
        List<String> movedAway = new ArrayList<>();
        List<String> movedIn = new ArrayList<>();
        for (FileChange change : c.changes()) {
            FileChange f = change;
            if (f.type() == FileChange.Type.DELETE) {
                var to = moves.deletedTo(c.sha(), f.oldPath());
                if (to.isPresent()) {
                    done.put(f, new FileReport(f.path(), null, classify(f).kind(), null, f.linesAdded(),
                            f.linesDeleted(), Map.of(), 0, false, false, Contribution.ZERO));
                    movedAway.add(f.oldPath() + " → " + to.get().newPath());
                    continue;
                }
            } else if (f.type() == FileChange.Type.ADD) {
                var from = moves.addedFrom(c.sha(), f.newPath());
                if (from.isPresent()) {
                    FileMoves.Move m = from.get();
                    f = new FileChange(FileChange.Type.RENAME, m.oldPath(), f.newPath(), m.oldBlob(), f.newBlob(),
                            f.linesAdded(), f.linesDeleted(), f.binary());
                    movedIn.add(m.oldPath() + " → " + m.newPath() + (m.deleteSha().equals(c.sha()) ? ""
                            : " (bản cũ bị xóa " + (m.deletedAt().isBefore(m.addedAt()) ? "trước" : "sau") + " "
                            + (m.days() == 0 ? "trong cùng ngày" : m.days() + " ngày") + ")"));
                }
            }
            FileClassifier.FileClass fc = classify(f);
            boolean isJava = fc.kind() == FileKind.JAVA || fc.kind() == FileKind.JAVA_TEST;
            SyntaxLanguage language = fc.kind() == FileKind.OTHER_CODE || fc.kind() == FileKind.OTHER_TEST
                    ? SyntaxLanguage.forPath(f.path()).orElse(null) : null;
            if (isJava || language != null) {
                java.add(new SyntaxFile(f, fc, language, repo.read(f.oldBlob()), repo.read(f.newBlob())));
                done.put(f, null); // giữ thứ tự file
            } else {
                done.put(f, scoreByLines(f, fc, false));
            }
        }

        // Refactoring: chỉ đưa file Java đã đổi vào RefactoringMiner.
        RefactoringDetector.Result found = RefactoringDetector.Result.NONE;
        if (refactorings != null && !c.isMerge() && java.stream().anyMatch(SyntaxFile::java)) {
            Map<String, String> before = new LinkedHashMap<>();
            Map<String, String> after = new LinkedHashMap<>();
            for (SyntaxFile j : java) {
                if (!j.java()) {
                    continue;
                }
                if (j.change().oldPath() != null) before.put(j.change().oldPath(), j.before());
                if (j.change().newPath() != null) after.put(j.change().newPath(), j.after());
            }
            long t0 = System.nanoTime();
            found = refactorings.detect(before, after);
            refactoringNanos += System.nanoTime() - t0;
            if (found.error() != null) {
                reasons.add("RefactoringMiner lỗi, bỏ qua bước nhận diện refactoring: " + found.error());
            }
        }
        Renames renames = found.renames();

        // Diff cây cú pháp từng file (Java, JavaScript, TypeScript, CSS).
        Map<SyntaxFile, FileDiff> diffs = new LinkedHashMap<>();
        Set<Long> removedHere = new HashSet<>();
        for (SyntaxFile j : java) {
            FileDiff d = j.java()
                    ? differ.diff(j.before(), j.after(), j.test(), renames)
                    : scriptDiffer.diff(j.language(), j.before(), j.after(), j.test());
            diffs.put(j, d);
            d.removedMethods().forEach(m -> removedHere.add(m.hash()));
        }
        Set<Long> addedHere = new HashSet<>();
        diffs.values().forEach(d -> d.addedMethods().forEach(m -> addedHere.add(m.hash())));

        // Method chỉ chuyển chỗ trong commit, và method chép lại thân của method đã có.
        Set<String> movedNames = new LinkedHashSet<>();
        Set<String> duplicatedNames = new LinkedHashSet<>();
        for (var e : diffs.entrySet()) {
            FileDiff d = e.getValue();
            Set<String> moved = new HashSet<>();
            Set<String> duplicated = new HashSet<>();
            for (MethodBody m : d.addedMethods()) {
                if (removedHere.contains(m.hash())) {
                    moved.add(m.owner());
                } else if (m.statements() >= MIN_DUPLICATE_STATEMENTS && knownBodies.contains(m.hash())) {
                    duplicated.add(m.owner());
                }
            }
            for (MethodBody m : d.removedMethods()) {
                if (addedHere.contains(m.hash())) {
                    moved.add(m.owner());
                }
            }
            d = d.reclassify(moved, UnitKind.MOVED).reclassify(duplicated, UnitKind.DUPLICATE);
            e.setValue(d);
            movedNames.addAll(moved);
            duplicatedNames.addAll(duplicated);
        }
        diffs.values().forEach(d -> d.addedMethods().forEach(m -> knownBodies.add(m.hash())));

        for (var e : diffs.entrySet()) {
            done.put(e.getKey().change(), scoreSyntax(e.getKey(), e.getValue()));
        }

        List<FileReport> files = new ArrayList<>(done.values());
        Contribution total = Contribution.ZERO;
        for (FileReport f : files) {
            total = total.plus(f.contribution());
        }

        if (found.creditable() > 0) {
            double credit = Math.min(weights.refactoringCapPerCommit(), weights.refactoring() * found.creditable());
            total = total.plus(new Contribution(credit, 0, 0, 0));
            reasons.add(found.creditable() + " refactoring đổi tên/di chuyển được tính " + fmt(credit)
                    + " điểm; các chỗ sửa chỉ do đổi tên không tính thêm");
        }
        if (!movedIn.isEmpty()) {
            reasons.add("File chuyển từ chỗ khác, chỉ tính phần khác với bản cũ: " + String.join(", ", movedIn));
        }
        if (!movedAway.isEmpty()) {
            reasons.add("Xóa file đã chuyển sang chỗ khác, không tính điểm: " + String.join(", ", movedAway));
        }
        if (!movedNames.isEmpty()) {
            reasons.add("Chỉ di chuyển, không tính điểm: " + String.join(", ", movedNames));
        }
        if (!duplicatedNames.isEmpty()) {
            reasons.add("Thân hàm trùng với hàm đã có, tính hệ số " + fmt(weights.duplicate()) + ": "
                    + String.join(", ", duplicatedNames));
        }
        return new Scored(files, total, reasons, found.refactorings());
    }

    private FileClassifier.FileClass classify(FileChange f) {
        FileClassifier.FileClass fc = classifier.classify(f.path(), f.binary());
        if (fc.kind() != FileKind.IGNORED && f.newBlob() != null) {
            fc = classifier.classify(f.path(), false, repo.read(f.newBlob()));
        }
        return fc;
    }

    private FileReport scoreSyntax(SyntaxFile j, FileDiff d) {
        if (d.parseFailed()) {
            return scoreByLines(j.change(), j.fc(), true);
        }
        Map<UnitKind, Integer> counts = d.counts();
        boolean test = j.test();
        double code = 0;
        double ui = 0;
        for (var e : counts.entrySet()) {
            if (e.getKey() == UnitKind.JAVADOC) {
                continue;
            }
            double points = weights.of(e.getKey()) * e.getValue();
            if (e.getKey().ui() && !test) {
                ui += points;
            } else {
                code += points;
            }
        }
        double docs = weights.javadoc() * counts.getOrDefault(UnitKind.JAVADOC, 0);
        Contribution c = test ? new Contribution(0, code, docs, 0) : new Contribution(code, 0, docs, ui);
        FileChange f = j.change();
        return new FileReport(f.path(), oldPath(f), j.fc().kind(), null, f.linesAdded(), f.linesDeleted(),
                counts, 0, false, false, c);
    }

    private FileReport scoreByLines(FileChange f, FileClassifier.FileClass fc, boolean parseFailed) {
        if (fc.kind() == FileKind.IGNORED) {
            return FileReport.ignored(f.path(), oldPath(f), fc.kind(), fc.reason(), f.linesAdded(), f.linesDeleted());
        }
        FileKind kind = fc.kind();
        int lines;
        int data = 0;
        if (kind == FileKind.DATA) {
            lines = 0;
            data = repo.normalizedLinesChanged(f.oldBlob(), f.newBlob());
        } else if (kind.isCode() && sql(f.path())) {
            boolean seed = SqlScript.seedFile(f.path());
            SqlScript.Lines before = SqlScript.lines(repo.read(f.oldBlob()), seed);
            SqlScript.Lines after = SqlScript.lines(repo.read(f.newBlob()), seed);
            int[] split = repo.normalizedLinesChanged(f.oldBlob(), f.newBlob(), before::classOf, after::classOf, 3);
            lines = split[SqlScript.CODE];
            data = split[SqlScript.DATA_LINE];
        } else {
            lines = repo.normalizedLinesChanged(f.oldBlob(), f.newBlob());
        }
        double code = weights.otherCodeLine() * lines + weights.data() * data;
        Contribution c = switch (kind) {
            case JAVA, OTHER_CODE -> stylesheet(f.path())
                    ? new Contribution(0, 0, 0, weights.style() * lines)
                    : new Contribution(code, 0, 0, 0);
            case JAVA_TEST, OTHER_TEST -> new Contribution(0, code, 0, 0);
            case CONFIG -> new Contribution(weights.configLine() * lines, 0, 0, 0);
            case DOC -> new Contribution(0, 0, weights.docLine() * lines, 0);
            case DATA -> new Contribution(weights.data() * data, 0, 0, 0);
            case IGNORED -> Contribution.ZERO;
        };
        Map<UnitKind, Integer> units = data > 0 ? Map.of(UnitKind.DATA, data) : Map.of();
        return new FileReport(f.path(), oldPath(f), kind, null, f.linesAdded(), f.linesDeleted(),
                units, lines, lines > 0 || data == 0, parseFailed, c);
    }

    /**
     * File SQL: dòng thuộc câu lệnh INSERT, REPLACE, COPY (và mọi câu lệnh sửa dữ liệu trong file seed) là dữ liệu,
     * dòng chỉ có comment không tính, xem {@link SqlScript}.
     */
    static boolean sql(String path) {
        return path.toLowerCase(java.util.Locale.ROOT).endsWith(".sql");
    }

    /**
     * File định kiểu (CSS, SCSS, Sass, Less). Khi không có cây cú pháp (SCSS, hoặc CSS lỗi cú pháp),
     * mỗi dòng được tính như một khai báo CSS, vào chiều Giao diện.
     */
    static boolean stylesheet(String path) {
        String name = path.toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".css") || name.endsWith(".scss") || name.endsWith(".sass") || name.endsWith(".less");
    }

    private static String oldPath(FileChange f) {
        return f.type() == FileChange.Type.RENAME ? f.oldPath() : null;
    }

    static String fmt(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(java.util.Locale.ROOT, "%.2f", v);
    }
}
