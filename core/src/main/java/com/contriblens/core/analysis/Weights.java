package com.contriblens.core.analysis;

import com.contriblens.core.ast.UnitKind;

/**
 * Trọng số của thuật toán. Được ghi kèm báo cáo để mọi con số đều tra lại được.
 *
 * @param logic câu lệnh trong thân hàm
 * @param structure khai báo class, method, field
 * @param boilerplate getter, setter, equals, hashCode, toString, constructor chỉ gán field
 * @param testWithoutAssert code trong hàm test không có assert
 * @param duplicate hàm chép lại thân của hàm đã có
 * @param javadoc mỗi khối Javadoc thêm hoặc sửa (tính vào chiều Tài liệu)
 * @param otherCodeLine mỗi dòng code ngôn ngữ khác Java thêm hoặc xóa, không tính dòng chỉ đổi khoảng trắng
 * @param configLine mỗi dòng file cấu hình hoặc build
 * @param docLine mỗi dòng tài liệu (README, *.md)
 * @param refactoring mỗi refactoring (đổi tên, di chuyển) RefactoringMiner tìm thấy
 * @param refactoringCapPerCommit tối đa điểm refactoring cho một commit
 * @param markup mỗi phần tử JSX thêm, xóa hoặc sửa
 * @param style mỗi thuộc tính giao diện JSX (className, style, sx…) hoặc khai báo CSS
 * @param data mỗi giá trị hằng trong object, mảng ở ngoài hàm (cấu hình, bản dịch, dữ liệu mẫu)
 * @param dataCapPerCommit tối đa điểm dữ liệu cho một commit: sinh hàng nghìn dòng seed hay bản dịch không tốn công
 *                         tương ứng
 * @param deletion hệ số cho code, dòng bị xóa mà không viết gì thay vào, nhân với trọng số của loại đó. Mặc định 0:
 *                 xóa không được điểm, chỉ được ghi ở chiều Dọn dẹp
 */
public record Weights(double logic, double structure, double boilerplate, double testWithoutAssert,
                      double duplicate, double javadoc, double otherCodeLine, double configLine,
                      double docLine, double refactoring, double refactoringCapPerCommit,
                      double markup, double style, double data, double dataCapPerCommit, double deletion) {

    public static Weights defaults() {
        return new Weights(1.0, 0.5, 0.1, 0.1, 0.1, 1.0, 0.5, 0.2, 0.2, 1.0, 10.0, 0.5, 0.1, 0.05, 5.0, 0.0);
    }

    /** Trọng số của một đơn vị code; Javadoc được tính riêng vào chiều Tài liệu. */
    public double of(UnitKind kind) {
        return switch (kind) {
            case LOGIC -> logic;
            case STRUCTURE -> structure;
            case BOILERPLATE -> boilerplate;
            case TEST_WITHOUT_ASSERT -> testWithoutAssert;
            case DUPLICATE -> duplicate;
            case JAVADOC -> javadoc;
            case MARKUP -> markup;
            case STYLE -> style;
            case DATA -> data;
            case MOVED, REFACTORING, IMPORT -> 0;
        };
    }
}
