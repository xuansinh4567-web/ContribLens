package com.contriblens.core.ast;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Kết quả so sánh hai phiên bản của một file có cây cú pháp (Java, JavaScript, TypeScript, CSS).
 *
 * @param units các đơn vị thay đổi, mỗi câu lệnh hoặc khai báo xuất hiện một lần
 * @param moves số lần GumTree thấy một khối code chỉ đổi vị trí trong file
 * @param parseFailed không dựng được AST (file hỏng cú pháp nặng); khi đó {@code units} rỗng
 * @param addedMethods method có thân xuất hiện ở bản mới mà không có ở bản cũ
 * @param removedMethods method có thân ở bản cũ mà không còn ở bản mới
 */
public record FileDiff(List<ChangeUnit> units, int moves, boolean parseFailed,
                           List<MethodBody> addedMethods, List<MethodBody> removedMethods) {

    /** Loại đơn vị có thể bị hạ xuống "chỉ di chuyển" hoặc "nhân bản". */
    private static final Set<UnitKind> CODE = EnumSet.of(
            UnitKind.LOGIC, UnitKind.STRUCTURE, UnitKind.BOILERPLATE, UnitKind.TEST_WITHOUT_ASSERT,
            UnitKind.MARKUP, UnitKind.STYLE, UnitKind.DATA);

    public FileDiff {
        units = List.copyOf(units);
        addedMethods = List.copyOf(addedMethods);
        removedMethods = List.copyOf(removedMethods);
    }

    /** Số đơn vị thêm hoặc sửa, theo loại; không tính đơn vị bị xóa. */
    public Map<UnitKind, Integer> counts() {
        return counts(false);
    }

    /** Số đơn vị bị xóa, theo loại. */
    public Map<UnitKind, Integer> deletedCounts() {
        return counts(true);
    }

    private Map<UnitKind, Integer> counts(boolean deleted) {
        Map<UnitKind, Integer> m = new EnumMap<>(UnitKind.class);
        for (ChangeUnit u : units) {
            if (u.deleted() == deleted) {
                m.merge(u.kind(), 1, Integer::sum);
            }
        }
        return m;
    }

    /** Số đơn vị thêm hoặc sửa thuộc loại {@code kind}. */
    public int count(UnitKind kind) {
        return (int) units.stream().filter(u -> u.kind() == kind && !u.deleted()).count();
    }

    /**
     * Đổi loại các đơn vị code thuộc những method trong {@code owners} thành {@code kind}.
     * Với {@link UnitKind#MOVED}, Javadoc của method cũng đi theo.
     */
    public FileDiff reclassify(Set<String> owners, UnitKind kind) {
        if (owners.isEmpty()) {
            return this;
        }
        List<ChangeUnit> changed = units.stream()
                .map(u -> ownedBy(u.owner(), owners)
                        && (CODE.contains(u.kind()) || (kind == UnitKind.MOVED && u.kind() == UnitKind.JAVADOC))
                        ? new ChangeUnit(kind, u.nodeType(), u.owner(), u.deleted()) : u)
                .toList();
        return new FileDiff(changed, moves, parseFailed, addedMethods, removedMethods);
    }

    /**
     * Đổi loại mọi đơn vị code và Javadoc được thêm (không gồm đơn vị bị xóa) thành {@code kind}: dùng cho file mới
     * chép gần nguyên từ file đã có.
     */
    public FileDiff reclassifyAll(UnitKind kind) {
        List<ChangeUnit> changed = units.stream()
                .map(u -> !u.deleted() && (CODE.contains(u.kind()) || u.kind() == UnitKind.JAVADOC)
                        ? new ChangeUnit(kind, u.nodeType(), u.owner(), u.deleted()) : u)
                .toList();
        return new FileDiff(changed, moves, parseFailed, addedMethods, removedMethods);
    }

    /** Đơn vị thuộc một trong các hàm đã cho, kể cả hàm lồng bên trong nó (vd. handler trong component). */
    private static boolean ownedBy(String owner, Set<String> owners) {
        if (owners.contains(owner)) {
            return true;
        }
        for (int i = owner.lastIndexOf('.'); i > 0; i = owner.lastIndexOf('.', i - 1)) {
            if (owners.contains(owner.substring(0, i))) {
                return true;
            }
        }
        return false;
    }
}
