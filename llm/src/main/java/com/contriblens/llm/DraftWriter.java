package com.contriblens.llm;

import com.contriblens.llm.PolicyCompiler.Compiled;
import com.contriblens.llm.PolicyCompiler.Item;
import com.contriblens.llm.PolicyCompiler.Mapping;
import com.contriblens.process.policy.PolicyLoader;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Ghi bản nháp {@code .contriblens.draft.yml}: mỗi quy tắc đứng dưới câu gốc của nó để người duyệt so ngay tại chỗ. */
public final class DraftWriter {

    private static final ObjectMapper JSON = new ObjectMapper();

    private DraftWriter() {
    }

    /**
     * @param source đường dẫn file quy ước, ghi vào {@code policy.source}
     * @param text nội dung file quy ước, để lưu SHA-256
     */
    public static String write(Compiled c, String name, String source, String text) {
        StringBuilder y = new StringBuilder("""
                # BẢN NHÁP do AI dịch từ quy ước của nhóm, chưa có hiệu lực. Đọc từng quy tắc bên cạnh câu gốc, sửa nếu cần, rồi:
                #   contriblens policy dry-run --policy <file này>     xem mỗi quy tắc bắt được gì trên lịch sử thật
                #   contriblens policy approve --draft <file này> --by "Tên người duyệt"
                """);
        y.append("policy:\n  name: ").append(json(name)).append("\n  version: 1\n  source: ").append(json(source))
                .append("\n  source_sha256: ").append(PolicyLoader.sha256(text)).append("\n\ndefaults:\n");
        if (c.protectedBranches().isEmpty()) {
            y.append("  # Quy ước không nói nhánh nào được bảo vệ: tạm dùng main.\n");
        }
        y.append("  protected_branches: ").append(json(c.protectedBranches().isEmpty() ? List.of("main") : c.protectedBranches()))
                .append("\n  ignore_authors: [\"dependabot[bot]\", \"github-actions[bot]\", \"renovate[bot]\"]\n");

        List<Item> rules = c.items().stream().filter(i -> i.usable() && i.type() != null).toList();
        if (rules.stream().anyMatch(i -> i.mapping() == Mapping.LLM_JUDGE)) {
            y.append("""

                    # Có quy tắc cần AI đọc nội dung commit hoặc pull request. Đổi thành true nếu cả nhóm đồng ý gửi phần đó cho AI.
                    llm:
                      enabled: false
                    """);
        }
        y.append("\nrules:\n");
        Map<String, Integer> ids = new HashMap<>();
        for (Item i : rules) {
            i.quotes().forEach(q -> y.append("  # “").append(oneLine(q)).append("”\n"));
            if (!i.confidence().equals("high")) {
                y.append("  # CẦN XEM KỸ: AI không chắc về quy tắc này.\n");
            }
            if (!i.note().isEmpty()) {
                y.append("  # Ghi chú của AI: ").append(oneLine(i.note())).append('\n');
            }
            String base = i.type().toUpperCase(Locale.ROOT);
            int n = ids.merge(base, 1, Integer::sum);
            y.append("  - id: ").append(n == 1 ? base : base + "-" + n).append("\n    type: ").append(i.type())
                    .append("\n    severity: ").append(i.severity().id()).append('\n');
            if (!i.params().isEmpty()) {
                y.append("    params:\n");
                i.params().forEach((k, v) -> y.append("      ").append(k).append(": ").append(json(v)).append('\n'));
            }
            y.append('\n');
        }
        List<Item> manual = c.items().stream().filter(i -> i.usable() && i.mapping() == Mapping.MANUAL).toList();
        if (!manual.isEmpty()) {
            y.append("# Công cụ không kiểm tra được những điều này; báo cáo liệt kê ra để người xem tự kiểm tra.\nmanual_checks:\n");
            manual.forEach(i -> i.quotes().forEach(q -> y.append("  - ").append(json(oneLine(q))).append('\n')));
        }
        List<Item> rejected = c.items().stream().filter(i -> !i.usable()).toList();
        if (!rejected.isEmpty()) {
            y.append("\n# ĐÃ LOẠI vì không qua kiểm tra:\n");
            rejected.forEach(i -> y.append("#   ").append(i.type() == null ? i.mapping().id : oneLine(i.type())).append(": ")
                    .append(oneLine(String.join("; ", i.problems()))).append('\n'));
        }
        if (!c.unmapped().isEmpty()) {
            y.append("\n# CHƯA ĐƯỢC DỊCH, cần tự thêm nếu là quy tắc:\n");
            c.unmapped().forEach(s -> y.append("#   ").append(oneLine(s)).append('\n'));
        }
        return y.toString();
    }

    /** JSON cũng là YAML hợp lệ, nên chuỗi do AI trả về không thể phá cấu trúc file. */
    private static String json(Object v) {
        try {
            return JSON.writeValueAsString(v);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String oneLine(String s) {
        return s.replaceAll("[\\p{Cntrl}\\u2028\\u2029\\u0085\\s]+", " ").strip();
    }
}
