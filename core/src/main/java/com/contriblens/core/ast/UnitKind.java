package com.contriblens.core.ast;

/** Loại của một đơn vị thay đổi trong code có cây cú pháp (Java, JavaScript, TypeScript, CSS). */
public enum UnitKind {
    /** Câu lệnh trong thân hàm. */
    LOGIC("logic"),
    /** Khai báo class, method, field… */
    STRUCTURE("cấu trúc"),
    /** Getter, setter, equals, hashCode, toString, constructor chỉ gán field. */
    BOILERPLATE("boilerplate"),
    /** Code trong một hàm test không có lời gọi assert/verify nào. */
    TEST_WITHOUT_ASSERT("test không có assert"),
    /** Hàm chép lại thân của một hàm đã có. */
    DUPLICATE("code nhân bản"),
    /** Code chỉ được chuyển chỗ (sang file hoặc class khác) trong cùng commit. */
    MOVED("chỉ di chuyển"),
    /** Thay đổi đã được giải thích bằng refactoring (vd. sửa mọi chỗ gọi sau khi đổi tên hàm). */
    REFACTORING("do refactoring"),
    /** Phần tử JSX (thẻ giao diện), không tính thuộc tính giao diện. */
    MARKUP("giao diện (thẻ)"),
    /** Chỉ đổi cách trình bày: thuộc tính className, style, sx… của JSX, hoặc khai báo CSS. */
    STYLE("trình bày (style)"),
    /**
     * Dữ liệu, không phải code: giá trị hằng trong object hay mảng ở ngoài hàm, dòng của file dịch hay file
     * dữ liệu mẫu, dòng thuộc câu lệnh INSERT trong SQL.
     */
    DATA("dữ liệu (bản dịch, dữ liệu mẫu)"),
    /** Import hoặc khai báo package. */
    IMPORT("import"),
    /** Javadoc, hoặc JSDoc trong JavaScript/TypeScript. */
    JAVADOC("javadoc");

    private final String label;

    UnitKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Đơn vị giao diện: tính vào chiều Giao diện thay vì Khối lượng, trừ khi nằm trong file test. */
    public boolean ui() {
        return this == MARKUP || this == STYLE;
    }
}
