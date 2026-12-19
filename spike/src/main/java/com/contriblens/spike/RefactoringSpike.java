package com.contriblens.spike;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.refactoringminer.api.Refactoring;
import org.refactoringminer.api.RefactoringHandler;
import org.refactoringminer.rm1.GitHistoryRefactoringMinerImpl;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thử kỹ thuật: chạy RefactoringMiner trên lịch sử một repo, đếm loại refactoring và đo thời gian.
 *
 * <pre>
 * java ... RefactoringSpike &lt;repo&gt; &lt;nhánh&gt;                 (toàn bộ lịch sử)
 * java ... RefactoringSpike &lt;repo&gt; &lt;commit-đầu&gt; &lt;commit-cuối&gt;  (một khoảng commit)
 * </pre>
 *
 * Chỉ chạy trên bản clone dùng một lần: không chạy trên repo đang làm việc.
 */
public final class RefactoringSpike {

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: RefactoringSpike <repo> <branch> | <repo> <startCommit> <endCommit>");
            System.exit(2);
        }
        Map<String, Integer> byType = new TreeMap<>();
        AtomicInteger commitsWithRefactorings = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        RefactoringHandler handler = new RefactoringHandler() {
            @Override
            public void handle(String commitId, List<Refactoring> refactorings) {
                if (!refactorings.isEmpty()) {
                    commitsWithRefactorings.incrementAndGet();
                }
                for (Refactoring r : refactorings) {
                    byType.merge(r.getName(), 1, Integer::sum);
                }
            }

            @Override
            public void handleException(String commitId, Exception e) {
                errors.incrementAndGet();
                System.err.println("Lỗi ở commit " + commitId + ": " + e);
            }

            @Override
            public void onFinish(int refactoringsCount, int commitsCount, int errorCommitsCount) {
                System.out.printf("RefactoringMiner: %d refactoring trong %d commit (%d commit lỗi)%n",
                        refactoringsCount, commitsCount, errorCommitsCount);
            }
        };

        GitHistoryRefactoringMinerImpl miner = new GitHistoryRefactoringMinerImpl();
        long t0 = System.nanoTime();
        try (Repository repo = new FileRepositoryBuilder().findGitDir(new File(args[0])).build()) {
            if (args.length == 2) {
                miner.detectAll(repo, args[1], handler);
            } else {
                miner.detectBetweenCommits(repo, args[1], args[2], handler);
            }
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.printf("Thời gian: %.1f s; commit có refactoring: %d; lỗi: %d%n",
                ms / 1000.0, commitsWithRefactorings.get(), errors.get());
        byType.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(15)
                .forEach(e -> System.out.printf("  %4d  %s%n", e.getValue(), e.getKey()));
    }
}
