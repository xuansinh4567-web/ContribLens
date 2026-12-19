package com.contriblens.core.analysis;

import com.contriblens.core.identity.Aliases;

import java.time.Instant;
import java.util.List;

/**
 * Tùy chọn một lần phân tích.
 *
 * @param mergeByName gộp các danh tính chưa khai báo có cùng tên
 * @param ignoreGlobs mẫu đường dẫn bỏ qua thêm
 * @param since chỉ tính commit từ thời điểm này (có thể {@code null})
 * @param until chỉ tính commit trước thời điểm này (có thể {@code null})
 * @param blame chạy {@code git blame} ở HEAD (cần git dòng lệnh)
 * @param weights trọng số chấm điểm
 */
public record AnalysisOptions(Aliases aliases, boolean mergeByName, List<String> ignoreGlobs,
                              Instant since, Instant until, boolean blame, Weights weights) {

    public AnalysisOptions {
        weights = weights == null ? Weights.defaults() : weights;
        aliases = aliases == null ? Aliases.empty() : aliases;
        ignoreGlobs = ignoreGlobs == null ? List.of() : List.copyOf(ignoreGlobs);
    }

    public static AnalysisOptions defaults() {
        return new AnalysisOptions(Aliases.empty(), true, List.of(), null, null, true, Weights.defaults());
    }

    public AnalysisOptions withAliases(Aliases a) {
        return new AnalysisOptions(a, mergeByName, ignoreGlobs, since, until, blame, weights);
    }

    public AnalysisOptions withMergeByName(boolean m) {
        return new AnalysisOptions(aliases, m, ignoreGlobs, since, until, blame, weights);
    }

    public AnalysisOptions withIgnoreGlobs(List<String> g) {
        return new AnalysisOptions(aliases, mergeByName, g, since, until, blame, weights);
    }

    public AnalysisOptions withWindow(Instant from, Instant to) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, from, to, blame, weights);
    }

    public AnalysisOptions withBlame(boolean b) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, b, weights);
    }

    public AnalysisOptions withWeights(Weights w) {
        return new AnalysisOptions(aliases, mergeByName, ignoreGlobs, since, until, blame, w);
    }

    boolean inWindow(Instant t) {
        return (since == null || !t.isBefore(since)) && (until == null || t.isBefore(until));
    }
}
