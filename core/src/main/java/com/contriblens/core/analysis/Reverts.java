package com.contriblens.core.analysis;

import com.contriblens.core.git.CommitInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Commit revert và commit bị revert triệt tiêu nhau: cả hai không được tính điểm.
 * Nhận ra bằng dòng {@code This reverts commit <sha>} mà {@code git revert} tự ghi.
 */
final class Reverts {

    private static final Pattern REVERT = Pattern.compile("This reverts commit ([0-9a-f]{7,40})");

    private Reverts() {
    }

    static void apply(List<CommitReport> commits, List<CommitInfo> history) {
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < commits.size(); i++) {
            index.put(commits.get(i).sha(), i);
        }
        for (int i = 0; i < history.size(); i++) {
            Matcher m = REVERT.matcher(history.get(i).message());
            if (!m.find()) {
                continue;
            }
            Integer target = find(index, m.group(1));
            if (target == null || target == i) {
                continue;
            }
            CommitReport reverted = commits.get(target);
            CommitReport revert = commits.get(i);
            commits.set(target, reverted.voided("Đã bị revert ở commit " + revert.shortSha() + ", không tính điểm"));
            commits.set(i, revert.voided("Revert commit " + reverted.shortSha() + ", không tính điểm"));
        }
    }

    private static Integer find(Map<String, Integer> index, String prefix) {
        if (prefix.length() == 40) {
            return index.get(prefix);
        }
        Integer found = null;
        for (var e : index.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                if (found != null) {
                    return null; // mơ hồ
                }
                found = e.getValue();
            }
        }
        return found;
    }
}
