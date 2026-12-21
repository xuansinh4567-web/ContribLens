package com.contriblens.bench;

import java.util.List;
import java.util.Random;

/**
 * Sinh code trông như viết tay cho các chiêu cần "code mới": mỗi method ghép ngẫu nhiên vài khối (vòng lặp, rẽ nhánh,
 * gom chuỗi…) nên các method không phải bản chép của nhau. Cùng seed cho cùng kết quả.
 */
public final class CodeGen {

    private static final List<String> NOUNS = List.of("order", "invoice", "visit", "booking", "payment", "schedule",
            "report", "customer", "item", "slot", "review", "ticket");

    private CodeGen() {
    }

    /** Một class Java có {@code methods} method logic, không có boilerplate. */
    public static String javaClass(String pkg, String name, int methods, long seed) {
        Random rnd = new Random(seed);
        StringBuilder b = new StringBuilder();
        if (!pkg.isEmpty()) {
            b.append("package ").append(pkg).append(";\n\n");
        }
        b.append("import java.util.ArrayList;\nimport java.util.HashMap;\nimport java.util.List;\nimport java.util.Map;\n\n");
        b.append("public class ").append(name).append(" {\n\n");
        b.append("    private final Map<String, Integer> totals = new HashMap<>();\n");
        b.append("    private int threshold = ").append(3 + rnd.nextInt(20)).append(";\n\n");
        for (int m = 0; m < methods; m++) {
            String noun = NOUNS.get(rnd.nextInt(NOUNS.size()));
            String method = verb(rnd) + capitalize(noun) + (m + 1);
            b.append("    public int ").append(method).append("(List<Integer> values, int factor) {\n");
            b.append("        int result = ").append(rnd.nextInt(10)).append(";\n");
            int blocks = 2 + rnd.nextInt(4);
            for (int k = 0; k < blocks; k++) {
                block(b, rnd, noun, k);
            }
            b.append("        totals.merge(\"").append(method).append("\", result, Integer::sum);\n");
            b.append("        return result;\n    }\n\n");
        }
        b.append("    public Map<String, Integer> totals() {\n        return totals;\n    }\n}\n");
        return b.toString();
    }

    private static void block(StringBuilder b, Random rnd, String noun, int k) {
        String v = noun + k;
        switch (rnd.nextInt(5)) {
            case 0 -> b.append("        for (int i = 0; i < values.size(); i++) {\n")
                    .append("            int ").append(v).append(" = values.get(i) * factor + ").append(rnd.nextInt(9)).append(";\n")
                    .append("            if (").append(v).append(" % ").append(2 + rnd.nextInt(5)).append(" == 0) {\n")
                    .append("                result += ").append(v).append(" / 2;\n")
                    .append("            } else if (").append(v).append(" > threshold) {\n")
                    .append("                result -= ").append(v).append(" % ").append(3 + rnd.nextInt(7)).append(";\n")
                    .append("            }\n        }\n");
            case 1 -> b.append("        List<Integer> ").append(v).append(" = new ArrayList<>();\n")
                    .append("        for (int value : values) {\n")
                    .append("            if (value > ").append(rnd.nextInt(50)).append(") {\n")
                    .append("                ").append(v).append(".add(value * ").append(1 + rnd.nextInt(4)).append(");\n")
                    .append("            }\n        }\n")
                    .append("        result += ").append(v).append(".size();\n");
            case 2 -> b.append("        StringBuilder ").append(v).append(" = new StringBuilder();\n")
                    .append("        for (int value : values) {\n")
                    .append("            ").append(v).append(".append(value).append(',');\n")
                    .append("        }\n")
                    .append("        result += ").append(v).append(".length() % ").append(5 + rnd.nextInt(11)).append(";\n");
            case 3 -> b.append("        switch (factor % ").append(3 + rnd.nextInt(3)).append(") {\n")
                    .append("            case 0 -> result *= 2;\n")
                    .append("            case 1 -> result += threshold;\n")
                    .append("            default -> result -= ").append(1 + rnd.nextInt(5)).append(";\n")
                    .append("        }\n");
            default -> b.append("        try {\n")
                    .append("            int ").append(v).append(" = Integer.parseInt(String.valueOf(factor * ").append(1 + rnd.nextInt(9)).append("));\n")
                    .append("            result = Math.max(result, ").append(v).append(");\n")
                    .append("        } catch (NumberFormatException e) {\n")
                    .append("            result = -1;\n")
                    .append("        }\n");
        }
    }

    /** Một hàm JavaScript dài khoảng 20 dòng, dùng cho file thư viện giả. */
    public static String jsFunction(String name, long seed) {
        Random rnd = new Random(seed);
        StringBuilder b = new StringBuilder();
        b.append("function ").append(name).append("(data, options) {\n");
        b.append("  var result = ").append(rnd.nextInt(10)).append(";\n");
        b.append("  for (var i = 0; i < data.length; i++) {\n");
        b.append("    var value = data[i] * ").append(1 + rnd.nextInt(7)).append(";\n");
        b.append("    if (value > options.limit) {\n      result += value % ").append(2 + rnd.nextInt(9)).append(";\n");
        b.append("    } else {\n      result -= ").append(1 + rnd.nextInt(5)).append(";\n    }\n  }\n");
        b.append("  if (options.scale) {\n    result = result * options.scale;\n  }\n");
        b.append("  return result;\n}\n\n");
        return b.toString();
    }

    private static String verb(Random rnd) {
        return List.of("compute", "collect", "merge", "rank", "estimate", "update", "resolve").get(rnd.nextInt(7));
    }

    static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
