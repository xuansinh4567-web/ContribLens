package com.contriblens.core.ast;

import com.github.gumtreediff.tree.Tree;

/**
 * Một method Java hoặc một hàm có tên trong JavaScript/TypeScript, có thân, mới thêm hoặc bị xóa trong một file.
 *
 * @param owner {@code Class.method}, hoặc {@code Component.handleSubmit} với JavaScript
 * @param hash dấu vân tay của tham số và thân method: không gồm tên method, không phụ thuộc khoảng trắng,
 *             comment hay tên tham số và biến cục bộ (đổi tên biến rồi chép vẫn bị nhận ra)
 * @param statements số câu lệnh trong thân
 */
public record MethodBody(String owner, long hash, int statements) {

    static long hash(Tree method) {
        java.util.Set<String> locals = new java.util.HashSet<>();
        for (Tree t : method.preOrder()) {
            String type = t.getType().name;
            if (type.equals("SingleVariableDeclaration") || type.equals("VariableDeclarationFragment")) {
                for (Tree c : t.getChildren()) {
                    if (c.getType().name.equals("SimpleName")) {
                        locals.add(c.getLabel());
                    }
                }
            }
        }
        java.util.Map<String, String> canonical = new java.util.HashMap<>();
        long h = 0xcbf29ce484222325L;
        for (Tree c : method.getChildren()) {
            String type = c.getType().name;
            if (type.equals("Block") || type.equals("SingleVariableDeclaration")) {
                for (Tree t : c.preOrder()) {
                    String label = t.getLabel();
                    if (t.getType().name.equals("SimpleName") && locals.contains(label)) {
                        label = canonical.computeIfAbsent(label, k -> "$" + canonical.size());
                    }
                    h = mix(h, t.getType().name);
                    h = mix(h, label);
                    h = mix(h, Integer.toString(t.getChildren().size()));
                }
            }
        }
        return h;
    }

    /** FNV-1a 64 bit. */
    static long mix(long h, String s) {
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        h ^= 0x1f;
        h *= 0x100000001b3L;
        return h;
    }
}
