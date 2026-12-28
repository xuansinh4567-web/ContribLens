package com.contriblens.cli;

import com.contriblens.forge.ForgeData;
import com.contriblens.forge.GitHubClient;
import com.contriblens.forge.GitHubFetcher;
import com.contriblens.forge.RepoRef;
import com.contriblens.forge.Snapshot;
import com.contriblens.forge.Tokens;
import org.eclipse.jgit.api.Git;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tùy chọn lấy dữ liệu GitHub, dùng chung cho {@code process} và {@code analyze --with-process}.
 *
 * @param fetch gọi GitHub REST API
 * @param offline chỉ đọc cache, không gọi mạng
 * @param useGh lấy token bằng {@code gh auth token} khi không có biến môi trường
 * @param snapshot đọc bản chụp của lần chạy trước thay cho gọi API
 * @param repo repo GitHub dạng {@code chủ/tên}, {@code null} để suy từ remote origin
 */
record GitHubArgs(boolean fetch, boolean offline, boolean useGh, Path snapshot, String repo) {

    static final String USAGE = """
              --github              lấy pull request, review, CI và issue từ GitHub cho các quy tắc cần GitHub
                                    (token đọc trong GITHUB_TOKEN hoặc GH_TOKEN; cache ở ~/.contriblens/github)
              --use-gh              chưa có biến môi trường thì lấy token bằng "gh auth token" (GitHub CLI)
              --offline             chỉ dùng dữ liệu GitHub đã có trong cache, không gọi mạng
              --github-repo <c/t>   repo trên GitHub, vd. nhom3/do-an (mặc định: suy từ remote origin)
              --github-snapshot <file>
                                    dùng bản chụp forge-snapshot.json.gz của một lần chạy trước để đối chứng
            """;

    static final GitHubArgs NONE = new GitHubArgs(false, false, false, null, null);

    /** Có yêu cầu dữ liệu GitHub không. */
    boolean on() {
        return fetch || offline || useGh || snapshot != null || repo != null;
    }

    /** Nơi lấy dữ liệu GitHub cho một lần kiểm tra. */
    interface Source {
        ForgeData load() throws IOException;
    }

    /** Lấy dữ liệu theo tùy chọn: bản chụp, cache (ngoại tuyến) hoặc gọi API. Tiến độ và cảnh báo in ra {@code err}. */
    ForgeData load(Path repoDir, PrintStream err, boolean quiet) throws IOException {
        if (snapshot != null) {
            if (!Files.isRegularFile(snapshot)) {
                throw new ProcessCommand.PolicyException("Không thấy bản chụp " + snapshot);
            }
            return Snapshot.read(snapshot);
        }
        RepoRef ref = (repo != null ? RepoRef.parse(repo) : RepoRef.parseRemote(remote(repoDir)))
                .orElseThrow(() -> new ProcessCommand.PolicyException("Không xác định được repo GitHub từ remote origin. "
                        + "Dùng --github-repo chủ/tên."));
        String token = offline ? null : Tokens.find(System.getenv(),
                useGh ? com.contriblens.core.git.Executables.find("gh").orElse(null) : null).orElse(null);
        if (token == null && !offline) {
            err.println("! Không có token GitHub (GITHUB_TOKEN, GH_TOKEN hoặc --use-gh): chỉ gọi được 60 lần mỗi giờ và "
                    + "không đọc được repo riêng tư.");
        }
        GitHubClient client = new GitHubClient(GitHubClient.Options.defaults(token,
                Path.of(System.getProperty("user.home"), ".contriblens", "github")).offline(offline));
        long[] last = {System.nanoTime()};
        ForgeData d = new GitHubFetcher(client, quiet ? null : s -> {
            if (System.nanoTime() - last[0] > 2_000_000_000L) {
                last[0] = System.nanoTime();
                err.println("  GitHub: " + s);
            }
        }).fetch(ref);
        if (!quiet) {
            GitHubClient.Stats st = client.stats();
            err.println("  GitHub: " + (offline ? "đọc từ cache, không gọi mạng" : st.requests() + " lần gọi API, "
                    + st.notModified() + " lần không đổi so với cache"));
        }
        return d;
    }

    private static String remote(Path repoDir) throws IOException {
        try (Git git = Git.open(repoDir.toFile())) {
            return git.getRepository().getConfig().getString("remote", "origin", "url");
        }
    }

    /**
     * Ghi chú về dữ liệu cho báo cáo. Chỉ lấy từ chính dữ liệu (không ghi số lần gọi API hay tên file bản chụp), để chạy
     * lại bằng bản chụp cho báo cáo giống hệt.
     */
    static List<String> describe(ForgeData d) {
        List<String> notes = new ArrayList<>();
        notes.add("Dữ liệu GitHub của " + d.repo() + " lấy lúc " + d.fetchedAt() + ": " + d.pulls().size()
                + " pull request, " + d.issues().size() + " issue. Trạng thái CI là trạng thái lúc lấy dữ liệu: chạy lại CI "
                + "sau khi merge sẽ đổi kết quả của merge-on-red.");
        for (ForgeData.BranchProtection p : d.protection()) {
            notes.add("Nhánh " + p.branch() + (!"protected".equals(p.status())
                    ? " không được bật bảo vệ trên GitHub: ai có quyền ghi cũng commit thẳng được."
                    : " được bảo vệ trên GitHub" + (p.requiredApprovals() == null
                    ? " (không có quyền admin nên không biết cần mấy lượt duyệt)."
                    : ", cần " + p.requiredApprovals() + " lượt duyệt trước khi merge.")));
        }
        notes.addAll(d.notes());
        return notes;
    }

    /**
     * Commit mà GitHub tạo khi merge pull request nhiều commit → các commit gốc. Bộ phân tích tự bỏ qua những commit
     * không phải squash.
     */
    static Map<String, List<String>> squashMerges(ForgeData d) {
        Map<String, List<String>> out = new HashMap<>();
        for (ForgeData.PullRequest p : d.pulls()) {
            if (p.merged() && p.mergeCommitSha() != null && p.commits().size() > 1) {
                out.put(p.mergeCommitSha(), p.commits().stream().map(ForgeData.PrCommit::sha).toList());
            }
        }
        return out;
    }

    static final class Builder {
        private boolean fetch;
        private boolean offline;
        private boolean useGh;
        private Path snapshot;
        private String repo;

        /** Đọc tùy chọn ở vị trí {@code i}; trả về chỉ số cuối đã dùng, hoặc -1 nếu không phải tùy chọn GitHub. */
        int accept(List<String> args, int i) {
            String a = args.get(i);
            switch (a) {
                case "--github" -> fetch = true;
                case "--offline" -> offline = true;
                case "--use-gh" -> useGh = true;
                case "--github-repo" -> {
                    repo = value(args, ++i, a);
                    if (RepoRef.parse(repo).isEmpty()) {
                        throw new IllegalArgumentException("--github-repo cần dạng chủ/tên, nhận được: " + repo);
                    }
                }
                case "--github-snapshot" -> snapshot = Path.of(value(args, ++i, a));
                default -> {
                    return -1;
                }
            }
            return i;
        }

        GitHubArgs build() {
            if (offline && snapshot != null) {
                throw new IllegalArgumentException("Chọn một trong --offline và --github-snapshot");
            }
            return new GitHubArgs(fetch, offline, useGh, snapshot, repo);
        }

        private static String value(List<String> args, int i, String option) {
            if (i >= args.size() || args.get(i).startsWith("--")) {
                throw new IllegalArgumentException("Thiếu giá trị cho " + option);
            }
            return args.get(i);
        }
    }
}
