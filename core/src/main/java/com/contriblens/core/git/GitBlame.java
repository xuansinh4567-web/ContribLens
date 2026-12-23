package com.contriblens.core.git;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Gọi {@code git blame} của git dòng lệnh, vì JGit chưa hỗ trợ theo dấu code di chuyển
 * giữa các file ({@code -M -C}).
 * <p>
 * Repo được phân tích có thể do người khác nộp, nên git không được đọc cấu hình của repo đó: {@code .git/config} có thể
 * khai báo lệnh để git chạy (textconv), còn {@code .mailmap} và {@code blame.ignoreRevsFile} có thể chuyển công của
 * người này sang người khác. Git chạy trong một thư mục git tạm, trống, chỉ mượn kho object của repo.
 */
public final class GitBlame implements AutoCloseable {

    /** Một dòng ở bản cuối và tác giả của nó theo blame. */
    public record Line(Person author, String content) {
    }

    private final Path git;
    private final Path objects;
    /** Thư mục git tạm: không có cấu hình, thuộc tính hay hook nào của repo được phân tích. */
    private final Path gitDir;

    public GitBlame(GitRepository repo) throws IOException {
        this.git = Executables.find("git").orElseThrow(() -> new IOException("Không thấy git trên PATH"));
        this.objects = repo.objectsDir();
        this.gitDir = Files.createTempDirectory("contriblens-git");
        Files.createDirectories(gitDir.resolve("refs"));
        Files.createDirectories(gitDir.resolve("objects"));
        Files.writeString(gitDir.resolve("HEAD"), "ref: refs/heads/main\n");
        Files.writeString(gitDir.resolve("config"), "[core]\n\trepositoryformatversion = 0\n\tbare = true\n\tlongpaths = true\n");
        Files.createFile(gitDir.resolve("no-config"));
        Optional<Path> shallow = repo.shallowFile();
        if (shallow.isPresent()) {
            Files.copy(shallow.get(), gitDir.resolve("shallow"));
        }
    }

    /** Xóa thư mục git tạm. */
    @Override
    public void close() {
        for (String f : List.of("HEAD", "config", "no-config", "shallow", "refs", "objects", "")) {
            try {
                Files.deleteIfExists(gitDir.resolve(f));
            } catch (IOException e) {
                // Không xóa được file tạm thì để hệ điều hành dọn.
            }
        }
    }

    /** {@code true} nếu lệnh {@code git} chạy được trên máy này. */
    public static boolean available() {
        Optional<Path> git = Executables.find("git");
        if (git.isEmpty()) {
            return false;
        }
        try {
            Process p = new ProcessBuilder(git.get().toString(), "--version").redirectErrorStream(true).start();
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
        List<String> cmd = new ArrayList<>(List.of(git.toString(), "blame", "--line-porcelain"));
        if (ignoreWhitespaceAndMoves) {
            cmd.addAll(List.of("-w", "-M", "-C"));
        }
        cmd.addAll(List.of(revision, "--", path));
        try {
            ProcessBuilder builder = new ProcessBuilder(cmd).directory(gitDir.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            Map<String, String> env = builder.environment();
            env.keySet().removeIf(k -> k.toUpperCase(java.util.Locale.ROOT).startsWith("GIT_"));
            env.put("GIT_DIR", gitDir.toString());
            env.put("GIT_OBJECT_DIRECTORY", objects.toString());
            env.put("GIT_CONFIG_NOSYSTEM", "1");
            env.put("GIT_CONFIG_GLOBAL", gitDir.resolve("no-config").toString());
            Process p = builder.start();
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
