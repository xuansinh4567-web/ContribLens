package com.contriblens.core.git;

import com.contriblens.core.TestRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitRepositoryTest {

    @TempDir
    Path dir;

    @Test
    void picksTheDefaultBranchNotTheCheckedOutOne() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            String onMain = t.write("a.txt", "a\n").commit("An", "an@x.vn", "init");
            t.branch("feature/x");
            String onFeature = t.write("b.txt", "b\n").commit("An", "an@x.vn", "wip");

            try (GitRepository repo = GitRepository.open(dir)) {
                assertEquals("feature/x", repo.currentBranch());
                assertEquals(new GitRepository.Target("main", onMain), repo.resolveTarget(null));
                assertEquals(new GitRepository.Target("feature/x", onFeature), repo.resolveTarget("feature/x"));
                assertEquals(1, repo.history(repo.resolveTarget(null).commit()).size());
                assertEquals(1, repo.filesAt(onMain).size());
                assertThrows(java.io.IOException.class, () -> repo.resolveTarget("khong-co"));
            }
        }
    }

    @Test
    void prefersTheRemoteDefaultBranch() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            String first = t.write("a.txt", "a\n").commit("An", "an@x.vn", "init");
            t.write("a.txt", "a2\n").commit("An", "an@x.vn", "local only, not pushed");
            t.ref("refs/remotes/origin/develop", first).symbolicRef("refs/remotes/origin/HEAD", "refs/remotes/origin/develop");

            try (GitRepository repo = GitRepository.open(dir)) {
                assertEquals(new GitRepository.Target("origin/develop", first), repo.resolveTarget(null));
                assertEquals("origin/develop", repo.resolveTarget("develop").name());
            }
        }
    }

    @Test
    void readsHistoryOldestFirstWithLineCounts() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            String first = t.write("a.txt", "1\n2\n3\n").commit("An", "an@x.vn", "first");
            t.write("a.txt", "1\nhai\n3\n4\n").write("b.txt", "b\n").commit("Binh", "binh@x.vn", "second\n\nbody");

            try (GitRepository repo = GitRepository.open(dir)) {
                List<CommitInfo> history = repo.history();
                assertEquals(2, history.size());

                CommitInfo c1 = history.get(0);
                assertEquals(first, c1.sha());
                assertEquals(new Person("An", "an@x.vn"), c1.author());
                assertEquals(1, c1.changes().size());
                FileChange added = c1.changes().get(0);
                assertEquals(FileChange.Type.ADD, added.type());
                assertNull(added.oldPath());
                assertEquals(3, added.linesAdded());

                CommitInfo c2 = history.get(1);
                assertEquals("second", c2.subject());
                assertEquals(List.of(first), c2.parents());
                FileChange modified = c2.changes().stream().filter(f -> f.path().equals("a.txt")).findFirst().orElseThrow();
                assertEquals(FileChange.Type.MODIFY, modified.type());
                assertEquals(2, modified.linesAdded());   // "hai" và "4"
                assertEquals(1, modified.linesDeleted()); // "2"
                assertEquals("1\nhai\n3\n4\n", repo.read(modified.newBlob()));
                assertEquals("1\n2\n3\n", repo.read(modified.oldBlob()));
            }
        }
    }

    @Test
    void blobsOverTheLimitAreTreatedAsBinaryWithoutReadingThem() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("video.txt", "x".repeat(4096)).commit("An", "an@x.vn", "add");
            try (GitRepository repo = GitRepository.open(dir);
                 org.eclipse.jgit.lib.Repository raw = new org.eclipse.jgit.storage.file.FileRepositoryBuilder()
                         .setGitDir(dir.resolve(".git").toFile()).build()) {
                String blob = repo.history().get(0).changes().get(0).newBlob();
                org.eclipse.jgit.lib.ObjectLoader loader = raw.open(org.eclipse.jgit.lib.ObjectId.fromString(blob));
                assertTrue(GitRepository.isBinary(GitRepository.bytes(loader, 1024)));
                assertEquals(4096, GitRepository.bytes(loader, 8192).length);
            }
        }
    }

    @Test
    void detectsRenameDeleteAndBinary() throws Exception {
        String body = "line one\nline two\nline three\nline four\n";
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("old/Name.txt", body).write("gone.txt", "x\n").commit("An", "an@x.vn", "add");
            t.delete("old/Name.txt").write("new/Name.txt", body).delete("gone.txt")
                    .write("logo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 1, 2})
                    .commit("An", "an@x.vn", "move");

            try (GitRepository repo = GitRepository.open(dir)) {
                List<FileChange> changes = repo.history().get(1).changes();
                FileChange rename = find(changes, "new/Name.txt");
                assertEquals(FileChange.Type.RENAME, rename.type());
                assertEquals("old/Name.txt", rename.oldPath());
                assertEquals(0, rename.linesChanged());

                FileChange gone = find(changes, "gone.txt");
                assertEquals(FileChange.Type.DELETE, gone.type());
                assertNull(gone.newBlob());
                assertEquals("", repo.read(gone.newBlob()));

                FileChange png = find(changes, "logo.png");
                assertTrue(png.binary());
                assertEquals(0, png.linesChanged());
            }
        }
    }

    @Test
    void textWithALoneCarriageReturnIsNotBinary() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("A.java", "class A {\r\n  int x;\r\n}\r".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .commit("An", "an@x.vn", "add");
            t.write("A.java", "class A {\r\n  int x;\r\n  int y;\r\n}\r".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .commit("An", "an@x.vn", "field");

            try (GitRepository repo = GitRepository.open(dir)) {
                FileChange f = repo.history().get(1).changes().get(0);
                assertFalse(f.binary(), "\\r lẻ không làm file thành nhị phân");
                assertEquals(1, f.linesAdded());
                assertFalse(repo.filesAtHead().get(0).binary());
            }
        }
    }

    @Test
    void mergeCommitsAreListedButNotDiffed() throws Exception {
        try (TestRepo t = TestRepo.init(dir)) {
            t.write("a.txt", "a\n").commit("An", "an@x.vn", "base");
            t.branch("feature").write("b.txt", "b\n").commit("Binh", "binh@x.vn", "feature");
            t.checkout("main").write("c.txt", "c\n").commit("An", "an@x.vn", "main work");
            String merge = t.merge("feature", "An", "an@x.vn");

            try (GitRepository repo = GitRepository.open(dir)) {
                List<CommitInfo> history = repo.history();
                assertEquals(4, history.size());
                CommitInfo last = history.get(3);
                assertEquals(merge, last.sha());
                assertTrue(last.isMerge());
                assertTrue(last.changes().isEmpty());
                assertFalse(history.get(1).isMerge());
            }
        }
    }

    @Test
    void failsClearlyOutsideARepository() {
        assertThrows(java.io.IOException.class, () -> GitRepository.open(dir));
    }

    private static FileChange find(List<FileChange> changes, String path) {
        return changes.stream().filter(f -> path.equals(f.path())).findFirst().orElseThrow();
    }

    @Test
    void recognisesConflictMarkers() {
        assertTrue(GitRepository.conflictMarker("<<<<<<< HEAD"));
        assertTrue(GitRepository.conflictMarker("======="));
        assertTrue(GitRepository.conflictMarker(">>>>>>> feature/cart  "));
        assertTrue(GitRepository.conflictMarker(">>>>>>>"));
        assertFalse(GitRepository.conflictMarker("<<<<<<<<"));
        assertFalse(GitRepository.conflictMarker("// ======="));
        assertFalse(GitRepository.conflictMarker("========"));
    }
}
