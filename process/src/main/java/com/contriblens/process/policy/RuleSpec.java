package com.contriblens.process.policy;

import java.util.List;
import java.util.Map;

/**
 * Một quy tắc trong file policy.
 *
 * @param params tham số đã được kiểm tra và điền giá trị mặc định theo {@link ParamSpec} của loại quy tắc
 */
public record RuleSpec(String id, String type, Severity severity, Map<String, Object> params) {

    public RuleSpec {
        params = Map.copyOf(params);
    }

    public String string(String name) {
        Object v = params.get(name);
        return v == null ? null : v.toString();
    }

    public int integer(String name) {
        return ((Number) params.get(name)).intValue();
    }

    public double number(String name) {
        return ((Number) params.get(name)).doubleValue();
    }

    public boolean bool(String name) {
        return Boolean.TRUE.equals(params.get(name));
    }

    @SuppressWarnings("unchecked")
    public List<String> strings(String name) {
        Object v = params.get(name);
        return v == null ? List.of() : (List<String>) v;
    }

    @SuppressWarnings("unchecked")
    public Map<String, List<String>> groups(String name) {
        Object v = params.get(name);
        return v == null ? Map.of() : (Map<String, List<String>>) v;
    }
}
