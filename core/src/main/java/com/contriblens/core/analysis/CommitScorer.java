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
import java.util.stream.IntStream;

/**
 * Tính điểm từng file và cả commit. {@link #prepare} chạy song song được; {@link #finish} giữ trạng thái giữa các
 * commit (thân method đã từng có, trần viết lại, ai thêm file nào) nên phải được gọi theo thứ tự thời gian.
 */
final class CommitScorer {

    /** Thân method ngắn hơn ngưỡng này (số câu lệnh) không bị coi là nhân bản: quá dễ trùng một cách tự nhiên. */
    static final int MIN_DUPLICATE_STATEMENTS = 3;

    /** File mới có ít nhất chừng này dòng đủ dài mới được so với file đã có. */
    static final int MIN_COPY_LINES = 8;

    /** Tỉ lệ dòng của file mới có trong một file đã có để coi là chép gần nguyên. */
    static final double COPY_SHARE = 0.8;

    private final GitRepository repo;
    private final FileClassifier classifier;
    private final Weights weights;
    private final ThreadLocal<RefactoringDetector> refactorings;
    private final FileMoves moves;
    private final ResultCache cache;
    private final java.util.concurrent.atomic.AtomicLong refactoringNanos = new java.util.concurrent.atomic.AtomicLong();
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
     * @param refactorings tạo bộ phát hiện refactoring (mỗi luồng một bộ), hoặc {@code null} để bỏ qua bước này
     * @param moves file di chuyển mà git không nhận ra, xem {@link FileMoves}
     * @param cache kết quả diff và RefactoringMiner của lần chạy trước
     */
    CommitScorer(GitRepository repo, FileClassifier classifier, Weights weights,
                 java.util.function.Supplier<RefactoringDetector> refactorings,
                 FileMoves moves, ResultCache cache) {
        this.repo = repo;
        this.classifier = classifier;
        this.weights = weights;
        this.refactorings = refactorings == null ? null : ThreadLocal.withInitial(refactorings);
        this.moves = moves;
        this.cache = cache;
    }

    /** Tổng thời gian đã dành cho RefactoringMiner, cộng mọi luồng, tính bằng giây. */
    double refactoringSeconds() {
        return refactoringNanos.get() / 1e9;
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

    /** Kết quả diff cây cú pháp của một file, chưa xét các commit khác. */
    record Diffed(FileChange change, FileClassifier.FileClass fc, FileDiff diff) {
        boolean test() {
            return fc.kind().isTest();
        }
    }

    /**
     * Kết quả của {@link #prepare}.
     *
     * @param done các file theo thứ tự trong commit; file có cây cú pháp còn {@code null}, chờ {@link #finish}
     * @param notes lý do đã biết từ bước này, ghi trước các lý do khác
     */
    record Prepared(CommitInfo commit, Map<FileChange, FileReport> done, List<Diffed> diffs,
                    RefactoringDetector.Result found, List<String> movedAway, List<String> movedIn,
                    Map<String, Double> sizes, List<String> notes) {
    }

    /**
     * Phần chấm điểm chỉ phụ thuộc chính commit: đọc file, RefactoringMiner, diff từng file. Gọi song song được cho
     * nhiều commit; kết quả phải được đưa vào {@link #finish} theo đúng thứ tự thời gian.
     */
    Prepared prepare(CommitInfo c) {
        if (c.isMerge()) {
            return prepareMerge(c);
        }
        Map<FileChange, FileReport> done = new LinkedHashMap<>();
        List<SyntaxFile> pending = new ArrayList<>();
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
                pending.add(new SyntaxFile(f, fc, language, null, null));
                done.put(f, null); // giữ thứ tự file
            } else {
                done.put(f, scoreByLines(f, fc, false));
            }
        }

        // Đọc nội dung song song: commit lớn có hàng trăm file.
        List<SyntaxFile> java = pending.parallelStream()
                .map(j -> new SyntaxFile(j.change(), j.fc(), j.language(), repo.read(j.change().oldBlob()),
                        repo.read(j.change().newBlob())))
                .toList();

        // Refactoring: chỉ đưa file Java đã đổi vào RefactoringMiner.
        RefactoringDetector.Result found = RefactoringDetector.Result.NONE;
        if (refactorings != null && !c.isMerge() && java.stream().anyMatch(SyntaxFile::java)) {
            Map<String, String> before = new LinkedHashMap<>();
            Map<String, String> after = new LinkedHashMap<>();
            Map<String, String> beforeBlobs = new LinkedHashMap<>();
            Map<String, String> afterBlobs = new LinkedHashMap<>();
            for (SyntaxFile j : java) {
                if (!j.java()) {
                    continue;
                }
                if (j.change().oldPath() != null) {
                    before.put(j.change().oldPath(), j.before());
                    beforeBlobs.put(j.change().oldPath(), j.change().oldBlob());
                }
                if (j.change().newPath() != null) {
                    after.put(j.change().newPath(), j.after());
                    afterBlobs.put(j.change().newPath(), j.change().newBlob());
                }
            }
            // Chỉ thêm hay chỉ xóa file Java thì không có gì để so: RefactoringMiner không chạy, không lưu cache.
            if (!before.isEmpty() && !after.isEmpty()) {
                found = cache.refactorings(ResultCache.refactoringKey(beforeBlobs, afterBlobs), () -> {
                    long t0 = System.nanoTime();
                    RefactoringDetector.Result r = refactorings.get().detect(before, after);
                    refactoringNanos.addAndGet(System.nanoTime() - t0);
                    return r;
                });
            }
        }
        Renames renames = found.renames();

        // Diff cây cú pháp từng file (Java, JavaScript, TypeScript, CSS), song song theo file.
        List<Diffed> diffs = java.parallelStream()
                .map(j -> new Diffed(j.change(), j.fc(), diff(j.language(), j.test(),
                        j.change().oldBlob(), j.before(), j.change().newBlob(), j.after(), j.java() ? renames : Renames.NONE)))
                .toList();

        // Kích thước của bản mới nếu viết từ đầu, cho trần viết lại liên tục ở finish. finish chạy tuần tự, nên tính
        // sẵn ở đây những kích thước gần như chắc chắn cần: file mới (chính là diff vừa làm) và file mà riêng commit này
        // đã được nhiều điểm hơn ngưỡng của capChurn. Trường hợp cộng dồn qua nhiều commit để finish tính khi cần.
        Map<String, Double> sizes = new java.util.concurrent.ConcurrentHashMap<>();
        IntStream.range(0, java.size()).parallel().forEach(k -> {
            SyntaxFile j = java.get(k);
            FileChange f = j.change();
            FileDiff d = diffs.get(k).diff();
            if (f.newBlob() == null || !j.fc().kind().isCode() || d.parseFailed()) {
                return;
            }
            FileDiff full;
            if (f.type() == FileChange.Type.ADD) {
                full = d;
            } else {
                double points = withDeleted(points(d.counts(), j.test()), points(d.deletedCounts(), j.test())).total();
                long lines = j.after().lines().filter(l -> !l.isBlank()).count();
                if (points <= cheapPointsPerLine(f.path()) * lines) {
                    return;
                }
                full = diff(j.language(), j.test(), null, "", f.newBlob(), j.after(), Renames.NONE);
            }
            if (!full.parseFailed()) {
                sizes.put(sizeKey(f), sizeOf(full));
            }
        });
        List<String> notes = new ArrayList<>();
        return new Prepared(c, done, copiedFiles(c, java, diffs, notes), found, movedAway, movedIn, sizes, notes);
    }

    /**
     * File code mới mà phần lớn dòng (bỏ khoảng trắng, không kể tên class) đã có trong một file cùng loại ở commit cha:
     * cả file được tính như code nhân bản. Method chép lẻ đã được bắt theo thân method; bước này bắt cả file chép rồi
     * đổi tên, gồm cả trường, method ngắn và chú thích mà so thân method bỏ qua.
     */
    private List<Diffed> copiedFiles(CommitInfo c, List<SyntaxFile> files, List<Diffed> diffs, List<String> notes) {
        if (c.parents().isEmpty()) {
            return diffs;
        }
        List<Diffed> out = new ArrayList<>(diffs);
        Map<String, Map<String, Set<String>>> byExt = new HashMap<>();
        for (int k = 0; k < files.size(); k++) {
            SyntaxFile j = files.get(k);
            Diffed d = diffs.get(k);
            FileChange f = j.change();
            if (f.type() != FileChange.Type.ADD || !j.fc().kind().isCode() || d.diff().parseFailed() || j.after() == null) {
                continue;
            }
            Set<String> mine = GitRepository.fingerprintLines(j.after(), f.newPath());
            if (mine.size() < MIN_COPY_LINES) {
                continue;
            }
            String name = f.newPath().substring(f.newPath().lastIndexOf('/') + 1);
            String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')).toLowerCase(java.util.Locale.ROOT) : name;
            Map<String, Set<String>> existing = byExt.computeIfAbsent(ext, e -> repo.fingerprints(c.parents().get(0), e));
            String best = null;
            int bestCount = 0;
            for (var e : existing.entrySet()) {
                int n = 0;
                for (String line : mine) {
                    if (e.getValue().contains(line)) {
                        n++;
                    }
                }
                if (n > bestCount) {
                    best = e.getKey();
                    bestCount = n;
                }
            }
            if (best != null && bestCount >= COPY_SHARE * mine.size()) {
                out.set(k, new Diffed(d.change(), d.fc(), d.diff().reclassifyAll(UnitKind.DUPLICATE)));
                notes.add("File chép gần nguyên từ " + best + " (" + Math.round(100.0 * bestCount / mine.size())
                        + "% dòng giống), tính như code nhân bản, hệ số " + fmt(weights.duplicate()) + ": " + f.newPath());
            }
        }
        return out;
    }

    /** Chấm cả commit một lần, như {@link #prepare} rồi {@link #finish}. */
    Scored score(CommitInfo c, String memberId) {
        return finish(prepare(c), memberId);
    }

    /**
     * Phần chấm điểm phụ thuộc các commit trước: hàm trùng thân với hàm đã có, trần viết lại liên tục, xóa file người
     * khác vừa thêm. Phải được gọi theo thứ tự thời gian.
     *
     * @param memberId người được tính commit, để áp trần viết lại liên tục theo từng người
     */
    Scored finish(Prepared p, String memberId) {
        CommitInfo c = p.commit();
        List<String> reasons = new ArrayList<>();
        Map<FileChange, FileReport> done = new LinkedHashMap<>(p.done());
        RefactoringDetector.Result found = p.found();
        reasons.addAll(p.notes());
        if (found.error() != null) {
            reasons.add("RefactoringMiner lỗi, bỏ qua bước nhận diện refactoring: " + found.error());
        }
        Map<Diffed, FileDiff> diffs = new LinkedHashMap<>();
        Set<Long> removedHere = new HashSet<>();
        Set<Long> addedHere = new HashSet<>();
        for (Diffed d : p.diffs()) {
            diffs.put(d, d.diff());
            d.diff().removedMethods().forEach(m -> removedHere.add(m.hash()));
            d.diff().addedMethods().forEach(m -> addedHere.add(m.hash()));
        }
        p.sizes().forEach(sizeCache::putIfAbsent);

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
        capData(done, reasons);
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
        List<String> movedIn = p.movedIn();
        List<String> movedAway = p.movedAway();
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
     * Merge commit: chỉ tính các dòng không có ở cha nào, thường là phần người merge tự viết khi giải quyết conflict.
     * Tính theo dòng như file không có cây cú pháp, cho người merge. Dòng chỉ lấy từ một trong hai phía, kể cả khi
     * ghép cả hai phía lại, không được tính: đó là code của người viết ở nhánh kia. Merge không có conflict được 0.
     */
    private Prepared prepareMerge(CommitInfo c) {
        Map<FileChange, FileReport> done = new LinkedHashMap<>();
        List<String> resolved = new ArrayList<>();
        List<String> markers = new ArrayList<>();
        List<String> copied = new ArrayList<>();
        for (GitRepository.MergeEdit e : repo.mergeEdits(c.sha())) {
            if (e.copied() > 0) {
                copied.add(e.path() + " (" + e.copied() + " dòng)");
            }
            String text = repo.read(e.blob());
            FileClassifier.FileClass fc = classifier.classify(e.path(), false, text);
            int n = e.lines().length;
            FileChange key = new FileChange(FileChange.Type.MODIFY, e.path(), e.path(), null, e.blob(), n, 0, false);
            if (e.markers() > 0) {
                markers.add(e.path() + " (" + e.markers() + " dòng)");
            }
            if (fc.kind() == FileKind.IGNORED) {
                done.put(key, FileReport.ignored(e.path(), null, fc.kind(), fc.reason(), n, 0));
                continue;
            }
            int lines = n;
            int data = 0;
            if (fc.kind() == FileKind.DATA) {
                lines = 0;
                data = n;
            } else if (fc.kind().isCode() && sql(e.path())) {
                SqlScript.Lines sqlLines = SqlScript.lines(text, SqlScript.seedFile(e.path()));
                lines = 0;
                for (int i : e.lines()) {
                    switch (sqlLines.classOf(i)) {
                        case SqlScript.CODE -> lines++;
                        case SqlScript.DATA_LINE -> data++;
                        default -> {
                        }
                    }
                }
            }
            Map<UnitKind, Integer> units = data > 0 ? Map.of(UnitKind.DATA, data) : Map.of();
            done.put(key, new FileReport(e.path(), null, fc.kind(), null, n, 0, units, lines, lines > 0 || data == 0,
                    false, byLines(fc.kind(), e.path(), lines, data)));
            if (lines + data > 0) {
                resolved.add(e.path() + " (" + (lines + data) + " dòng)");
            }
        }
        List<String> notes = new ArrayList<>();
        if (!resolved.isEmpty()) {
            notes.add("Giải quyết conflict khi merge: dòng không có ở nhánh nào được tính cho người merge, theo dòng: "
                    + String.join(", ", resolved));
        }
        if (!copied.isEmpty()) {
            notes.add("Dòng trong merge chép từ file khác đã có ở nhánh cha, không tính: " + String.join(", ", copied));
        }
        if (!markers.isEmpty()) {
            notes.add("Merge còn để lại dấu conflict (<<<<<<<, =======, >>>>>>>), không tính điểm: "
                    + String.join(", ", markers));
        }
        return new Prepared(c, done, List.of(), RefactoringDetector.Result.NONE, List.of(), List.of(), Map.of(), notes);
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
    /** Điểm dữ liệu của cả commit không vượt {@link Weights#dataCapPerCommit()}; các file được giảm theo cùng tỉ lệ. */
    private void capData(Map<FileChange, FileReport> done, List<String> reasons) {
        double data = done.values().stream().filter(java.util.Objects::nonNull).mapToDouble(r -> r.contribution().data()).sum();
        double cap = weights.dataCapPerCommit();
        if (data <= cap + 1e-9) {
            return;
        }
        double k = cap / data;
        for (var e : done.entrySet()) {
            FileReport r = e.getValue();
            if (r != null && r.contribution().data() > 0) {
                Contribution c = r.contribution();
                e.setValue(r.withContribution(r.units(),
                        new Contribution(c.volume(), c.tests(), c.docs(), c.ui(), c.data() * k, c.cleanup())));
            }
        }
        reasons.add("Dữ liệu mẫu được " + fmt(data) + " điểm, chỉ tính tối đa " + fmt(cap) + " điểm mỗi commit");
    }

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
            if (s.credited + points > cheapPointsPerLine(f.path()) * s.maxLines) {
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
        return sizeCache.computeIfAbsent(sizeKey(f), k -> {
            FileChange add = new FileChange(FileChange.Type.ADD, null, f.path(), null, f.newBlob(), 0, 0, false);
            FileClassifier.FileClass fc = classify(add);
            boolean isJava = fc.kind() == FileKind.JAVA || fc.kind() == FileKind.JAVA_TEST;
            SyntaxLanguage language = fc.kind() == FileKind.OTHER_CODE || fc.kind() == FileKind.OTHER_TEST
                    ? SyntaxLanguage.forPath(f.path()).orElse(null) : null;
            if (isJava || language != null) {
                boolean test = fc.kind().isTest();
                FileDiff d = diff(language, test, null, "", f.newBlob(), repo.read(f.newBlob()), Renames.NONE);
                if (!d.parseFailed()) {
                    return sizeOf(d);
                }
            }
            return scoreByLines(add, fc, false).contribution().total();
        });
    }

    /**
     * Diff cây cú pháp của một file, lấy từ cache nếu đã có.
     *
     * @param language ngôn ngữ ngoài Java, hoặc {@code null} với file Java
     * @param oldBlob blob của bản cũ, {@code null} khi so với file rỗng
     */
    private FileDiff diff(SyntaxLanguage language, boolean test, String oldBlob, String before,
                          String newBlob, String after, Renames renames) {
        String key = ResultCache.diffKey(language == null ? "JAVA" : language.name(), test, oldBlob, newBlob, renames);
        return cache.diff(key, () -> language == null
                ? differ.diff(before, after, test, renames)
                : scriptDiffer.diff(language, before, after, test));
    }

    private static double cheapPointsPerLine(String path) {
        return stylesheet(path) ? CHEAP_STYLE_POINTS_PER_LINE : CHEAP_POINTS_PER_LINE;
    }

    private static String sizeKey(FileChange f) {
        return f.newBlob() + '\0' + f.path();
    }

    /** Điểm của một diff từ chỗ trống (file viết từ đầu). */
    private double sizeOf(FileDiff d) {
        double total = 0;
        for (var u : d.counts().entrySet()) {
            total += weights.of(u.getKey()) * u.getValue();
        }
        return total;
    }

    private FileClassifier.FileClass classify(FileChange f) {
        FileClassifier.FileClass fc = classifier.classify(f.path(), f.binary());
        if (fc.kind() != FileKind.IGNORED && f.newBlob() != null) {
            fc = classifier.classify(f.path(), false, repo.read(f.newBlob()));
        }
        return fc;
    }

    private FileReport scoreSyntax(Diffed j, FileDiff d) {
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
        double data = 0;
        for (var e : counts.entrySet()) {
            if (e.getKey() == UnitKind.JAVADOC) {
                continue;
            }
            double points = weights.of(e.getKey()) * e.getValue();
            if (e.getKey() == UnitKind.DATA && !test) {
                data += points;
            } else if (e.getKey().ui() && !test) {
                ui += points;
            } else {
                code += points;
            }
        }
        double docs = weights.javadoc() * counts.getOrDefault(UnitKind.JAVADOC, 0);
        return test ? new Contribution(0, code, docs, 0) : new Contribution(code, 0, docs, ui, data, 0);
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
        double code = weights.otherCodeLine() * lines;
        double rows = weights.data() * data;
        return switch (kind) {
            case JAVA, OTHER_CODE -> stylesheet(path)
                    ? new Contribution(0, 0, 0, weights.style() * lines)
                    : new Contribution(code, 0, 0, 0, rows, 0);
            case JAVA_TEST, OTHER_TEST -> new Contribution(0, code + rows, 0, 0);
            case CONFIG -> new Contribution(weights.configLine() * lines, 0, 0, 0);
            case DOC -> new Contribution(0, 0, weights.docLine() * lines, 0);
            case DATA -> new Contribution(0, 0, 0, 0, rows, 0);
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
