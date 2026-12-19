package com.contriblens.core.ast;

import org.treesitter.TSLanguage;
import org.treesitter.TSSymbolType;
import org.treesitter.TreeSitterCss;
import org.treesitter.TreeSitterJavascript;
import org.treesitter.TreeSitterTsx;
import org.treesitter.TreeSitterTypescript;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/** Ngôn ngữ ngoài Java có cây cú pháp, nhờ tree-sitter. */
public enum SyntaxLanguage {
    /** JavaScript, kể cả JSX. */
    JAVASCRIPT(TreeSitterJavascript::new),
    TYPESCRIPT(TreeSitterTypescript::new),
    /** TypeScript có JSX. */
    TSX(TreeSitterTsx::new),
    CSS(TreeSitterCss::new);

    private final Supplier<TSLanguage> factory;
    private volatile Grammar grammar;

    /** Grammar đã nạp cùng bảng tên và tính "có tên" của từng symbol, để không phải hỏi native cho mỗi nút. */
    record Grammar(TSLanguage language, String[] names, boolean[] named) {
    }

    SyntaxLanguage(Supplier<TSLanguage> factory) {
        this.factory = factory;
    }

    Grammar grammar() {
        Grammar g = grammar;
        if (g == null) {
            synchronized (this) {
                g = grammar;
                if (g == null) {
                    TSLanguage language = factory.get();
                    int n = language.symbolCount();
                    String[] names = new String[n];
                    boolean[] named = new boolean[n];
                    for (int i = 0; i < n; i++) {
                        names[i] = language.symbolName(i);
                        named[i] = language.symbolType(i) == TSSymbolType.TSSymbolTypeRegular;
                    }
                    g = new Grammar(language, names, named);
                    grammar = g;
                }
            }
        }
        return g;
    }

    /** Ngôn ngữ theo phần mở rộng của file, hoặc rỗng nếu chưa hỗ trợ. */
    public static Optional<SyntaxLanguage> forPath(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        String ext = p.substring(p.lastIndexOf('.') + 1);
        return Optional.ofNullable(switch (ext) {
            case "js", "jsx", "mjs", "cjs" -> JAVASCRIPT;
            case "ts", "mts", "cts" -> TYPESCRIPT;
            case "tsx" -> TSX;
            case "css" -> CSS;
            default -> null;
        });
    }
}
