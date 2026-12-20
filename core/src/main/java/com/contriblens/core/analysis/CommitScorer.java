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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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

    /** Cửa sổ của trần viết lại liên tục. */
    static final Duration CHURN_WINDOW = Duration.ofDays(14);
    /**
     * Khi điểm đã nhận còn dưới mức này nhân số dòng của bản lớn nhất thì chưa tính kích thước thật của file (tốn một
     * lần diff cả file): code viết mới thường được khoảng 0,3 điểm mỗi dòng. Đây là ước lượng, nên trần có thể bị
     * vượt một ít ở file có ít câu lệnh trên mỗi dòng.
     */
    static final double CHEAP_POINTS_PER_LINE = 0.25;
    /** Như {@link #CHEAP_POINTS_PER_LINE} cho CSS, mỗi khai báo chỉ được 0,1 điểm. */
    static final double CHEAP_STYLE_POINTS_PER_LINE = 0.1;

    /** Điểm một người đã nhận trên một file trong cửa sổ hiện tại, và bản lớn nhất của file trong cửa sổ đó. */
    private static final class Churn {
        final Instant start;
        double credited;
        int maxLines = -1;
        FileChange largest;

        Churn(Instant start) {
            this.start = start;
        }
    }

    private final Map<String, Churn> churn = new HashMap<>();

    /** Xóa file người khác thêm vào chưa quá khoảng này thì không được tính gì, kể cả Dọn dẹp. */
    static final Duration FRESH_FILE = Duration.ofDays(7);

    private record Added(String memberId, Instant at) {
    }

    /** Ai thêm mỗi file đang có, và lúc nào. */
    private final Map<String, Added> addedBy = new HashMap<>();
    private final Map<String, Double> sizeCache = new HashMap<>();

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

    /**
     * @param memberId người được tính commit, để áp trần viết lại liên tục theo từng người
     */
    Scored score(CommitInfo c, String memberId) {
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

        freshDeletes(c, memberId, done, reasons);
        capChurn(c, memberId, done, reasons);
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

    /**
     * Xóa file mà người khác vừa thêm (chưa quá {@link #FRESH_FILE}) không được tính gì, kể cả Dọn dẹp: đó thường là
     * bỏ việc của bạn cùng nhóm, không phải dọn code cũ.
     */
    private void freshDeletes(CommitInfo c, String memberId, Map<FileChange, FileReport> done, List<String> reasons) {
        List<String> fresh = new ArrayList<>();
        for (var e : done.entrySet()) {
            FileChange f = e.getKey();
            switch (f.type()) {
                case ADD, COPY -> addedBy.put(f.newPath(), new Added(memberId, c.authoredAt()));
                case RENAME -> {
                    Added a = addedBy.remove(f.oldPath());
                    if (a != null) {
                        addedBy.put(f.newPath(), a);
                    }
                }
                case DELETE -> {
                    if (moves.deletedTo(c.sha(), f.oldPath()).isPresent()) {
                        break; // bản thêm ở chỗ mới còn cần biết ai thêm file
                    }
                    Added a = addedBy.remove(f.oldPath());
                    FileReport r = e.getValue();
                    if (a != null && !a.memberId().equals(memberId)
                            && Duration.between(a.at(), c.authoredAt()).compareTo(FRESH_FILE) <= 0
                            && (r.contribution().total() > 0 || r.contribution().cleanup() > 0)) {
                        e.setValue(r.withContribution(r.units(), Contribution.ZERO));
                        fresh.add(f.oldPath());
                    }
                }
                case MODIFY -> {
                }
            }
        }
        if (!fresh.isEmpty()) {
            reasons.add("Xóa file người khác vừa thêm chưa quá " + FRESH_FILE.toDays()
                    + " ngày, không tính điểm, không tính dọn dẹp: " + String.join(", ", fresh));
        }
    }

    /**
     * Trần viết lại liên tục: trong 14 ngày kể từ lần đầu một người sửa một file, tổng điểm người đó nhận trên file
     * không vượt quá điểm của bản lớn nhất của file trong khoảng đó, nếu viết bản ấy từ đầu. Viết đi viết lại cùng
     * một phần vì thế chỉ được tính một lần. Chỉ áp dụng cho code.
     */
    private void capChurn(CommitInfo c, String memberId, Map<FileChange, FileReport> done, List<String> reasons) {
        List<String> capped = new ArrayList<>();
        for (var e : done.entrySet()) {
            FileChange f = e.getKey();
            FileReport r = e.getValue();
            if (r == null || !r.kind().isCode()) {
                continue;
            }
            String key = memberId + '\0' + f.path();
            if (f.type() == FileChange.Type.RENAME && f.oldPath() != null) {
                Churn before = churn.remove(memberId + '\0' + f.oldPath());
                if (before != null) {
                    churn.put(key, before);
                }
            }
            if (f.newBlob() == null) {
                churn.remove(key);
                continue;
            }
            Churn s = churn.get(key);
            if (s == null || Duration.between(s.start, c.authoredAt()).compareTo(CHURN_WINDOW) > 0) {
                s = new Churn(c.authoredAt());
                churn.put(key, s);
            }
            int lines = (int) repo.read(f.newBlob()).lines().filter(l -> !l.isBlank()).count();
            if (lines > s.maxLines) {
                s.maxLines = lines;
                s.largest = f;
            }
            double points = r.contribution().total();
            if (points <= 0) {
                continue;
            }
            double allowed = points;
            if (s.credited + points > (stylesheet(f.path()) ? CHEAP_STYLE_POINTS_PER_LINE : CHEAP_POINTS_PER_LINE) * s.maxLines) {
                allowed = Math.max(0, Math.min(points, sizePoints(s.largest) - s.credited));
            }
            if (allowed < points - 1e-9) {
                e.setValue(r.withContribution(r.units(), r.contribution().times(allowed / points)));
                capped.add(f.path() + " (bớt " + fmt(points - allowed) + ")");
            }
            s.credited += allowed;
        }
        if (!capped.isEmpty()) {
            reasons.add("Viết đi viết lại cùng một file: trong 14 ngày, điểm của một người trên một file không vượt quá "
                    + "kích thước lớn nhất của file đó: " + String.join(", ", capped));
        }
    }

    /** Điểm của file {@code f} (bản sau khi đổi) nếu viết nó từ đầu. */
    private double sizePoints(FileChange f) {
        return sizeCache.computeIfAbsent(f.newBlob() + '\0' + f.path(), k -> {
            FileChange add = new FileChange(FileChange.Type.ADD, null, f.path(), null, f.newBlob(), 0, 0, false);
            FileClassifier.FileClass fc = classify(add);
            boolean isJava = fc.kind() == FileKind.JAVA || fc.kind() == FileKind.JAVA_TEST;
            SyntaxLanguage language = fc.kind() == FileKind.OTHER_CODE || fc.kind() == FileKind.OTHER_TEST
                    ? SyntaxLanguage.forPath(f.path()).orElse(null) : null;
            if (isJava || language != null) {
                String text = repo.read(f.newBlob());
                boolean test = fc.kind().isTest();
                FileDiff d = isJava ? differ.diff("", text, test, Renames.NONE) : scriptDiffer.diff(language, "", text, test);
                if (!d.parseFailed()) {
                    double total = 0;
                    for (var u : d.counts().entrySet()) {
                        total += weights.of(u.getKey()) * u.getValue();
                    }
                    return total;
                }
            }
            return scoreByLines(add, fc, false).contribution().total();
        });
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
        Contribution c = withDeleted(points(counts, j.test()), points(d.deletedCounts(), j.test()));
        FileChange f = j.change();
        return new FileReport(f.path(), oldPath(f), j.fc().kind(), null, f.linesAdded(), f.linesDeleted(),
                counts, 0, false, false, c);
    }

    private Contribution points(Map<UnitKind, Integer> counts, boolean test) {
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
        return test ? new Contribution(0, code, docs, 0) : new Contribution(code, 0, docs, ui);
    }

    /** Điểm của phần thêm, cộng phần bị xóa nhân hệ số xóa; toàn bộ phần bị xóa được ghi vào Dọn dẹp. */
    private Contribution withDeleted(Contribution added, Contribution removed) {
        return added.plus(removed.times(weights.deletion())).withCleanup(removed.total());
    }

    private FileReport scoreByLines(FileChange f, FileClassifier.FileClass fc, boolean parseFailed) {
        if (fc.kind() == FileKind.IGNORED) {
            return FileReport.ignored(f.path(), oldPath(f), fc.kind(), fc.reason(), f.linesAdded(), f.linesDeleted());
        }
        FileKind kind = fc.kind();
        int lines;
        int data;
        int linesRemoved;
        int dataRemoved;
        if (kind.isCode() && sql(f.path())) {
            boolean seed = SqlScript.seedFile(f.path());
            SqlScript.Lines before = SqlScript.lines(repo.read(f.oldBlob()), seed);
            SqlScript.Lines after = SqlScript.lines(repo.read(f.newBlob()), seed);
            GitRepository.LineChanges ch = repo.lineChanges(f.oldBlob(), f.newBlob(), before::classOf, after::classOf, 3);
            lines = ch.added()[SqlScript.CODE];
            data = ch.added()[SqlScript.DATA_LINE];
            linesRemoved = ch.removed()[SqlScript.CODE];
            dataRemoved = ch.removed()[SqlScript.DATA_LINE];
        } else {
            GitRepository.LineChanges ch = repo.lineChanges(f.oldBlob(), f.newBlob());
            boolean isData = kind == FileKind.DATA;
            lines = isData ? 0 : ch.added()[0];
            data = isData ? ch.added()[0] : 0;
            linesRemoved = isData ? 0 : ch.removed()[0];
            dataRemoved = isData ? ch.removed()[0] : 0;
        }
        Contribution c = withDeleted(byLines(kind, f.path(), lines, data), byLines(kind, f.path(), linesRemoved, dataRemoved));
        Map<UnitKind, Integer> units = data > 0 ? Map.of(UnitKind.DATA, data) : Map.of();
        return new FileReport(f.path(), oldPath(f), kind, null, f.linesAdded(), f.linesDeleted(),
                units, lines, lines > 0 || data == 0, parseFailed, c);
    }

    /** Điểm của {@code lines} dòng code (hoặc cấu hình, tài liệu) và {@code data} dòng dữ liệu trong file loại {@code kind}. */
    private Contribution byLines(FileKind kind, String path, int lines, int data) {
        double code = weights.otherCodeLine() * lines + weights.data() * data;
        return switch (kind) {
            case JAVA, OTHER_CODE -> stylesheet(path)
                    ? new Contribution(0, 0, 0, weights.style() * lines)
                    : new Contribution(code, 0, 0, 0);
            case JAVA_TEST, OTHER_TEST -> new Contribution(0, code, 0, 0);
            case CONFIG -> new Contribution(weights.configLine() * lines, 0, 0, 0);
            case DOC -> new Contribution(0, 0, weights.docLine() * lines, 0);
            case DATA -> new Contribution(weights.data() * data, 0, 0, 0);
            case IGNORED -> Contribution.ZERO;
        };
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
