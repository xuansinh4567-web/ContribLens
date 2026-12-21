package com.contriblens.bench;

import java.io.IOException;

/** Một chiêu thổi phồng: Mallory chỉ dùng đúng chiêu này, không làm gì có ích. */
public interface Tactic {

    /** Số thứ tự trong kế hoạch (1–17). */
    int id();

    /** Tên ngắn để in vào bảng kết quả. */
    String name();

    /**
     * Áp chiêu lên bản sao: sửa file rồi commit bằng tên Mallory.
     *
     * @return {@code false} nếu repo không có thứ chiêu này cần (vd. không có JSX), khi đó không commit gì
     */
    boolean apply(Workspace w) throws IOException;
}
