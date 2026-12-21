package com.contriblens.core.analysis;

import com.contriblens.core.identity.Aliases;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Tùy chọn một lần phân tích.
 *
 * @param mergeByName gộp các danh tính chưa khai báo có cùng tên
 * @param ignoreGlobs mẫu đường dẫn bỏ qua thêm
 * @param since chỉ tính commit từ thời điểm này (có thể {@code null})
 * @param until chỉ tính commit trước thời điểm này (có thể {@code null})
 * @param blame chạy {@code git blame} ở đầu nhánh (cần git dòng lệnh)
 * @param weights trọng số chấm điểm
 * @param refactorings chạy RefactoringMiner để nhận diện đổi tên và di chuyển
 * @param branch nhánh cần phân tích, hoặc {@code null} để dùng nhánh mặc định của repo
 * @param progress nơi nhận thông báo tiến độ
 * @param cacheDir thư mục lưu kết quả để lần chạy sau dùng lại (xem {@link ResultCache}), hoặc {@code null} để không lưu
 * @param squashMerges commit squash của pull request (mã) → các commit gốc của pull request; khi kho còn đủ các commit
 *                     gốc, điểm của commit squash được chia theo số dòng có nghĩa mỗi người viết trong đó
 */
public record AnalysisOptions(Aliases aliases, boolean mergeByName, List<String> ignoreGlobs,
                              Instant since, Instant until, boolean blame, Weights weights,
                              boolean refactorings, String branch, Progress progress, java.nio.file.Path cacheDir,
                              Map<String, List<String>> squashMerges) {

    public AnalysisOptions {
        weights = weights == null ? Weights.defaults() : weights;
        aliases = aliases == null ? Aliases.empty() : aliases;
        ignoreGlobs = ignoreGlobs == null ? List.of() : List.copyOf(ignoreGlobs);
        progress = progress == null ? Progress.NONE : progress;
        squashMerges = squashMerges == null ? Map.of() : Map.copyOf(squashMerges);
    }

    public static AnalysisOptions defaults() {
        return new AnalysisOptions(Aliases.empty(), true, List.of(), null, null, true, Weights.defaults(), true,
                null, Progress.NONE, null, Map.of());
    }

    public AnalysisOptions withAliases(Aliases a) {
        return new AnalysisOptions(a, mergeByName, ignoreGlobs, since, until, blame, weights, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withMergeByName(boolean m) {
        return new AnalysisOptions(aliases, m, ignoreGlobs, since, until, blame, weights, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withIgnoreGlobs(List<String> g) {
        return new AnalysisOptions(aliases, mergeByName, g, since, until, blame, weights, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withWindow(Instant from, Instant to) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, from, to, blame, weights, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withBlame(boolean b) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, b, weights, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withWeights(Weights w) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, w, refactorings, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withRefactorings(boolean r) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, weights, r, branch, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withBranch(String b) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, weights, refactorings, b, progress, cacheDir, squashMerges);
    }

    public AnalysisOptions withProgress(Progress p) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, weights, refactorings, branch, p, cacheDir, squashMerges);
    }

    public AnalysisOptions withCacheDir(java.nio.file.Path dir) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, weights, refactorings, branch, progress, dir, squashMerges);
    }

    public AnalysisOptions withSquashMerges(Map<String, List<String>> m) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, weights, refactorings, branch, progress, cacheDir, m);
    }

    boolean inWindow(Instant t) {
        return (since == null || !t.isBefore(since)) && (until == null || t.isBefore(until));
    }
}
