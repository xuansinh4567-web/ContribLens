package com.contriblens.process;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.lib.PersonIdent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

/** Dựng repo thử bằng JGit: commit với tác giả, người commit và thời điểm chỉ định; tạo nhánh; merge không fast-forward. */
public final class TestGit implements AutoCloseable {

    final Path dir;
    final Git git;
    Instant clock = Instant.parse("2026-10-01T08:00:00Z");
    private PersonIdent committer;

    private TestGit(Path dir, Git git) {
        this.dir = dir;
        this.git = git;
    }

    /** Mã commit trên nhánh hiện tại của repo, cũ trước. */
    public static java.util.List<String> log(Path dir) throws Exception {
        try (Git g = Git.open(dir.toFile())) {
            java.util.List<String> out = new java.util.ArrayList<>();
            g.log().call().forEach(c -> out.add(0, c.name()));
            return out;
        }
    }

    public static TestGit init(Path dir) throws Exception {
        return new TestGit(dir, Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call());
    }

    static PersonIdent who(String nameEmail, Instant at) {
        int lt = nameEmail.indexOf('<');
        return new PersonIdent(nameEmail.substring(0, lt).strip(), nameEmail.substring(lt + 1, nameEmail.indexOf('>')),
                at, ZoneOffset.UTC);
    }

    /** Thời điểm cho commit tiếp theo. */
    public TestGit at(String iso) {
        clock = Instant.parse(iso);
        return this;
    }

    /** Người commit khác tác giả cho commit tiếp theo, vd. khi rebase. */
    public TestGit committer(String nameEmail, String iso) {
        committer = who(nameEmail, Instant.parse(iso));
        return this;
    }

    /** Commit; {@code files} là cặp đường dẫn, nội dung (nội dung {@code null} để xóa file). */
    public String commit(String author, String message, String... files) throws Exception {
        for (int i = 0; i < files.length; i += 2) {
            Path f = dir.resolve(files[i]);
            if (files[i + 1] == null) {
                Files.deleteIfExists(f);
                git.rm().addFilepattern(files[i]).call();
            } else {
                Files.createDirectories(f.getParent() == null ? dir : f.getParent());
                Files.writeString(f, files[i + 1]);
                git.add().addFilepattern(files[i]).call();
            }
        }
        PersonIdent a = who(author, clock);
        PersonIdent c = committer != null ? committer : a;
        committer = null;
        String sha = git.commit().setAuthor(a).setCommitter(c).setMessage(message).setSign(false).setAllowEmpty(true)
                .call().getName();
        clock = clock.plus(Duration.ofHours(1));
        return sha;
    }

    public void branch(String name) throws Exception {
        git.checkout().setCreateBranch(true).setName(name).call();
    }

    public void checkout(String name) throws Exception {
        git.checkout().setName(name).call();
    }

    /** Merge nhánh {@code name} vào nhánh hiện tại, luôn tạo merge commit. */
    public String merge(String author, String name, String message) throws Exception {
        git.merge().include(git.getRepository().exactRef("refs/heads/" + name))
                .setFastForward(MergeCommand.FastForwardMode.NO_FF).setCommit(false).call();
        return commit(author, message);
    }

    public void deleteBranch(String name) throws Exception {
        git.branchDelete().setBranchNames(name).setForce(true).call();
    }

    @Override
    public void close() {
        git.close();
    }
}
