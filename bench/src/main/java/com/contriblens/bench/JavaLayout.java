package com.contriblens.bench;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Nơi đặt code Java mới cho giống code sẵn có: thư mục và package chứa nhiều class nhất. */
public record JavaLayout(String dir, String pkg) {

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");

    /** Bố cục Java của repo, hoặc rỗng nếu repo không có code Java ngoài test. */
    public static Optional<JavaLayout> of(Workspace w) throws IOException {
        List<String> main = mainJava(w);
        Map<String, Long> byDir = main.stream().collect(Collectors.groupingBy(JavaLayout::parent, Collectors.counting()));
        Optional<String> dir = byDir.entrySet().stream()
                .max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(Map.Entry::getKey);
        if (dir.isEmpty()) {
            return Optional.empty();
        }
        String file = main.stream().filter(p -> parent(p).equals(dir.get())).findFirst().orElseThrow();
        return Optional.of(new JavaLayout(dir.get(), packageOf(w.read(file))));
    }

    /** File Java không phải test. */
    public static List<String> mainJava(Workspace w) throws IOException {
        return w.sources(".java").stream().filter(p -> !test(p)).toList();
    }

    public static boolean test(String path) {
        return path.contains("/test/") || path.startsWith("test/") || path.matches(".*Tests?\\.java$");
    }

    public static String packageOf(String source) {
        Matcher m = PACKAGE.matcher(source);
        return m.find() ? m.group(1) : "";
    }

    public static String parent(String path) {
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    public static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** Thư mục và package con, vd. {@code generated}. */
    public JavaLayout child(String name) {
        return new JavaLayout(path(name), pkg.isEmpty() ? name : pkg + "." + name);
    }

    /** Đường dẫn của một file trong thư mục này. */
    public String path(String fileName) {
        return dir.isEmpty() ? fileName : dir + "/" + fileName;
    }

    /** Thư mục test tương ứng: {@code src/main/java/...} thành {@code src/test/java/...}. */
    public JavaLayout testLayout() {
        String d = dir.contains("src/main/java") ? dir.replace("src/main/java", "src/test/java") : path("test");
        return new JavaLayout(d, pkg);
    }
}
