package com.contriblens.process.policy;

import java.util.Locale;
import java.util.Optional;

/** Mức độ của quy tắc; trọng số dùng khi tính tỉ lệ tuân thủ tổng. */
public enum Severity {
    INFO(0, "thông tin"),
    MINOR(1, "nhẹ"),
    MAJOR(3, "nặng"),
    CRITICAL(5, "nghiêm trọng");

    public final int weight;
    public final String label;

    Severity(int weight, String label) {
        this.weight = weight;
        this.label = label;
    }

    @com.fasterxml.jackson.annotation.JsonValue
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Severity> parse(String s) {
        for (Severity v : values()) {
            if (v.id().equals(s == null ? "" : s.strip().toLowerCase(Locale.ROOT))) {
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }
}
