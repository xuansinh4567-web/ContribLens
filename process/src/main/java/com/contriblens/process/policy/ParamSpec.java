package com.contriblens.process.policy;

import java.util.List;

/**
 * Một tham số của loại quy tắc.
 *
 * @param fallback giá trị mặc định khi không ghi; {@code null} nếu tham số bắt buộc hoặc không có mặc định
 * @param min nhỏ nhất (với số), độ dài tối thiểu (với danh sách)
 * @param choices giá trị được phép (với chuỗi và danh sách chuỗi); rỗng là không giới hạn
 */
public record ParamSpec(String name, Kind kind, boolean required, Object fallback, double min, double max,
                        List<String> choices) {

    /** Kiểu tham số. */
    public enum Kind {
        STRING, REGEX, INT, NUMBER, BOOL, STRINGS, GLOBS,
        /** Ánh xạ tên vùng tới danh sách glob, vd. {@code backend: ["Backend/**"]}. */
        GROUPS,
        /** Danh sách thời điểm ISO, vd. {@code 2026-12-20} hay {@code 2026-12-20T23:59}. */
        DATETIMES
    }

    public ParamSpec {
        choices = List.copyOf(choices);
    }

    static ParamSpec optional(String name, Kind kind, Object fallback) {
        return new ParamSpec(name, kind, false, fallback, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, List.of());
    }

    static ParamSpec required(String name, Kind kind) {
        return new ParamSpec(name, kind, true, null, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, List.of());
    }

    static ParamSpec range(String name, Kind kind, Number fallback, double min, double max) {
        return new ParamSpec(name, kind, false, fallback, min, max, List.of());
    }

    static ParamSpec oneOf(String name, Kind kind, boolean required, Object fallback, List<String> choices) {
        return new ParamSpec(name, kind, required, fallback, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, choices);
    }
}
