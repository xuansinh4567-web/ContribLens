package com.contriblens.process;

import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.git.Person;
import com.contriblens.forge.RepoRef;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Những gì các quy tắc cần biết về repo, đọc một lần: mọi commit của nhánh được xét (kèm người commit và file thay
 * đổi), đường first-parent của nhánh, và các nhánh khác (từ ref và từ message của merge commit).
 */
public final class RepoFacts implements AutoCloseable {

    /**
     * Một commit.
     *
     * @param changes file thay đổi so với cha đầu; rỗng với merge commit
     */
    public record Commit(String sha, Person author, Instant authoredAt, Person committer, Instant committedAt,
                         List<String> parents, String message, List<FileChange> changes) {

        public boolean merge() {
            return parents.size() > 1;
        }

        public String subject() {
            int nl = message.indexOf('\n');
            return (nl < 0 ? message : message.substring(0, nl)).strip();
        }

        public String shortSha() {
            return sha.substring(0, 7);
        }
    }

    /**
     * Một nhánh làm việc.
     *
     * @param name tên nhánh, không có tiền tố remote; {@code null} nếu merge commit không ghi tên
     * @param fromRef tên lấy từ ref còn tồn tại (không chỉ từ message merge)
     * @param tip commit cuối của nhánh
     * @param mergeCommit merge commit đưa nhánh vào nhánh được xét, {@code null} nếu chưa merge
     * @param commits commit chỉ có trên nhánh này, cũ trước
     */
    public record Branch(String name, boolean fromRef, String tip, String mergeCommit, List<Commit> commits) {

        public boolean merged() {
            return mergeCommit != null;
        }

        public Optional<Commit> first() {
            return commits.isEmpty() ? Optional.empty() : Optional.of(commits.get(0));
        }

        public Optional<Commit> last() {
            return commits.isEmpty() ? Optional.empty() : Optional.of(commits.get(commits.size() - 1));
        }
    }

    private static final Pattern MERGE_PR = Pattern.compile("^Merge pull request #\\d+ from [^/\\s]+/(\\S+)");
    private static final Pattern MERGE_BRANCH = Pattern.compile("^Merge (remote-tracking )?branch '([^']+)'");

    private final GitRepository git;
    private final Repository repo;
    private final String target;
    private final String head;
    private final List<Commit> commits;
    private final Map<String, Commit> bySha = new HashMap<>();
    private final List<String> firstParent;
    private final List<Branch> branches;

    private RepoFacts(GitRepository git, Repository repo, String target, String head, List<Commit> commits,
                      List<String> firstParent, List<Branch> branches) {
        this.git = git;
        this.repo = repo;
        this.target = target;
        this.head = head;
        this.commits = commits;
        commits.forEach(c -> bySha.put(c.sha(), c));
        this.firstParent = firstParent;
        this.branches = branches;
    }

    /**
     * @param branch nhánh được xét, {@code null} là nhánh mặc định (như lõi đóng góp)
     */
    public static RepoFacts load(Path dir, String branch) throws IOException {
        GitRepository git = GitRepository.open(dir);
        Repository repo = new FileRepositoryBuilder().findGitDir(dir.toFile()).setMustExist(true).build();
        try {
            GitRepository.Target t = git.resolveTarget(branch);
            List<Commit> commits = new ArrayList<>();
            try (RevWalk walk = new RevWalk(repo)) {
                for (CommitInfo c : git.history(t.commit())) {
                    RevCommit rc = walk.parseCommit(ObjectId.fromString(c.sha()));
                    commits.add(new Commit(c.sha(), c.author(), c.authoredAt(),
                            new Person(rc.getCommitterIdent().getName(), rc.getCommitterIdent().getEmailAddress()),
                            rc.getCommitterIdent().getWhenAsInstant(), c.parents(), c.message(), c.changes()));
                }
            }
            Map<String, Commit> bySha = new HashMap<>();
            commits.forEach(c -> bySha.put(c.sha(), c));
            List<String> fp = new ArrayList<>();
            for (String s = t.commit(); s != null; ) {
                fp.add(s);
                Commit c = bySha.get(s);
                s = c == null || c.parents().isEmpty() ? null : c.parents().get(0);
            }
            java.util.Collections.reverse(fp);
            String name = repo.exactRef("refs/remotes/" + t.name()) != null && t.name().contains("/")
                    ? t.name().substring(t.name().indexOf('/') + 1) : t.name();
            List<Branch> branches = branches(repo, name, t.commit(), bySha, fp);
            return new RepoFacts(git, repo, name, t.commit(), List.copyOf(commits), List.copyOf(fp), branches);
        } catch (IOException | RuntimeException e) {
            repo.close();
            git.close();
            throw e;
        }
    }

    private static List<Branch> branches(Repository repo, String targetName, String targetCommit,
                                         Map<String, Commit> bySha, List<String> firstParent) throws IOException {
        Set<String> onTarget = bySha.keySet();
        Map<String, String> refTips = new TreeMap<>();
        for (Ref r : repo.getRefDatabase().getRefsByPrefix("refs/heads/")) {
            refTips.putIfAbsent(r.getName().substring("refs/heads/".length()), tip(repo, r));
        }
        for (Ref r : repo.getRefDatabase().getRefsByPrefix("refs/remotes/")) {
            String rest = r.getName().substring("refs/remotes/".length());
            int slash = rest.indexOf('/');
            if (slash < 0 || rest.endsWith("/HEAD")) {
                continue;
            }
            refTips.putIfAbsent(rest.substring(slash + 1), tip(repo, r));
        }
        refTips.values().removeIf(java.util.Objects::isNull);
        refTips.remove(targetName);

        List<Branch> result = new ArrayList<>();
        Set<String> namedByRef = new HashSet<>();
        // Nhánh đã merge: mỗi merge commit trên đường first-parent của nhánh được xét.
        for (String sha : firstParent) {
            Commit m = bySha.get(sha);
            if (m == null || !m.merge()) {
                continue;
            }
            String tip = m.parents().get(1);
            List<Commit> own = unique(tip, m.parents().get(0), bySha);
            String name = mergedBranchName(m.subject()).orElse(null);
            boolean fromRef = false;
            for (var e : refTips.entrySet()) {
                if (e.getValue().equals(tip)) {
                    name = e.getKey();
                    fromRef = true;
                    namedByRef.add(e.getKey());
                    break;
                }
            }
            if (name != null && refTips.containsKey(name)) {
                namedByRef.add(name);
                fromRef = true;
            }
            result.add(new Branch(name, fromRef, tip, m.sha(), own));
        }
        // Nhánh chưa merge: ref có commit chưa nằm trong nhánh được xét.
        try (RevWalk walk = new RevWalk(repo)) {
            for (var e : refTips.entrySet()) {
                if (namedByRef.contains(e.getKey()) || onTarget.contains(e.getValue())) {
                    continue;
                }
                walk.reset();
                walk.markStart(walk.parseCommit(ObjectId.fromString(e.getValue())));
                walk.markUninteresting(walk.parseCommit(ObjectId.fromString(targetCommit)));
                List<Commit> own = new ArrayList<>();
                for (RevCommit rc : walk) {
                    own.add(metadata(rc));
                }
                own.sort(Comparator.comparing(Commit::authoredAt).thenComparing(Commit::sha));
                result.add(new Branch(e.getKey(), true, e.getValue(), null, List.copyOf(own)));
            }
        }
        return List.copyOf(result);
    }

    private static String tip(Repository repo, Ref r) throws IOException {
        ObjectId id = r.getPeeledObjectId() != null ? r.getPeeledObjectId() : r.getObjectId();
        if (id == null) {
            return null;
        }
        try (RevWalk walk = new RevWalk(repo)) {
            return walk.parseCommit(id).name();
        } catch (IOException e) {
            return null;
        }
    }

    /** Commit tới được từ {@code tip} mà không tới được từ {@code base}, cũ trước. */
    private static List<Commit> unique(String tip, String base, Map<String, Commit> bySha) {
        Set<String> excluded = ancestors(base, bySha);
        Set<String> seen = new LinkedHashSet<>();
        List<String> stack = new ArrayList<>(List.of(tip));
        while (!stack.isEmpty()) {
            String s = stack.remove(stack.size() - 1);
            if (excluded.contains(s) || !seen.add(s)) {
                continue;
            }
            Commit c = bySha.get(s);
            if (c != null) {
                stack.addAll(c.parents());
            }
        }
        List<Commit> own = new ArrayList<>();
        for (String s : seen) {
            Commit c = bySha.get(s);
            if (c != null) {
                own.add(c);
            }
        }
        own.sort(Comparator.comparing(Commit::authoredAt).thenComparing(Commit::sha));
        return List.copyOf(own);
    }

    private static Set<String> ancestors(String start, Map<String, Commit> bySha) {
        Set<String> seen = new HashSet<>();
        List<String> stack = new ArrayList<>(List.of(start));
        while (!stack.isEmpty()) {
            String s = stack.remove(stack.size() - 1);
            if (!seen.add(s)) {
                continue;
            }
            Commit c = bySha.get(s);
            if (c != null) {
                stack.addAll(c.parents());
            }
        }
        return seen;
    }

    /** Tên nhánh ghi trong message của merge commit do GitHub hoặc git tạo. */
    public static Optional<String> mergedBranchName(String subject) {
        Matcher m = MERGE_PR.matcher(subject);
        if (m.find()) {
            return Optional.of(m.group(1));
        }
        m = MERGE_BRANCH.matcher(subject);
        if (m.find()) {
            String name = m.group(2);
            return Optional.of(m.group(1) != null && name.contains("/") ? name.substring(name.indexOf('/') + 1) : name);
        }
        return Optional.empty();
    }

    /** Nhánh được xét, vd. {@code main}. */
    public String target() {
        return target;
    }

    public String head() {
        return head;
    }

    /** Thời điểm commit của HEAD: mốc "hiện tại" cố định, để cùng repo luôn cho cùng kết quả. */
    public Instant now() {
        return bySha.get(head).committedAt();
    }

    /**
     * Các commit có trên nhánh được xét mà chưa có ở commit {@code previous}. Rỗng ({@link Optional#empty()}) nếu
     * {@code previous} không còn trên nhánh: lịch sử đã bị viết lại sau lần xem trước.
     */
    public Optional<Set<String>> since(String previous) {
        if (!bySha.containsKey(previous)) {
            return Optional.empty();
        }
        Set<String> old = new HashSet<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>(List.of(previous));
        while (!queue.isEmpty()) {
            Commit c = bySha.get(queue.poll());
            if (c != null && old.add(c.sha())) {
                queue.addAll(c.parents());
            }
        }
        Set<String> out = new HashSet<>(bySha.keySet());
        out.removeAll(old);
        return Optional.of(out);
    }

    /** Mọi commit của nhánh được xét, theo thứ tự topo, cũ trước. */
    public List<Commit> commits() {
        return commits;
    }

    public Optional<Commit> commit(String sha) {
        return Optional.ofNullable(bySha.get(sha));
    }

    /** Đường first-parent của nhánh được xét, cũ trước. */
    public List<String> firstParent() {
        return firstParent;
    }

    public List<Branch> branches() {
        return branches;
    }

    /** Commit có nằm trên đường first-parent của nhánh được xét không. */
    public boolean onFirstParent(String sha) {
        return firstParentSet().contains(sha);
    }

    private Set<String> fpSet;

    private Set<String> firstParentSet() {
        if (fpSet == null) {
            fpSet = new HashSet<>(firstParent);
        }
        return fpSet;
    }

    /**
     * Các commit trên đường first-parent của một nhánh (cũ trước), tìm theo ref local rồi {@code origin/<tên>}. Nhánh
     * được xét trả về chính đường của nó; nhánh không có ref trả về rỗng.
     */
    public List<Commit> firstParentCommits(String branch) {
        if (branch.equals(target)) {
            return firstParent.stream().map(bySha::get).filter(java.util.Objects::nonNull).toList();
        }
        try {
            Ref r = repo.exactRef("refs/heads/" + branch);
            if (r == null) {
                r = repo.exactRef("refs/remotes/origin/" + branch);
            }
            String tip = r == null ? null : tip(repo, r);
            if (tip == null) {
                return List.of();
            }
            List<Commit> out = new ArrayList<>();
            try (RevWalk walk = new RevWalk(repo)) {
                for (RevCommit rc = walk.parseCommit(ObjectId.fromString(tip)); rc != null; ) {
                    Commit known = bySha.get(rc.name());
                    out.add(known != null ? known : metadata(rc));
                    rc = rc.getParentCount() == 0 ? null : walk.parseCommit(rc.getParent(0));
                }
            }
            java.util.Collections.reverse(out);
            return List.copyOf(out);
        } catch (IOException e) {
            return List.of();
        }
    }

    private static Commit metadata(RevCommit rc) {
        List<String> parents = new ArrayList<>();
        for (RevCommit p : rc.getParents()) {
            parents.add(p.name());
        }
        return new Commit(rc.name(), new Person(rc.getAuthorIdent().getName(), rc.getAuthorIdent().getEmailAddress()),
                rc.getAuthorIdent().getWhenAsInstant(),
                new Person(rc.getCommitterIdent().getName(), rc.getCommitterIdent().getEmailAddress()),
                rc.getCommitterIdent().getWhenAsInstant(), parents, rc.getFullMessage(), List.of());
    }

    /** Một dòng được thêm: số dòng (từ 1) ở bản mới và nội dung. */
    public record Line(int number, String text) {
    }

    /** Các dòng không trống được thêm hoặc sửa trong một file thay đổi; file bị xóa hay nhị phân trả về rỗng. */
    public List<Line> addedLines(FileChange f) {
        if (f.newBlob() == null || f.binary()) {
            return List.of();
        }
        java.util.TreeSet<Integer> idx = new java.util.TreeSet<>();
        git.lineChanges(f.oldBlob(), f.newBlob(), i -> 0, i -> {
            idx.add(i);
            return 0;
        }, 1);
        String[] lines = git.read(f.newBlob()).split("\n", -1);
        List<Line> out = new ArrayList<>();
        for (int i : idx) {
            if (i < lines.length) {
                out.add(new Line(i + 1, lines[i]));
            }
        }
        return out;
    }

    /**
     * Địa chỉ web của repo trên GitHub, lấy từ {@code remote.origin.url} (vd. {@code https://github.com/nhom/do-an}),
     * để báo cáo dẫn link tới từng commit; rỗng với remote khác hoặc không có remote.
     */
    public Optional<String> webUrl() {
        return RepoRef.parseRemote(repo.getConfig().getString("remote", "origin", "url"))
                .map(r -> "https://github.com/" + r);
    }

    /** Kích thước nội dung (byte). */
    public long size(String blob) {
        try {
            return repo.getObjectDatabase().open(ObjectId.fromString(blob)).getSize();
        } catch (IOException e) {
            return 0;
        }
    }

    public String read(String blob) {
        return git.read(blob);
    }

    /** Nội dung của một file ở commit, nếu có. */
    public Optional<String> readAt(String commit, String path) {
        if (!git.exists(commit, path)) {
            return Optional.empty();
        }
        try {
            for (GitRepository.TrackedFile f : git.filesAt(commit)) {
                if (f.path().equals(path)) {
                    return Optional.of(git.read(f.blob()));
                }
            }
        } catch (IOException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** Thư mục làm việc của repo. */
    public Path dir() {
        return git.workTree();
    }

    Map<String, Commit> index() {
        return new LinkedHashMap<>(bySha);
    }

    @Override
    public void close() {
        repo.close();
        git.close();
    }
}
