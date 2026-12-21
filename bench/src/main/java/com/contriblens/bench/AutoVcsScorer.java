package com.contriblens.bench;

import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.CommitReport;
import com.contriblens.core.ast.FileDiff;
import com.contriblens.core.ast.JavaDiffer;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;

import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tái hiện gần đúng cách tính của AutoVCS (ICSE-SEET 2023), không phải chạy chính AutoVCS: chỉ đo file Java, mỗi thay
 * đổi trên cây cú pháp (câu lệnh, khai báo, kể cả di chuyển, chép lại, xóa) được 1 điểm, bỏ getter, setter, equals,
 * hashCode, toString; không nhận ra revert, không bù trừ commit viết lại; merge không tính. Bộ diff là GumTree của
 * ContribLens thay cho ChangeDistiller. Để không thiên vị, bản tái hiện dùng chung bộ lọc file với ContribLens (bỏ thư
 * mục build, thư viện, file sinh tự động), nên chênh lệch giữa hai bên chỉ đến từ cách chấm điểm.
 */
final class AutoVcsScorer {

    /** Loại đơn vị không được tính: AutoVCS bỏ boilerplate; import và Javadoc không phải thay đổi trên câu lệnh. */
    private static final Set<UnitKind> SKIPPED = EnumSet.of(UnitKind.BOILERPLATE, UnitKind.IMPORT, UnitKind.JAVADOC);

    /** Điểm theo commit, giữ giữa các lần chạy vì lịch sử gốc không đổi. */
    private final Map<String, Double> bySha = new HashMap<>();
    private final JavaDiffer differ = new JavaDiffer();
    private final FileClassifier classifier = new FileClassifier();

    /** Điểm của từng thành viên. */
    Map<String, Double> points(AnalysisReport r, Path dir) throws IOException {
        List<CommitReport> counted = r.commits().stream().filter(c -> !c.merge() && c.inWindow()).toList();
        if (counted.stream().anyMatch(c -> !bySha.containsKey(c.sha()))) {
            try (GitRepository repo = GitRepository.open(dir)) {
                for (CommitInfo c : repo.history(r.head())) {
                    if (c.parents().size() <= 1 && !bySha.containsKey(c.sha())) {
                        bySha.put(c.sha(), score(repo, c));
                    }
                }
            }
        }
        Map<String, Double> points = new HashMap<>();
        for (CommitReport c : counted) {
            points.merge(c.memberId(), bySha.getOrDefault(c.sha(), 0.0), Double::sum);
        }
        return points;
    }

    private double score(GitRepository repo, CommitInfo c) {
        double points = 0;
        for (FileChange f : c.changes()) {
            String path = f.path();
            if (f.binary() || path == null || !path.endsWith(".java")) {
                continue;
            }
            String before = f.oldBlob() == null ? "" : repo.read(f.oldBlob());
            String after = f.newBlob() == null ? "" : repo.read(f.newBlob());
            if (classifier.classify(path, false, f.newBlob() == null ? null : after).kind() == FileKind.IGNORED) {
                continue;
            }
            FileDiff d = differ.diff(before, after, false);
            if (d.parseFailed()) {
                continue;
            }
            points += count(d.counts()) + count(d.deletedCounts());
        }
        return points;
    }

    private static double count(Map<UnitKind, Integer> counts) {
        return counts.entrySet().stream().filter(e -> !SKIPPED.contains(e.getKey())).mapToInt(Map.Entry::getValue).sum();
    }
}
