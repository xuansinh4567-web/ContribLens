package com.contriblens.core.ast;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Kết quả so sánh hai phiên bản của một file Java.
 *
 * @param units các đơn vị thay đổi, mỗi câu lệnh hoặc khai báo xuất hiện một lần
 * @param moves số lần GumTree thấy một khối code chỉ đổi vị trí trong file
 * @param parseFailed không dựng được AST (file hỏng cú pháp nặng); khi đó {@code units} rỗng
 */
public record JavaFileDiff(List<ChangeUnit> units, int moves, boolean parseFailed) {

    public JavaFileDiff {
        units = List.copyOf(units);
    }

    public Map<UnitKind, Integer> counts() {
        Map<UnitKind, Integer> m = new EnumMap<>(UnitKind.class);
        for (ChangeUnit u : units) {
            m.merge(u.kind(), 1, Integer::sum);
        }
        return m;
    }

    public int count(UnitKind kind) {
        return (int) units.stream().filter(u -> u.kind() == kind).count();
    }
}
