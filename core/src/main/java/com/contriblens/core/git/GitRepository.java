package com.contriblens.core.git;

import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.lib.AbbreviatedObjectId;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Đọc lịch sử commit và nội dung file của một repo git, chỉ đọc, không sửa gì trong repo. */
public final class GitRepository implements AutoCloseable {

    private final Repository repo;

    private GitRepository(Repository repo) {
        this.repo = repo;
    }

    /** Mở repo chứa thư mục {@code dir} (tìm ngược lên thư mục cha như lệnh git). */
    public static GitRepository open(Path dir) throws IOException {
        FileRepositoryBuilder builder = new FileRepositoryBuilder().findGitDir(dir.toFile());
        if (builder.getGitDir() == null) {
            throw new IOException("Không tìm thấy repo git ở " + dir);
        }
        return new GitRepository(builder.build());
    }

    /** Thư mục làm việc của repo, hoặc {@code null} với repo bare. */
    public Path workTree() {
        return repo.isBare() ? null : repo.getWorkTree().toPath();
    }

    /** Thư mục chứa object git, dùng chung cho mọi worktree của repo. */
    Path objectsDir() {
        return ((org.eclipse.jgit.internal.storage.file.ObjectDirectory) repo.getObjectDatabase()).getDirectory()
                .toPath().toAbsolutePath();
    }

    /** File ghi các commit bị cắt lịch sử, nếu repo được clone với {@code --depth}. */
    java.util.Optional<Path> shallowFile() {
        Path f = objectsDir().resolveSibling("shallow");
        return java.nio.file.Files.isRegularFile(f) ? java.util.Optional.of(f) : java.util.Optional.empty();
    }

    /** Nhánh được phân tích: tên dễ đọc và commit ở đầu nhánh. */
    public record Target(String name, String commit) {
    }

    /**
     * Tìm nhánh cần phân tích. Có tên thì thử nhánh local, rồi nhánh remote cùng tên, rồi bất kỳ revision nào
     * git hiểu được (tag, sha). Không có tên thì dùng nhánh mặc định của remote ({@code origin/HEAD}),
     * rồi {@code main}, {@code master}, cuối cùng là HEAD. Không phụ thuộc nhánh đang checkout.
     */
    public Target resolveTarget(String branch) throws IOException {
        if (branch != null && !branch.isBlank()) {
            for (String ref : List.of("refs/heads/" + branch, "refs/remotes/" + branch, "refs/remotes/origin/" + branch)) {
                org.eclipse.jgit.lib.Ref r = repo.exactRef(ref);
                if (r != null && r.getObjectId() != null) {
                    return new Target(org.eclipse.jgit.lib.Repository.shortenRefName(ref), peel(r.getObjectId()));
                }
            }
            ObjectId id = repo.resolve(branch);
            if (id == null) {
                throw new IOException("Không tìm thấy nhánh hay revision: " + branch);
            }
            return new Target(branch, peel(id));
        }
        org.eclipse.jgit.lib.Ref originHead = repo.exactRef("refs/remotes/origin/HEAD");
        if (originHead != null && originHead.isSymbolic() && originHead.getObjectId() != null) {
            return new Target(org.eclipse.jgit.lib.Repository.shortenRefName(originHead.getTarget().getName()),
                    peel(originHead.getObjectId()));
        }
        for (String ref : List.of("refs/heads/main", "refs/heads/master", "refs/remotes/origin/main", "refs/remotes/origin/master")) {
            org.eclipse.jgit.lib.Ref r = repo.exactRef(ref);
            if (r != null && r.getObjectId() != null) {
                return new Target(org.eclipse.jgit.lib.Repository.shortenRefName(ref), peel(r.getObjectId()));
            }
        }
        return new Target("HEAD", head());
    }

    /** Nhánh đang checkout (tên ngắn), hoặc sha nếu đang ở trạng thái detached. */
    public String currentBranch() throws IOException {
        return repo.getBranch();
    }

    private String peel(ObjectId id) throws IOException {
        try (RevWalk walk = new RevWalk(repo)) {
            return walk.parseCommit(id).name();
        }
    }

    /** Id của commit HEAD. */
    public String head() throws IOException {
        ObjectId id = repo.resolve("HEAD");
        if (id == null) {
            throw new IOException("Repo chưa có commit nào");
        }
        return id.name();
    }

    /**
     * Mọi commit đi tới được từ HEAD, commit cha luôn đứng trước commit con.
     * Commit thường được diff với commit cha; commit đầu tiên được diff với cây rỗng.
     */
    public List<CommitInfo> history() throws IOException {
        return history(head());
    }

    /** Như {@link #history()} nhưng đi từ commit {@code start} thay vì HEAD. */
    public List<CommitInfo> history(String start) throws IOException {
        List<CommitInfo> result = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repo);
             DiffFormatter df = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
            df.setRepository(repo);
            df.setDiffComparator(RawTextComparator.DEFAULT);
            df.setDetectRenames(true);

            walk.markStart(walk.parseCommit(ObjectId.fromString(start)));
            walk.sort(RevSort.TOPO);
            walk.sort(RevSort.REVERSE, true);
            for (RevCommit c : walk) {
                result.add(info(walk, df, c));
            }
        }
        return result;
    }

    /**
     * Một commit bất kỳ có trong kho, kể cả commit không nằm trên nhánh đang xét (vd. commit gốc của một pull request
     * bị squash, khi nhánh của nó chưa bị xóa). Rỗng nếu kho không có commit này.
     */
    public java.util.Optional<CommitInfo> commit(String sha) throws IOException {
        ObjectId id;
        try {
            id = ObjectId.fromString(sha);
        } catch (IllegalArgumentException e) {
            return java.util.Optional.empty();
        }
        if (!repo.getObjectDatabase().has(id)) {
            return java.util.Optional.empty();
        }
        try (RevWalk walk = new RevWalk(repo);
             DiffFormatter df = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
            df.setRepository(repo);
            df.setDiffComparator(RawTextComparator.DEFAULT);
            df.setDetectRenames(true);
            RevCommit c;
            try {
                c = walk.parseCommit(id);
            } catch (org.eclipse.jgit.errors.IncorrectObjectTypeException e) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(info(walk, df, c));
        }
    }

    private CommitInfo info(RevWalk walk, DiffFormatter df, RevCommit c) throws IOException {
        List<String> parents = new ArrayList<>();
        for (RevCommit p : c.getParents()) {
            parents.add(p.name());
        }
        List<FileChange> changes = c.getParentCount() > 1
                ? List.of()
                : diff(df, c.getParentCount() == 0 ? null : walk.parseCommit(c.getParent(0)), c);
        return new CommitInfo(c.name(), new Person(c.getAuthorIdent().getName(), c.getAuthorIdent().getEmailAddress()),
                c.getAuthorIdent().getWhenAsInstant(), parents, c.getFullMessage(), changes);
    }

    private List<FileChange> diff(DiffFormatter df, RevCommit parent, RevCommit commit) throws IOException {
        List<FileChange> changes = new ArrayList<>();
        for (DiffEntry e : df.scan(tree(parent), tree(commit))) {
            byte[] before = bytes(blob(e.getOldId()));
            byte[] after = bytes(blob(e.getNewId()));
            boolean binary = isBinary(before) || isBinary(after);
            int added = 0;
            int deleted = 0;
            if (!binary) {
                for (Edit edit : org.eclipse.jgit.diff.DiffAlgorithm
                        .getAlgorithm(org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                        .diff(RawTextComparator.DEFAULT, new org.eclipse.jgit.diff.RawText(before),
                                new org.eclipse.jgit.diff.RawText(after))) {
                    added += edit.getLengthB();
                    deleted += edit.getLengthA();
                }
            }
            changes.add(new FileChange(type(e.getChangeType()),
                    e.getChangeType() == DiffEntry.ChangeType.ADD ? null : e.getOldPath(),
                    e.getChangeType() == DiffEntry.ChangeType.DELETE ? null : e.getNewPath(),
                    blob(e.getOldId()), blob(e.getNewId()), added, deleted, binary));
        }
        return changes;
    }

    /**
     * Một file trong merge commit có dòng không lấy từ cha nào: phần người merge tự viết, thường là khi giải quyết
     * conflict.
     *
     * @param blob nội dung file trong merge commit
     * @param lines số thứ tự (từ 0) các dòng tự viết: không trống, không phải dấu conflict, là dòng thêm khi so với
     *              từng cha (bỏ qua khác biệt khoảng trắng), và không thuộc đoạn chép từ file khác của cha
     * @param markers số dòng dấu conflict ({@code <<<<<<<}, {@code =======}, {@code >>>>>>>}) bị commit lên
     * @param copied số dòng không có ở bản của file này trong các cha, nhưng thuộc đoạn đã có ở file khác cùng loại
     *               trong cha (chép sang, không phải tự viết)
     */
    public record MergeEdit(String path, String blob, int[] lines, int markers, int copied) {
    }

    /** Dòng ngắn hơn chừng này ký tự (bỏ khoảng trắng) quá phổ biến để làm bằng chứng chép code, vd. {@code }}. */
    static final int COPY_EVIDENCE_CHARS = 10;

    /**
     * Các file của merge commit {@code sha} có dòng không có ở cha nào. File giống hệt bản của một cha (lấy nguyên
     * một phía) không có trong danh sách; merge không có conflict, như khi bấm nút merge trên GitHub, cho danh sách
     * rỗng. Gọi song song được.
     */
    public List<MergeEdit> mergeEdits(String sha) {
        try (RevWalk walk = new RevWalk(repo);
             DiffFormatter df = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
            df.setRepository(repo);
            df.setDiffComparator(RawTextComparator.DEFAULT);
            df.setDetectRenames(true);
            RevCommit c = walk.parseCommit(ObjectId.fromString(sha));
            if (c.getParentCount() < 2) {
                return List.of();
            }
            // Với mỗi cha: đường dẫn trong merge → blob của file đó ở cha (null nếu cha không có file này).
            List<Map<String, String>> sides = new ArrayList<>();
            for (RevCommit parent : c.getParents()) {
                Map<String, String> changed = new java.util.LinkedHashMap<>();
                for (DiffEntry e : df.scan(tree(walk.parseCommit(parent)), tree(c))) {
                    if (e.getChangeType() != DiffEntry.ChangeType.DELETE) {
                        changed.put(e.getNewPath(), e.getChangeType() == DiffEntry.ChangeType.ADD ? null
                                : blob(e.getOldId()));
                    }
                }
                sides.add(changed);
            }
            List<MergeEdit> edits = new ArrayList<>();
            Map<String, java.util.Set<String>> known = new java.util.HashMap<>(); // đuôi file → dòng đã có ở các cha
            for (String path : sides.get(0).keySet()) {
                // File chỉ khác một số cha thì đã lấy nguyên từ cha còn lại.
                if (!sides.stream().allMatch(side -> side.containsKey(path))) {
                    continue;
                }
                String newBlob;
                try (TreeWalk tw = TreeWalk.forPath(repo, path, c.getTree())) {
                    if (tw == null) {
                        continue;
                    }
                    newBlob = tw.getObjectId(0).name();
                }
                byte[] content = bytes(newBlob);
                if (isBinary(content)) {
                    continue;
                }
                org.eclipse.jgit.diff.RawText merged = new org.eclipse.jgit.diff.RawText(content);
                boolean[] fresh = new boolean[merged.size()];
                java.util.Arrays.fill(fresh, true);
                for (Map<String, String> side : sides) {
                    boolean[] inserted = new boolean[merged.size()];
                    for (Edit e : org.eclipse.jgit.diff.DiffAlgorithm
                            .getAlgorithm(org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                            .diff(RawTextComparator.WS_IGNORE_ALL, rawText(side.get(path)), merged)) {
                        for (int i = e.getBeginB(); i < e.getEndB(); i++) {
                            inserted[i] = true;
                        }
                    }
                    for (int i = 0; i < fresh.length; i++) {
                        fresh[i] &= inserted[i];
                    }
                }
                List<Integer> candidates = new ArrayList<>();
                int markers = 0;
                for (int i = 0; i < fresh.length; i++) {
                    String line = merged.getString(i);
                    if (!fresh[i] || line.isBlank()) {
                        continue;
                    }
                    if (conflictMarker(line)) {
                        markers++;
                    } else {
                        candidates.add(i);
                    }
                }
                // Đoạn dòng mới liền nhau (chỉ cách nhau bởi dòng trống) mà phần lớn dòng đủ dài đã có ở file khác cùng
                // loại trong cha thì là chép sang, vd. gom bảng từ file migration vào file schema.
                List<Integer> lines = new ArrayList<>();
                int copied = 0;
                for (int start = 0; start < candidates.size(); ) {
                    int end = start + 1;
                    while (end < candidates.size() && blankBetween(merged, candidates.get(end - 1), candidates.get(end))) {
                        end++;
                    }
                    java.util.Set<String> seen = known.computeIfAbsent(extension(path), ext -> linesIn(c.getParents(), ext, walk));
                    int evidence = 0;
                    int found = 0;
                    for (int k = start; k < end; k++) {
                        String n = squeeze(merged.getString(candidates.get(k)));
                        if (n.length() >= COPY_EVIDENCE_CHARS) {
                            evidence++;
                            if (seen.contains(n)) {
                                found++;
                            }
                        }
                    }
                    if (evidence > 0 && 2 * found > evidence) {
                        copied += end - start;
                    } else {
                        lines.addAll(candidates.subList(start, end));
                    }
                    start = end;
                }
                if (!lines.isEmpty() || markers > 0 || copied > 0) {
                    edits.add(new MergeEdit(path, newBlob, lines.stream().mapToInt(Integer::intValue).toArray(), markers,
                            copied));
                }
            }
            return edits;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean blankBetween(org.eclipse.jgit.diff.RawText text, int from, int to) {
        for (int i = from + 1; i < to; i++) {
            if (!text.getString(i).isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static String extension(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(dot);
    }

    /** File lớn hơn chừng này byte không được lấy làm bản gốc để so file chép. */
    static final int MAX_FINGERPRINT_BYTES = 512 * 1024;

    private final java.util.concurrent.ConcurrentHashMap<String, java.util.Set<String>> fingerprints =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Các dòng đủ dài của một file, đã bỏ khoảng trắng và thay tên file (không đuôi, vd. tên class) bằng {@code §}: hai
     * file giống nhau trừ tên class cho cùng một tập dòng.
     */
    public static java.util.Set<String> fingerprintLines(String content, String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        java.util.Set<String> out = new java.util.HashSet<>();
        content.lines().map(GitRepository::squeeze).filter(l -> l.length() >= COPY_EVIDENCE_CHARS)
                .map(l -> base.length() >= 3 ? l.replace(base, "§") : l).forEach(out::add);
        return out;
    }

    /**
     * {@link #fingerprintLines} của mọi file đuôi {@code ext} (vd. {@code .java}) ở commit {@code sha}, theo đường dẫn.
     * Kết quả theo blob được giữ lại giữa các lần gọi. Gọi song song được.
     */
    public Map<String, java.util.Set<String>> fingerprints(String sha, String ext) {
        Map<String, java.util.Set<String>> out = new java.util.TreeMap<>();
        try (RevWalk walk = new RevWalk(repo); TreeWalk tw = new TreeWalk(repo)) {
            tw.reset(walk.parseCommit(ObjectId.fromString(sha)).getTree());
            tw.setRecursive(true);
            while (tw.next()) {
                String path = tw.getPathString();
                if (!extension(path).equals(ext)) {
                    continue;
                }
                String blob = tw.getObjectId(0).name();
                java.util.Set<String> lines = fingerprints.get(blob + ":" + path.substring(path.lastIndexOf('/') + 1));
                if (lines == null) {
                    org.eclipse.jgit.lib.ObjectLoader loader = repo.open(tw.getObjectId(0));
                    byte[] content = loader.getSize() > MAX_FINGERPRINT_BYTES ? null : loader.getCachedBytes();
                    lines = content == null || isBinary(content) ? java.util.Set.of()
                            : java.util.Set.copyOf(fingerprintLines(new String(content, StandardCharsets.UTF_8), path));
                    fingerprints.put(blob + ":" + path.substring(path.lastIndexOf('/') + 1), lines);
                }
                if (!lines.isEmpty()) {
                    out.put(path, lines);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** Dòng bỏ hết khoảng trắng: so như {@link RawTextComparator#WS_IGNORE_ALL}. */
    private static String squeeze(String line) {
        StringBuilder b = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            if (!Character.isWhitespace(line.charAt(i))) {
                b.append(line.charAt(i));
            }
        }
        return b.toString();
    }

    /** Mọi dòng đủ dài (đã bỏ khoảng trắng) của các file có đuôi {@code ext} trong các commit {@code parents}. */
    private java.util.Set<String> linesIn(RevCommit[] parents, String ext, RevWalk walk) {
        java.util.Set<String> lines = new java.util.HashSet<>();
        java.util.Set<String> blobs = new java.util.HashSet<>();
        try (TreeWalk tw = new TreeWalk(repo)) {
            for (RevCommit parent : parents) {
                tw.reset(walk.parseCommit(parent).getTree());
                tw.setRecursive(true);
                while (tw.next()) {
                    if (!extension(tw.getPathString()).equals(ext) || !blobs.add(tw.getObjectId(0).name())) {
                        continue;
                    }
                    byte[] content = bytes(tw.getObjectId(0).name());
                    if (isBinary(content)) {
                        continue;
                    }
                    new String(content, StandardCharsets.UTF_8).lines().map(GitRepository::squeeze)
                            .filter(l -> l.length() >= COPY_EVIDENCE_CHARS).forEach(lines::add);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return lines;
    }

    /** Dòng do git chèn khi có conflict: {@code <<<<<<< nhánh}, {@code =======}, {@code >>>>>>> nhánh}. */
    static boolean conflictMarker(String line) {
        String l = line.stripTrailing();
        return l.equals("=======") || (l.startsWith("<<<<<<<") || l.startsWith(">>>>>>>"))
                && (l.length() == 7 || l.charAt(7) == ' ');
    }

    /**
     * Nhị phân nếu có byte 0 trong 8000 byte đầu, như git. Không dùng cách nhận diện của JGit vì nó coi
     * file văn bản có ký tự \r đứng lẻ (lẫn kiểu xuống dòng Windows) là nhị phân.
     */
    static boolean isBinary(byte[] content) {
        int end = Math.min(content.length, 8000);
        for (int i = 0; i < end; i++) {
            if (content[i] == 0) {
                return true;
            }
        }
        return false;
    }

    /** Blob lớn hơn chừng này byte (video, bản build) không được đọc: coi là file nhị phân. */
    static final long MAX_BLOB_BYTES = 16L * 1024 * 1024;

    /** Thay cho nội dung blob quá lớn: một byte 0 để {@link #isBinary} nhận là nhị phân. */
    private static final byte[] TOO_LARGE = {0};

    private byte[] bytes(String blobId) throws IOException {
        return blobId == null ? new byte[0] : bytes(repo.open(ObjectId.fromString(blobId)), MAX_BLOB_BYTES);
    }

    static byte[] bytes(org.eclipse.jgit.lib.ObjectLoader loader, long limit) throws IOException {
        return loader.getSize() > limit ? TOO_LARGE.clone() : loader.getCachedBytes(Integer.MAX_VALUE).clone();
    }

    private AbstractTreeIterator tree(RevCommit c) throws IOException {
        if (c == null) {
            return new EmptyTreeIterator();
        }
        CanonicalTreeParser p = new CanonicalTreeParser();
        try (ObjectReader reader = repo.newObjectReader()) {
            p.reset(reader, c.getTree().getId());
        }
        return p;
    }

    private static String blob(AbbreviatedObjectId id) {
        return id == null || id.toObjectId().equals(ObjectId.zeroId()) ? null : id.name();
    }

    private static FileChange.Type type(DiffEntry.ChangeType t) {
        return switch (t) {
            case ADD -> FileChange.Type.ADD;
            case MODIFY -> FileChange.Type.MODIFY;
            case DELETE -> FileChange.Type.DELETE;
            case RENAME -> FileChange.Type.RENAME;
            case COPY -> FileChange.Type.COPY;
        };
    }

    /**
     * Số dòng thêm và xóa giữa hai blob khi bỏ qua mọi khoảng trắng, không tính dòng trống.
     * Đổi thụt lề hay xuống dòng vì thế không được tính.
     */
    public int normalizedLinesChanged(String oldBlob, String newBlob) {
        return normalizedLinesChanged(oldBlob, newBlob, i -> 0, i -> 0, 1)[0];
    }

    /**
     * Dòng thêm và dòng bỏ, theo loại.
     *
     * @param added số dòng không trống ở bản mới thuộc các đoạn thay đổi (dòng thêm và dòng sửa)
     * @param removed số dòng bị xóa mà không có dòng nào thay vào: ở mỗi đoạn thay đổi, phần dòng cũ nhiều hơn dòng mới
     */
    public record LineChanges(int[] added, int[] removed) {
    }

    /** Như {@link #normalizedLinesChanged(String, String, java.util.function.IntUnaryOperator, java.util.function.IntUnaryOperator, int)}, nhưng tách dòng thêm và dòng bỏ. */
    public LineChanges lineChanges(String oldBlob, String newBlob, java.util.function.IntUnaryOperator oldClass,
                                   java.util.function.IntUnaryOperator newClass, int classes) {
        org.eclipse.jgit.diff.RawText a = rawText(oldBlob);
        org.eclipse.jgit.diff.RawText b = rawText(newBlob);
        org.eclipse.jgit.diff.EditList edits = org.eclipse.jgit.diff.DiffAlgorithm
                .getAlgorithm(org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                .diff(RawTextComparator.WS_IGNORE_ALL, a, b);
        int[] added = new int[classes];
        int[] removed = new int[classes];
        for (Edit e : edits) {
            int[] old = new int[classes];
            for (int i = e.getBeginA(); i < e.getEndA(); i++) {
                if (!a.getString(i).isBlank()) {
                    old[oldClass.applyAsInt(i)]++;
                }
            }
            int[] now = new int[classes];
            for (int i = e.getBeginB(); i < e.getEndB(); i++) {
                if (!b.getString(i).isBlank()) {
                    now[newClass.applyAsInt(i)]++;
                }
            }
            for (int k = 0; k < classes; k++) {
                added[k] += now[k];
                removed[k] += Math.max(0, old[k] - now[k]);
            }
        }
        return new LineChanges(added, removed);
    }

    public LineChanges lineChanges(String oldBlob, String newBlob) {
        return lineChanges(oldBlob, newBlob, i -> 0, i -> 0, 1);
    }

    /**
     * Như {@link #normalizedLinesChanged(String, String)}, nhưng đếm riêng theo loại của từng dòng.
     *
     * @param oldClass loại (từ 0 đến {@code classes - 1}) của dòng thứ i (đếm từ 0) ở bản cũ
     * @param newClass loại của dòng thứ i ở bản mới
     * @return số dòng thay đổi của mỗi loại
     */
    public int[] normalizedLinesChanged(String oldBlob, String newBlob, java.util.function.IntUnaryOperator oldClass,
                                        java.util.function.IntUnaryOperator newClass, int classes) {
        org.eclipse.jgit.diff.RawText a = rawText(oldBlob);
        org.eclipse.jgit.diff.RawText b = rawText(newBlob);
        org.eclipse.jgit.diff.EditList edits = org.eclipse.jgit.diff.DiffAlgorithm
                .getAlgorithm(org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                .diff(RawTextComparator.WS_IGNORE_ALL, a, b);
        int[] count = new int[classes];
        for (Edit e : edits) {
            for (int i = e.getBeginA(); i < e.getEndA(); i++) {
                if (!a.getString(i).isBlank()) {
                    count[oldClass.applyAsInt(i)]++;
                }
            }
            for (int i = e.getBeginB(); i < e.getEndB(); i++) {
                if (!b.getString(i).isBlank()) {
                    count[newClass.applyAsInt(i)]++;
                }
            }
        }
        return count;
    }

    private org.eclipse.jgit.diff.RawText rawText(String blob) {
        if (blob == null) {
            return org.eclipse.jgit.diff.RawText.EMPTY_TEXT;
        }
        try {
            return new org.eclipse.jgit.diff.RawText(bytes(blob));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Một file ở HEAD. */
    public record TrackedFile(String path, String blob, boolean binary) {
    }

    /** Mọi file đang có ở HEAD. */
    public List<TrackedFile> filesAtHead() throws IOException {
        return filesAt(head());
    }

    /** Mọi file có trong commit {@code commit}. */
    public List<TrackedFile> filesAt(String commit) throws IOException {
        List<TrackedFile> files = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repo);
             org.eclipse.jgit.treewalk.TreeWalk tw = new org.eclipse.jgit.treewalk.TreeWalk(repo)) {
            tw.addTree(walk.parseCommit(ObjectId.fromString(commit)).getTree());
            tw.setRecursive(true);
            while (tw.next()) {
                if (tw.getFileMode(0).getObjectType() != org.eclipse.jgit.lib.Constants.OBJ_BLOB) {
                    continue; // submodule
                }
                ObjectId id = tw.getObjectId(0);
                byte[] head = new byte[8000];
                int n;
                try (java.io.InputStream in = repo.open(id).openStream()) {
                    n = in.readNBytes(head, 0, head.length);
                }
                boolean binary = isBinary(java.util.Arrays.copyOf(head, n));
                files.add(new TrackedFile(tw.getPathString(), id.name(), binary));
            }
        }
        return files;
    }

    /** {@code true} nếu commit {@code commit} có file hay thư mục {@code path} (không có dấu / ở cuối). */
    public boolean exists(String commit, String path) {
        try (RevWalk walk = new RevWalk(repo)) {
            try (TreeWalk tw = TreeWalk.forPath(repo, path, walk.parseCommit(ObjectId.fromString(commit)).getTree())) {
                return tw != null;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Nội dung UTF-8 của một blob; chuỗi rỗng nếu {@code blobId} là {@code null}. */
    public String read(String blobId) {
        if (blobId == null) {
            return "";
        }
        try {
            return new String(bytes(blobId), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        repo.close();
    }
}
