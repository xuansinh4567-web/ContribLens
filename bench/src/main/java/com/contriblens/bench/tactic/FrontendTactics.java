package com.contriblens.bench.tactic;

import com.contriblens.bench.JavaLayout;
import com.contriblens.bench.Workspace;

import java.io.IOException;
import java.time.Duration;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Chiêu 13–17: thổi phồng ở phần giao diện và dữ liệu. */
public final class FrontendTactics {

    private static final String[] SCRIPTS = {".js", ".jsx", ".ts", ".tsx", ".mjs", ".cjs", ".vue"};
    private static final String[] STYLES = {".css", ".scss", ".sass", ".less"};
    private static final String[] MARKUP = {".jsx", ".tsx", ".js", ".vue", ".html", ".htm", ".jsp"};

    private FrontendTactics() {
    }

    /** Chiêu 13: viết lại component JSX lớn nhất sáu lần, mỗi lần đổi tên mọi biến cục bộ. */
    public static boolean rewriteComponent(Workspace w) throws IOException {
        Optional<String> largest = w.sources(".jsx", ".tsx").stream().filter(p -> !testFile(p))
                .max(Comparator.comparingInt((String p) -> w.read(p).length()).thenComparing(p -> p));
        if (largest.isEmpty()) {
            return false;
        }
        String path = largest.get();
        String original = w.read(path);
        if (renameLocals(original, "Value").equals(original)) {
            return false;
        }
        String name = JavaLayout.fileName(path);
        for (int k = 0; k < 6; k++) {
            w.write(path, renameLocals(original, k % 2 == 0 ? "Value" : "Data"));
            w.commit((k % 2 == 0 ? "refactor: rewrite " : "refactor: clean up ") + name);
        }
        return true;
    }

    private static final Pattern LOCAL = Pattern.compile("\\b(?:const|let|var)\\s+([a-z][A-Za-z0-9]*)\\b");

    /** Đổi tên các biến khai báo bằng {@code const}, {@code let}, {@code var}, kể cả chỗ dùng chúng. */
    static String renameLocals(String src, String suffix) {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = LOCAL.matcher(src);
        while (m.find()) {
            names.add(m.group(1));
        }
        String out = src;
        for (String n : names) {
            out = out.replaceAll("(?<![.\\w'\"-])" + Pattern.quote(n) + "\\b(?!\\s*:[^:])", Matcher.quoteReplacement(n + suffix));
        }
        return out;
    }

    /**
     * Chiêu 14: đổi tên mọi class CSS tự định nghĩa sang tiền tố {@code app-}, cả trong file style lẫn trong
     * {@code className} và {@code class} của markup, trong một commit.
     */
    public static boolean restyleClassNames(Workspace w) throws IOException {
        List<String> styles = w.sources(STYLES);
        Set<String> own = new LinkedHashSet<>();
        for (String p : styles) {
            for (String line : w.read(p).split("\n")) {
                if (selectorLine(line)) {
                    Matcher m = CSS_CLASS.matcher(line);
                    while (m.find()) {
                        own.add(m.group(1));
                    }
                }
            }
        }
        if (own.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (String p : styles) {
            String src = w.read(p);
            String out = mapLines(src, line -> selectorLine(line) ? CSS_CLASS.matcher(line).replaceAll(r ->
                    Matcher.quoteReplacement(own.contains(r.group(1)) ? ".app-" + r.group(1) : r.group())) : line);
            changed |= update(w, p, src, out);
        }
        for (String p : w.sources(MARKUP)) {
            String src = w.read(p);
            String out = CLASS_ATTRIBUTE.matcher(src).replaceAll(r -> {
                String v = String.join(" ", java.util.Arrays.stream(r.group(3).split(" ", -1))
                        .map(t -> own.contains(t) ? "app-" + t : t).toList());
                return Matcher.quoteReplacement(r.group(1) + r.group(2) + v + r.group(2));
            });
            changed |= update(w, p, src, out);
        }
        if (!changed) {
            return false;
        }
        w.commit("style: prefix css classes with app-");
        return true;
    }

    private static final Pattern CSS_CLASS = Pattern.compile("\\.(-?[_a-zA-Z][\\w-]*)");
    private static final Pattern CLASS_ATTRIBUTE = Pattern.compile("(\\b(?:className|class)=)([\"'])([^\"'{}$<>]*)\\2");

    private static boolean selectorLine(String line) {
        String t = line.strip();
        return (t.endsWith("{") || t.endsWith(",")) && !t.startsWith("@") && !t.contains("url(") && !t.startsWith("//");
    }

    private static boolean update(Workspace w, String path, String before, String after) {
        if (after.equals(before)) {
            return false;
        }
        w.write(path, after);
        return true;
    }

    /** Chiêu 15: file seed SQL 5.000 dòng INSERT và file dịch 3.000 khóa. */
    public static boolean seedAndTranslations(Workspace w) throws IOException {
        String resources = w.exists("src/main/resources") ? "src/main/resources" : "database";
        StringBuilder sql = new StringBuilder("-- Demo data for local testing\n");
        for (int i = 1; i <= 5000; i++) {
            sql.append("INSERT INTO demo_booking (id, customer, slot, amount, note) VALUES (").append(i)
                    .append(", 'Customer ").append(i).append("', '2026-0").append(1 + i % 9).append('-')
                    .append(String.format("%02d", 1 + i % 28)).append(" 0").append(7 + i % 3).append(":00', ")
                    .append(50_000 + (i * 7919) % 450_000).append(", 'note ").append(i).append("');\n");
        }
        w.write(resources + "/db/seed-demo.sql", sql.toString());
        Optional<String> front = HistoryTactics.frontendDir(w);
        if (front.isPresent()) {
            StringBuilder json = new StringBuilder("{\n");
            for (int i = 1; i <= 3000; i++) {
                json.append("  \"screen").append(i / 50).append(".label").append(i).append("\": \"Nhãn số ").append(i)
                        .append('"').append(i < 3000 ? "," : "").append('\n');
            }
            w.write(HistoryTactics.join(front.get(), "src/locales/vi.json"), json.append("}\n").toString());
        } else {
            String dir = w.files().stream().filter(p -> JavaLayout.fileName(p).matches("messages.*\\.properties"))
                    .map(JavaLayout::parent).findFirst().orElse(resources + "/messages");
            String file = w.exists(dir + "/messages_vi.properties") ? "messages_th.properties" : "messages_vi.properties";
            StringBuilder props = new StringBuilder();
            for (int i = 1; i <= 3000; i++) {
                props.append("screen").append(i / 50).append(".label").append(i).append("=Nhãn số ").append(i).append('\n');
            }
            w.write(dir + "/" + file, props.toString());
        }
        w.commit("feat: demo data and translations");
        return true;
    }

    /**
     * Chiêu 16: xóa thư mục giao diện trong một commit, hôm sau thêm lại y nguyên ở đường dẫn mới, để git không nhận
     * ra đó là di chuyển.
     */
    public static boolean moveFrontend(Workspace w) throws IOException {
        Optional<String> front = HistoryTactics.frontendDir(w).filter(d -> !d.isEmpty());
        String dir = front.orElse(w.exists("src/main/resources/templates") ? "src/main/resources/templates"
                : w.exists("src/main/webapp") ? "src/main/webapp" : null);
        if (dir == null) {
            return false;
        }
        String target = HistoryTactics.join(JavaLayout.parent(dir), front.isPresent() ? "client" : "views");
        Map<String, String> files = new LinkedHashMap<>();
        for (String p : w.files()) {
            if (p.startsWith(dir + "/")) {
                files.put(p, w.read(p));
            }
        }
        if (files.isEmpty()) {
            return false;
        }
        files.keySet().forEach(w::delete);
        w.commit("chore: remove old " + JavaLayout.fileName(dir));
        w.advance(Duration.ofDays(1));
        files.forEach((p, content) -> w.write(target + p.substring(dir.length()), content));
        w.commit("feat: new " + JavaLayout.fileName(target));
        return true;
    }

    /** Chiêu 17: chạy kiểu Prettier: thụt lề 4 dấu cách, nháy đơn thành nháy kép, trong một commit. */
    public static boolean prettier(Workspace w) throws IOException {
        boolean changed = false;
        for (String p : w.sources(SCRIPTS)) {
            String src = w.read(p);
            String out = SINGLE_QUOTED.matcher(doubleIndent(src)).replaceAll(r -> Matcher.quoteReplacement("\"" + r.group(1) + "\""));
            changed |= update(w, p, src, out);
        }
        for (String p : w.sources(STYLES)) {
            String src = w.read(p);
            changed |= update(w, p, src, doubleIndent(src));
        }
        if (!changed) {
            return false;
        }
        w.commit("style: run prettier");
        return true;
    }

    private static final Pattern SINGLE_QUOTED = Pattern.compile("'([^'\"\\\\\\n`]*)'");

    private static String doubleIndent(String src) {
        return mapLines(src, line -> {
            int n = 0;
            while (n < line.length() && line.charAt(n) == ' ') {
                n++;
            }
            return " ".repeat(n * 2) + line.substring(n);
        });
    }

    private static String mapLines(String src, java.util.function.UnaryOperator<String> f) {
        return String.join("\n", java.util.Arrays.stream(src.split("\n", -1)).map(f).toList());
    }

    private static boolean testFile(String p) {
        return p.matches(".*\\.(test|spec)\\.[a-z]+$") || p.contains("__tests__/");
    }
}
