package com.contriblens.core.analysis;

import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.filter.IgnoreReason;

import java.util.Map;

/**
 * Một file trong một commit và cách nó được đo.
 *
 * @param units số đơn vị thay đổi theo loại (file có cây cú pháp: Java, JavaScript, TypeScript, CSS)
 * @param normalizedLines số dòng thêm/xóa không tính dòng trống và dòng chỉ đổi khoảng trắng (file đếm theo dòng)
 * @param rough điểm tính theo dòng ("phân tích thô"), không theo AST
 * @param parseFailed file có cú pháp lỗi nên được tính như file thô
 */
public record FileReport(String path, String oldPath, FileKind kind, IgnoreReason ignoreReason,
                         int linesAdded, int linesDeleted, Map<UnitKind, Integer> units, int normalizedLines,
                         boolean rough, boolean parseFailed, Contribution contribution) {

    public FileReport {
        units = units == null ? Map.of() : Map.copyOf(units);
        contribution = contribution == null ? Contribution.ZERO : contribution;
    }

    static FileReport ignored(String path, String oldPath, FileKind kind, IgnoreReason reason, int added, int deleted) {
        return new FileReport(path, oldPath, kind, reason, added, deleted, Map.of(), 0, false, false, Contribution.ZERO);
    }

    FileReport withContribution(Map<UnitKind, Integer> newUnits, Contribution c) {
        return new FileReport(path, oldPath, kind, ignoreReason, linesAdded, linesDeleted, newUnits, normalizedLines,
                rough, parseFailed, c);
    }
}
