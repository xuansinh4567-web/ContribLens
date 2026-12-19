package com.contriblens.core.ast;

/** Loại của một đơn vị thay đổi trong code Java. */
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
    /** Import hoặc khai báo package. */
    IMPORT("import"),
    /** Javadoc. */
    JAVADOC("javadoc");

    private final String label;

    UnitKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
