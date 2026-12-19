package com.contriblens.spike;

import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Thử kỹ thuật: đi qua lịch sử nhánh hiện tại của một repo, so sánh số dòng thay đổi
 * với số "đơn vị thay đổi" do GumTree tính, và đo thời gian.
 *
 * <pre>
 * java ... AstDiffSpike &lt;repo&gt; &lt;file-tsv-đầu-ra&gt; [số-commit-tối-đa]
 * </pre>
 */
public final class AstDiffSpike {

    record CommitRow(String sha, String author, int files, int locAll, int locJava,
                     UnitCounter.Result units, long millis, boolean merge) {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: AstDiffSpike <repo> <out.tsv> [maxCommits]");
            System.exit(2);
        }
        File repoDir = new File(args[0]);
        Path out = Path.of(args[1]);
        int max = args.length > 2 ? Integer.parseInt(args[2]) : Integer.MAX_VALUE;

        UnitCounter counter = new UnitCounter();
        Map<String, UnitCounter.Result> cache = new HashMap<>();
        int cacheHits = 0, javaPairs = 0;
        List<CommitRow> rows = new ArrayList<>();
        long started = System.nanoTime();

        try (Repository repo = new FileRepositoryBuilder().findGitDir(repoDir).build();
             RevWalk walk = new RevWalk(repo);
             DiffFormatter df = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
            df.setRepository(repo);
            df.setDiffComparator(RawTextComparator.DEFAULT);
            df.setDetectRenames(true);

            walk.markStart(walk.parseCommit(repo.resolve("HEAD")));
            walk.sort(RevSort.TOPO);
            List<RevCommit> commits = new ArrayList<>();
            for (RevCommit c : walk) {
                commits.add(c);
            }
            // Lấy N commit mới nhất, rồi xử lý theo thứ tự thời gian.
            commits = new ArrayList<>(commits.subList(0, Math.min(max, commits.size())));
            java.util.Collections.reverse(commits);

            for (RevCommit commit : commits) {
                long t0 = System.nanoTime();
                String author = commit.getAuthorIdent().getEmailAddress();
                if (commit.getParentCount() > 1) {
                    rows.add(new CommitRow(commit.abbreviate(7).name(), author, 0, 0, 0,
                            UnitCounter.Result.EMPTY, 0, true));
                    continue;
                }
                AbstractTreeIterator oldTree = commit.getParentCount() == 0
                        ? new EmptyTreeIterator()
                        : treeOf(repo, walk.parseCommit(commit.getParent(0)));
                AbstractTreeIterator newTree = treeOf(repo, commit);
                List<DiffEntry> entries = df.scan(oldTree, newTree);

                int locAll = 0, locJava = 0;
                UnitCounter.Result sum = UnitCounter.Result.EMPTY;
                for (DiffEntry e : entries) {
                    int loc = 0;
                    for (Edit edit : df.toFileHeader(e).toEditList()) {
                        loc += edit.getLengthA() + edit.getLengthB();
                    }
                    locAll += loc;
                    String path = e.getChangeType() == DiffEntry.ChangeType.DELETE ? e.getOldPath() : e.getNewPath();
                    if (!path.endsWith(".java")) {
                        continue;
                    }
                    locJava += loc;
                    javaPairs++;
                    String key = e.getOldId().name() + ":" + e.getNewId().name();
                    UnitCounter.Result r = cache.get(key);
                    if (r != null) {
                        cacheHits++;
                    } else {
                        String before = read(repo, e.getChangeType() == DiffEntry.ChangeType.ADD ? null : e.getOldId().toObjectId());
                        String after = read(repo, e.getChangeType() == DiffEntry.ChangeType.DELETE ? null : e.getNewId().toObjectId());
                        r = counter.diff(before, after);
                        cache.put(key, r);
                    }
                    sum = sum.plus(r);
                }
                rows.add(new CommitRow(commit.abbreviate(7).name(), author, entries.size(), locAll, locJava,
                        sum, (System.nanoTime() - t0) / 1_000_000, false));
            }
        }
        long totalMs = (System.nanoTime() - started) / 1_000_000;
        writeTsv(out, rows);
        printSummary(rows, totalMs, javaPairs, cacheHits);
    }

    private static AbstractTreeIterator treeOf(Repository repo, RevCommit c) throws Exception {
        CanonicalTreeParser p = new CanonicalTreeParser();
        try (var reader = repo.newObjectReader()) {
            p.reset(reader, c.getTree().getId());
        }
        return p;
    }

    private static String read(Repository repo, ObjectId id) throws Exception {
        if (id == null) {
            return "";
        }
        return new String(repo.open(id).getBytes(), StandardCharsets.UTF_8);
    }

    private static void writeTsv(Path out, List<CommitRow> rows) throws Exception {
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            w.println("sha\tauthor\tmerge\tfiles\tloc_all\tloc_java\tunits\tstatements\tdeclarations\timports\tjavadoc\tmoves\tactions\tms");
            for (CommitRow r : rows) {
                UnitCounter.Result u = r.units();
                w.printf("%s\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d%n", r.sha(), r.author(), r.merge(),
                        r.files(), r.locAll(), r.locJava(), u.units(), u.statements(), u.declarations(),
                        u.imports(), u.javadoc(), u.moves(), u.actions(), r.millis());
            }
        }
    }

    private static void printSummary(List<CommitRow> rows, long totalMs, int javaPairs, int cacheHits) {
        List<CommitRow> analysed = rows.stream().filter(r -> !r.merge()).toList();
        long merges = rows.size() - analysed.size();
        System.out.printf("Commits: %d (đã phân tích %d, bỏ qua %d merge)%n", rows.size(), analysed.size(), merges);
        System.out.printf("Cặp file Java đã diff: %d (trúng cache %d)%n", javaPairs, cacheHits);
        System.out.printf("Tổng thời gian: %.1f s, trung bình %.0f ms/commit, %.1f s cho 100 commit%n",
                totalMs / 1000.0, (double) totalMs / Math.max(1, analysed.size()),
                totalMs / 10.0 / Math.max(1, analysed.size()));

        long javaTouched = analysed.stream().filter(r -> r.locJava() > 0).count();
        List<CommitRow> zeroUnits = analysed.stream().filter(r -> r.locJava() > 0 && r.units().units() == 0).toList();
        System.out.printf("Commit có sửa Java: %d; trong đó %d commit đổi dòng Java nhưng 0 đơn vị (AST không đổi ở câu lệnh/khai báo)%n",
                javaTouched, zeroUnits.size());
        zeroUnits.stream().limit(8).forEach(r -> System.out.printf("  %s  %d dòng Java, import %d, javadoc %d, move %d%n",
                r.sha(), r.locJava(), r.units().imports(), r.units().javadoc(), r.units().moves()));

        System.out.println("Top 8 commit theo số dòng (mọi file) so với đơn vị:");
        analysed.stream().sorted(Comparator.comparingInt(CommitRow::locAll).reversed()).limit(8)
                .forEach(r -> System.out.printf("  %s  %6d dòng (Java %5d) -> %4d đơn vị  [%d ms]%n",
                        r.sha(), r.locAll(), r.locJava(), r.units().units(), r.millis()));
        System.out.println("Commit chậm nhất:");
        analysed.stream().sorted(Comparator.comparingLong(CommitRow::millis).reversed()).limit(3)
                .forEach(r -> System.out.printf("  %s  %d ms, %d file, %d dòng Java%n",
                        r.sha(), r.millis(), r.files(), r.locJava()));

        // Phần trăm theo tác giả: đếm commit, đếm dòng, đơn vị. Tác giả được ẩn danh thành A, B, C…
        Map<String, long[]> byAuthor = new LinkedHashMap<>();
        for (CommitRow r : analysed) {
            long[] a = byAuthor.computeIfAbsent(r.author(), k -> new long[3]);
            a[0]++;
            a[1] += r.locAll();
            a[2] += r.units().units();
        }
        long tc = analysed.size();
        long tl = analysed.stream().mapToLong(CommitRow::locAll).sum();
        long tu = analysed.stream().mapToLong(r -> r.units().units()).sum();
        System.out.printf("Tác giả (%d người), sắp theo số commit:%n", byAuthor.size());
        List<long[]> authors = byAuthor.values().stream().sorted((x, y) -> Long.compare(y[0], x[0])).toList();
        char label = 'A';
        for (long[] a : authors.subList(0, Math.min(10, authors.size()))) {
            System.out.printf("  %c  commit %5.1f%%  dòng %5.1f%%  đơn vị %5.1f%%%n", label++,
                    100.0 * a[0] / Math.max(1, tc), 100.0 * a[1] / Math.max(1, tl), 100.0 * a[2] / Math.max(1, tu));
        }
    }
}
