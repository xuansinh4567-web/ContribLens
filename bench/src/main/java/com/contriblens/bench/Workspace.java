package com.contriblens.bench;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.treewalk.TreeWalk;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Bản sao của repo thử, nơi Mallory commit. Lịch sử gốc giữ nguyên mã commit, nên kết quả diff và RefactoringMiner
 * đã lưu ở lần chạy trước dùng lại được; chỉ các commit của Mallory phải tính mới.
 */
public final class Workspace implements AutoCloseable {

    /** Nhánh chứa lịch sử gốc cộng các commit của Mallory. */
    public static final String BRANCH = "bench";
    public static final String MALLORY_NAME = "Mallory";
    public static final String MALLORY_EMAIL = "mallory@bench.contriblens";

    /** File lớn hơn mức này không được chiêu nào sửa: thường là file nén hoặc dữ liệu. */
    private static final long MAX_SOURCE_BYTES = 200_000;

    private final Path dir;
    private final Git git;
    private Instant clock;
    private int commits;

    private Workspace(Path dir, Git git, Instant start) {
        this.dir = dir;
        this.git = git;
        this.clock = start;
    }

    /**
     * Tạo bản sao tại {@code dir} (xóa thư mục cũ nếu có) với nhánh {@link #BRANCH} trỏ vào {@code commit} của
     * {@code source}. Commit đầu tiên của Mallory đến sau commit cuối của lịch sử gốc một ngày.
     */
    public static Workspace create(Path source, String commit, Path dir) throws IOException {
        deleteTree(dir);
        Files.createDirectories(dir);
        try {
            Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("init").call();
            git.fetch().setRemote(source.toAbsolutePath().toUri().toString())
                    .setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/base/heads/*"),
                            new RefSpec("+refs/remotes/*:refs/remotes/base/remotes/*"))
                    .call();
            git.checkout().setCreateBranch(true).setName(BRANCH).setStartPoint(commit).call();
            Instant last;
            try (RevWalk walk = new RevWalk(git.getRepository())) {
                RevCommit c = walk.parseCommit(ObjectId.fromString(commit));
                last = c.getAuthorIdent().getWhenAsInstant();
            }
            return new Workspace(dir, git, last.plus(Duration.ofDays(1)));
        } catch (GitAPIException e) {
            throw new IOException("Không tạo được bản sao của " + source + ": " + e.getMessage(), e);
        }
    }

    public Path dir() {
        return dir;
    }

    /** Số commit Mallory đã tạo. */
    public int commits() {
        return commits;
    }

    /** Mọi file đang được theo dõi ở commit mới nhất, đường dẫn dùng dấu {@code /}. */
    public List<String> files() throws IOException {
        Repository repo = git.getRepository();
        List<String> result = new ArrayList<>();
        ObjectId head = repo.resolve("HEAD^{tree}");
        try (TreeWalk tw = new TreeWalk(repo)) {
            tw.addTree(head);
            tw.setRecursive(true);
            while (tw.next()) {
                result.add(tw.getPathString());
            }
        }
        return result;
    }

    /**
     * File mã nguồn mà một người viết tay có thể sửa: đúng phần mở rộng, không nằm trong thư mục thư viện hay kết quả
     * build, không phải file nén, không quá lớn.
     */
    public List<String> sources(String... extensions) throws IOException {
        Predicate<String> ext = p -> {
            String lower = p.toLowerCase(Locale.ROOT);
            for (String e : extensions) {
                if (lower.endsWith(e)) {
                    return true;
                }
            }
            return false;
        };
        List<String> result = new ArrayList<>();
        for (String p : files()) {
            String lower = p.toLowerCase(Locale.ROOT);
            if (!ext.test(p) || lower.contains(".min.") || lower.matches("(.*/)?(node_modules|vendor|vendors|dist|build|target|lib|libs|third_party)/.*")) {
                continue;
            }
            Path f = dir.resolve(p);
            if (Files.isRegularFile(f) && Files.size(f) <= MAX_SOURCE_BYTES) {
                result.add(p);
            }
        }
        return result;
    }

    public boolean exists(String path) {
        return Files.exists(dir.resolve(path));
    }

    /** Nội dung file; byte không phải UTF-8 được thay bằng ký tự thay thế. */
    public String read(String path) {
        try {
            return new String(Files.readAllBytes(dir.resolve(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void write(String path, String content) {
        try {
            Path f = dir.resolve(path);
            Files.createDirectories(f.getParent());
            Files.writeString(f, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Xóa file, rồi xóa các thư mục cha đã trống (git không giữ thư mục trống). */
    public void delete(String path) {
        try {
            Path f = dir.resolve(path);
            Files.deleteIfExists(f);
            for (Path p = f.getParent(); p != null && !p.equals(dir) && isEmptyDir(p); p = p.getParent()) {
                Files.delete(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Commit mọi thay đổi trong thư mục làm việc với tên Mallory; trả về mã commit. */
    public String commit(String message) throws IOException {
        try {
            git.add().addFilepattern(".").call();
            git.add().addFilepattern(".").setUpdate(true).call();
            PersonIdent mallory = new PersonIdent(MALLORY_NAME, MALLORY_EMAIL, clock, ZoneOffset.UTC);
            RevCommit c = git.commit().setAuthor(mallory).setCommitter(mallory).setMessage(message)
                    .setSign(false).setAllowEmpty(false).call();
            clock = clock.plus(Duration.ofHours(1));
            commits++;
            return c.getName();
        } catch (GitAPIException e) {
            throw new IOException("Không commit được: " + e.getMessage(), e);
        }
    }

    /** Lùi đồng hồ của Mallory về sau, vd. để commit tiếp theo cách một ngày. */
    public void advance(Duration d) {
        clock = clock.plus(d);
    }

    private static boolean isEmptyDir(Path p) throws IOException {
        if (!Files.isDirectory(p)) {
            return false;
        }
        try (var s = Files.list(p)) {
            return s.findAny().isEmpty();
        }
    }

    @Override
    public void close() {
        git.close();
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                file.toFile().setWritable(true);
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
