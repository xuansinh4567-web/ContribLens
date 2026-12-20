package com.contriblens.core;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;

/** Dựng repo git thật trong thư mục tạm để test: ghi file, commit với tác giả và thời gian tùy chọn. */
public final class TestRepo implements AutoCloseable {

    private final Git git;
    private final Path dir;
    private Instant clock = Instant.parse("2026-09-07T02:00:00Z");

    private TestRepo(Git git, Path dir) {
        this.git = git;
        this.dir = dir;
    }

    public static TestRepo init(Path dir) {
        try {
            return new TestRepo(Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call(), dir);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public Path dir() {
        return dir;
    }

    /** Tạo hoặc ghi đè ref {@code name} (vd. {@code refs/remotes/origin/main}) trỏ tới commit {@code sha}. */
    public TestRepo ref(String name, String sha) {
        try {
            org.eclipse.jgit.lib.RefUpdate u = git.getRepository().updateRef(name);
            u.setNewObjectId(org.eclipse.jgit.lib.ObjectId.fromString(sha));
            u.setForceUpdate(true);
            u.update();
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Tạo ref tượng trưng {@code name} trỏ tới ref {@code target} (như {@code origin/HEAD}). */
    public TestRepo symbolicRef(String name, String target) {
        try {
            git.getRepository().updateRef(name).link(target);
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public TestRepo write(String path, String content) {
        try {
            Path f = dir.resolve(path);
            Files.createDirectories(f.getParent());
            Files.writeString(f, content, StandardCharsets.UTF_8);
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public TestRepo write(String path, byte[] content) {
        try {
            Path f = dir.resolve(path);
            Files.createDirectories(f.getParent());
            Files.write(f, content);
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String read(String path) {
        try {
            return Files.readString(dir.resolve(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public TestRepo delete(String path) {
        try {
            Files.delete(dir.resolve(path));
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Đặt thời điểm cho commit kế tiếp; các commit sau đó cách nhau 1 giờ. */
    public TestRepo at(String isoInstant) {
        clock = Instant.parse(isoInstant);
        return this;
    }

    /** Commit mọi thay đổi trong thư mục làm việc; trả về sha. */
    public String commit(String name, String email, String message) {
        try {
            git.add().addFilepattern(".").call();
            git.add().addFilepattern(".").setUpdate(true).call();
            PersonIdent who = new PersonIdent(name, email, clock, ZoneOffset.ofHours(7));
            clock = clock.plusSeconds(3600);
            RevCommit c = git.commit().setAuthor(who).setCommitter(who).setMessage(message)
                    .setSign(false).call();
            return c.name();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public TestRepo branch(String name) {
        try {
            git.checkout().setCreateBranch(true).setName(name).call();
            return this;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public TestRepo checkout(String name) {
        try {
            git.checkout().setName(name).call();
            return this;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Bắt đầu merge nhánh {@code name} vào nhánh hiện tại nhưng chưa commit, kể cả khi có conflict (file khi đó có
     * dấu conflict). Ghi nội dung đã giải quyết rồi gọi {@link #commit} để tạo merge commit.
     */
    public TestRepo startMerge(String name) {
        try {
            git.merge().include(git.getRepository().resolve(name))
                    .setFastForward(org.eclipse.jgit.api.MergeCommand.FastForwardMode.NO_FF)
                    .setCommit(false).call();
            return this;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Merge nhánh {@code name} vào nhánh hiện tại bằng một merge commit; trả về sha. */
    public String merge(String name, String authorName, String email) {
        try {
            PersonIdent who = new PersonIdent(authorName, email, clock, ZoneOffset.ofHours(7));
            clock = clock.plusSeconds(3600);
            git.getRepository().getConfig().setString("user", null, "name", authorName);
            git.getRepository().getConfig().setString("user", null, "email", email);
            MergeResult r = git.merge().include(git.getRepository().resolve(name))
                    .setFastForward(org.eclipse.jgit.api.MergeCommand.FastForwardMode.NO_FF)
                    .setMessage("Merge branch '" + name + "'").call();
            if (!r.getMergeStatus().isSuccessful()) {
                throw new IllegalStateException("Merge lỗi: " + r.getMergeStatus());
            }
            return r.getNewHead().name();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        git.close();
    }
}
