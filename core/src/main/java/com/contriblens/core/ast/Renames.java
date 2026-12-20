package com.contriblens.core.ast;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Các cặp đổi tên (tên cũ, tên mới) trong một commit, do RefactoringMiner phát hiện.
 * Một chỗ sửa mà chỉ thay tên cũ bằng tên mới (khai báo hoặc nơi dùng) không được tính là code mới.
 */
public final class Renames {

    public static final Renames NONE = new Renames(List.of());

    /** Một cặp đổi tên. */
    public record Pair(String before, String after) {
    }

    private final Map<String, String> pairs = new LinkedHashMap<>();

    public Renames(Collection<Pair> pairs) {
        for (Pair p : pairs) {
            if (!p.before().isEmpty() && !p.after().isEmpty() && !p.before().equals(p.after())) {
                this.pairs.putIfAbsent(p.before() + "\u0000" + p.after(), p.after());
            }
        }
    }

    public boolean isEmpty() {
        return pairs.isEmpty();
    }

    public int size() {
        return pairs.size();
    }

    /** Các cặp đổi tên, theo thứ tự đã thêm. */
    public List<Pair> pairs() {
        return pairs.keySet().stream().map(k -> {
            int sep = k.indexOf('\u0000');
            return new Pair(k.substring(0, sep), k.substring(sep + 1));
        }).toList();
    }

    /** Chuỗi đại diện cho tập cặp đổi tên, dùng làm khóa cache. */
    public String key() {
        return String.join("\u0001", pairs.keySet());
    }

    /** {@code true} nếu đổi nhãn {@code oldLabel} thành {@code newLabel} chỉ là áp dụng một cặp đổi tên. */
    boolean explains(String oldLabel, String newLabel) {
        if (pairs.isEmpty() || oldLabel == null || newLabel == null) {
            return false;
        }
        for (String key : pairs.keySet()) {
            int sep = key.indexOf('\u0000');
            String before = key.substring(0, sep);
            String after = key.substring(sep + 1);
            if (oldLabel.equals(before) && newLabel.equals(after)) {
                return true;
            }
            // Tên đầy đủ hoặc kiểu có tham số, vd. shop.OldName hay List<OldName>.
            String replaced = oldLabel.replaceAll("\\b" + Pattern.quote(before) + "\\b",
                    java.util.regex.Matcher.quoteReplacement(after));
            if (!replaced.equals(oldLabel) && replaced.equals(newLabel)) {
                return true;
            }
        }
        return false;
    }
}
