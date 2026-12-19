package com.contriblens.core.git;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Gọi {@code git blame} của git dòng lệnh, vì JGit chưa hỗ trợ theo dấu code di chuyển
 * giữa các file ({@code -M -C}).
 */
public final class GitBlame {

    /** Một dòng ở bản cuối và tác giả của nó theo blame. */
    public record Line(Person author, String content) {
    }

    private final Path workTree;

    public GitBlame(Path workTree) {
        this.workTree = workTree;
    }

    /** {@code true} nếu lệnh {@code git} chạy được trên máy này. */
    public static boolean available() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Blame một file ở {@code revision}.
     *
     * @param ignoreWhitespaceAndMoves thêm {@code -w -M -C}: bỏ qua thay đổi khoảng trắng
     *                                 và giữ tác giả gốc của code bị di chuyển hoặc chép giữa các file
     */
    public List<Line> blame(String revision, String path, boolean ignoreWhitespaceAndMoves) {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", workTree.toString(), "-c", "core.quotepath=off",
                "blame", "--line-porcelain"));
        if (ignoreWhitespaceAndMoves) {
            cmd.addAll(List.of("-w", "-M", "-C"));
        }
        cmd.addAll(List.of(revision, "--", path));
        try {
            Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(5, TimeUnit.MINUTES) || p.exitValue() != 0) {
                throw new IOException("git blame lỗi với " + path);
            }
            return parse(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    static List<Line> parse(String porcelain) {
        List<Line> lines = new ArrayList<>();
        String name = "";
        String mail = "";
        for (String row : porcelain.split("\n", -1)) {
            if (row.startsWith("\t")) {
                lines.add(new Line(new Person(name, mail), row.substring(1)));
            } else if (row.startsWith("author ")) {
                name = row.substring("author ".length());
            } else if (row.startsWith("author-mail ")) {
                mail = row.substring("author-mail ".length()).replaceAll("^<|>$", "");
            }
        }
        return lines;
    }
}
