package com.contriblens.cli;

import com.contriblens.forge.RepoRef;

import java.nio.file.Path;
import java.util.List;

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
