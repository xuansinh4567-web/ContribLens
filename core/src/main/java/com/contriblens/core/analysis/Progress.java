package com.contriblens.core.analysis;

/** Nhận thông báo tiến độ của một lần phân tích, để giao diện in ra cho người dùng. */
public interface Progress {

    /** Bắt đầu một bước; {@code total} là số việc của bước, hoặc âm nếu không biết trước. */
    void start(String stage, int total);

    /** Xong một việc trong bước hiện tại. */
    void advance();

    /** Xong bước hiện tại sau {@code seconds} giây. */
    void finish(double seconds);

    /** Không in gì. */
    Progress NONE = new Progress() {
        @Override
        public void start(String stage, int total) {
        }

        @Override
        public void advance() {
        }

        @Override
        public void finish(double seconds) {
        }
    };
}
