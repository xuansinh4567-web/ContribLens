package com.contriblens.core.analysis;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Di chuyển file mà git không nhận ra là đổi tên: một file bị xóa và một file khác được thêm, trong cùng commit
 * hoặc cách nhau tối đa 7 ngày, có tập dòng (đã bỏ khoảng trắng) giống nhau trên 70%.
 *
 * <p>Thường gặp khi tổ chức lại thư mục qua hai commit (chép sang chỗ mới, vài giờ sau mới xóa chỗ cũ), hoặc khi
 * vừa chuyển vừa sửa nhiều nên git không ghép được. File bị xóa không được tính điểm; file được thêm chỉ được tính
 * phần khác với file bị xóa.
 */
final class FileMoves {

    static final double MIN_SIMILARITY = 0.7;
    static final Duration WINDOW = Duration.ofDays(7);
    /** File ngắn hơn (số dòng có nội dung) dễ giống nhau một cách tình cờ. */
    static final int MIN_LINES = 5;

    /**
     * Một lần di chuyển.
     *
     * @param oldBlob nội dung file cũ ngay trước khi bị xóa
     */
    record Move(String deleteSha, String oldPath, String oldBlob, String addSha, String newPath, Instant deletedAt,
                Instant addedAt, double similarity) {

        long days() {
            return Math.abs(Duration.between(deletedAt, addedAt).toDays());
        }
    }

    static final FileMoves NONE = new FileMoves();

    private final Map<String, Move> byAdd = new HashMap<>();
    private final Map<String, Move> byDelete = new HashMap<>();

    private FileMoves() {
    }

    /**
     * Tìm các lần di chuyển trong lịch sử (theo thứ tự thời gian). Mỗi file bị xóa ghép với nhiều nhất một file được
     * thêm, ưu tiên cặp giống nhau nhất. Không ghép một file với chính lần xóa nó sau này, và không ghép khi file được
     * thêm có trước cả file bị xóa.
     */
    static FileMoves find(List<CommitInfo> history, GitRepository repo, FileClassifier classifier) {
        // order: vị trí commit trong lịch sử; born: vị trí commit tạo ra file (-1 nếu có từ trước lịch sử).
        record Event(CommitInfo commit, int order, FileChange change, String ext, int born) {
        }
        List<Event> adds = new ArrayList<>();
        List<Event> deletes = new ArrayList<>();
        Map<String, Integer> born = new HashMap<>();
        for (int i = 0; i < history.size(); i++) {
            CommitInfo c = history.get(i);
            if (c.isMerge()) {
                continue;
            }
            for (FileChange f : c.changes()) {
                int bornAt = -1;
                switch (f.type()) {
                    case ADD, COPY -> born.put(f.newPath(), i);
                    case RENAME -> born.put(f.newPath(), born.getOrDefault(f.oldPath(), -1));
                    case DELETE -> bornAt = born.getOrDefault(f.oldPath(), -1);
                    default -> {
                    }
                }
                if (f.binary() || !classifier.classify(f.path(), false).kind().isCode()) {
                    continue;
                }
                if (f.type() == FileChange.Type.ADD) {
                    adds.add(new Event(c, i, f, extension(f.path()), i));
                } else if (f.type() == FileChange.Type.DELETE) {
                    deletes.add(new Event(c, i, f, extension(f.path()), bornAt));
                }
            }
        }
        FileMoves moves = new FileMoves();
        if (deletes.isEmpty()) {
            return moves;
        }
        record Candidate(Event add, Event del, double score) {
        }
        List<Candidate> candidates = new ArrayList<>();
        Map<String, Map<String, Integer>> lines = new HashMap<>();
        for (Event add : adds) {
            Instant addedAt = add.commit().authoredAt();
            for (Event del : deletes) {
                Instant deletedAt = del.commit().authoredAt();
                // Xóa rồi mới thêm (kể cả cùng commit): luôn có thể là di chuyển. Thêm rồi mới xóa (chép sang chỗ
                // mới trước): file bị xóa phải là file khác, có từ trước khi thêm.
                boolean copiedFirst = add.order() < del.order();
                if (!del.ext().equals(add.ext())
                        || Duration.between(deletedAt, addedAt).abs().compareTo(WINDOW) > 0
                        || copiedFirst && (del.change().oldPath().equals(add.change().newPath()) || del.born() >= add.order())) {
                    continue;
                }
                Map<String, Integer> a = lines.computeIfAbsent(add.change().newBlob(), b -> normalizedLines(repo.read(b)));
                Map<String, Integer> d = lines.computeIfAbsent(del.change().oldBlob(), b -> normalizedLines(repo.read(b)));
                double score = similarity(a, d);
                if (score >= MIN_SIMILARITY) {
                    candidates.add(new Candidate(add, del, score));
                }
            }
        }
        candidates.sort(java.util.Comparator.comparingDouble(Candidate::score).reversed());
        for (Candidate cand : candidates) {
            Event add = cand.add();
            Event del = cand.del();
            if (moves.byAdd.containsKey(key(add.commit().sha(), add.change().newPath()))
                    || moves.byDelete.containsKey(key(del.commit().sha(), del.change().oldPath()))) {
                continue;
            }
            Move m = new Move(del.commit().sha(), del.change().oldPath(), del.change().oldBlob(),
                    add.commit().sha(), add.change().newPath(), del.commit().authoredAt(),
                    add.commit().authoredAt(), cand.score());
            moves.byAdd.put(key(m.addSha(), m.newPath()), m);
            moves.byDelete.put(key(m.deleteSha(), m.oldPath()), m);
        }
        return moves;
    }

    /** File {@code path} được thêm ở commit {@code sha} là file chuyển từ chỗ khác. */
    Optional<Move> addedFrom(String sha, String path) {
        return Optional.ofNullable(byAdd.get(key(sha, path)));
    }

    /** File {@code path} bị xóa ở commit {@code sha} vì đã (hoặc sẽ) chuyển sang chỗ khác. */
    Optional<Move> deletedTo(String sha, String path) {
        return Optional.ofNullable(byDelete.get(key(sha, path)));
    }

    int size() {
        return byAdd.size();
    }

    /** Số dòng chung (tính cả lặp) chia cho số dòng của file dài hơn. */
    static double similarity(Map<String, Integer> a, Map<String, Integer> b) {
        int sizeA = a.values().stream().mapToInt(Integer::intValue).sum();
        int sizeB = b.values().stream().mapToInt(Integer::intValue).sum();
        if (Math.max(sizeA, sizeB) < MIN_LINES) {
            return 0;
        }
        int common = 0;
        for (var e : a.entrySet()) {
            common += Math.min(e.getValue(), b.getOrDefault(e.getKey(), 0));
        }
        return (double) common / Math.max(sizeA, sizeB);
    }

    /**
     * Dòng đã bỏ khoảng trắng, không tính import, package và dòng quá ngắn (dấu ngoặc): những dòng này giống nhau ở
     * mọi file cùng loại, nên hai class nhỏ khác hẳn nhau vẫn có thể giống nhau trên 70% nếu đếm chúng.
     */
    static Map<String, Integer> normalizedLines(String text) {
        Map<String, Integer> counts = new HashMap<>();
        for (String line : text.split("\n")) {
            String l = line.replaceAll("\\s+", "");
            if (l.length() >= 4 && !l.startsWith("import") && !l.startsWith("package")) {
                counts.merge(l, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static String extension(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
    }

    private static String key(String sha, String path) {
        return sha + '\0' + path;
    }
}
