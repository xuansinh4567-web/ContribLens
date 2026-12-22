package com.contriblens.llm;

import com.fasterxml.jackson.databind.JsonNode;

/** Một mô hình ngôn ngữ trả lời theo JSON schema. Interface để không khóa chặt vào một nhà cung cấp, và để test không gọi mạng. */
public interface Llm {

    /** Tên model, ghi vào báo cáo và khóa cache. */
    String model();

    /** Hỏi một câu. Không ném lỗi khi model từ chối hay mạng hỏng: xem {@link Answer#status()}. */
    Answer ask(Question q);

    /** Câu trả lời đã có sẵn, không cần gọi model. */
    default boolean cached(Question q) {
        return false;
    }

    /** Số lần còn được gọi model trong lần chạy này. */
    default int remaining() {
        return Integer.MAX_VALUE;
    }

    /**
     * @param task tên việc, vd. {@code compile}
     * @param promptVersion đổi khi sửa prompt, để không dùng lại kết quả của prompt cũ
     * @param system chỉ dẫn cố định; không bao giờ chứa nội dung lấy từ repo
     * @param user dữ liệu cần xử lý
     * @param schema JSON schema của câu trả lời
     * @param effort mức suy nghĩ: low, medium, high
     * @param maxTokens giới hạn token trả về, kể cả phần suy nghĩ
     */
    record Question(String task, String promptVersion, String system, String user, JsonNode schema, String effort,
                    int maxTokens) {
    }

    enum Status {
        OK,
        /** Model từ chối trả lời. */
        REFUSED,
        /** Lỗi mạng, lỗi API, bị cắt giữa chừng hoặc không đúng schema. */
        FAILED,
        /** Không gọi vì hết số lần gọi cho phép. */
        SKIPPED
    }

    /**
     * @param json câu trả lời, {@code null} khi không {@link Status#OK}
     * @param detail lý do khi không {@link Status#OK}
     */
    record Answer(Status status, JsonNode json, String detail, long inputTokens, long outputTokens) {

        public static Answer ok(JsonNode json, long inputTokens, long outputTokens) {
            return new Answer(Status.OK, json, null, inputTokens, outputTokens);
        }

        public static Answer failed(Status status, String detail) {
            return new Answer(status, null, detail, 0, 0);
        }

        public boolean ok() {
            return status == Status.OK;
        }
    }
}
