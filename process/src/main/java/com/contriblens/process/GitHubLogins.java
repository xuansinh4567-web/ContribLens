package com.contriblens.process;

import com.contriblens.core.git.Person;
import com.contriblens.core.identity.IdentityResolver;
import com.contriblens.core.identity.Member;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.ForgeData.PullRequest;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Nối tài khoản GitHub với thành viên. Thứ tự: khai báo {@code @login} trong file alias hoặc email ẩn noreply
 * ({@link IdentityResolver#byLogin}); không có thì "bầu" từ dữ liệu GitHub: commit trong pull request mà GitHub đã gắn
 * tài khoản (email của commit khớp một danh tính đã gặp trong lịch sử git), commit squash của pull request (tác giả
 * là người mở) và merge commit tạo trên GitHub (tác giả là người bấm merge).
 */
final class GitHubLogins {

    private GitHubLogins() {
    }

    static Map<String, Member> build(IdentityResolver resolver, RepoFacts facts, ForgeData forge, Consumer<String> note) {
        Map<String, Map<Member, Integer>> votes = new HashMap<>();
        for (PullRequest p : forge.pulls()) {
            for (ForgeData.PrCommit c : p.commits()) {
                if (c.authorLogin() != null && c.authorEmail() != null) {
                    resolver.known(new Person(c.authorName() == null ? "" : c.authorName(), c.authorEmail()))
                            .ifPresent(m -> vote(votes, c.authorLogin(), m));
                }
            }
            if (p.merged() && p.mergeCommitSha() != null) {
                facts.commit(p.mergeCommitSha()).ifPresent(c -> resolver.known(c.author())
                        .ifPresent(m -> vote(votes, c.merge() ? p.mergedBy() : p.author(), m)));
            }
        }

        TreeSet<String> all = new TreeSet<>();
        for (PullRequest p : forge.pulls()) {
            add(all, p.author(), p.mergedBy());
            p.commits().forEach(c -> add(all, c.authorLogin()));
            p.reviews().forEach(r -> add(all, r.author()));
            p.comments().forEach(c -> add(all, c.author()));
            p.events().forEach(e -> add(all, e.actor(), e.subject()));
        }
        for (ForgeData.Issue i : forge.issues()) {
            add(all, i.author(), i.closedBy());
            i.assignees().forEach(a -> add(all, a));
        }

        Map<String, Member> out = new TreeMap<>();
        TreeSet<String> unknown = new TreeSet<>();
        for (String login : all) {
            Optional<Member> m = resolver.byLogin(login);
            if (m.isEmpty() && votes.containsKey(login)) {
                m = votes.get(login).entrySet().stream()
                        .max(Map.Entry.<Member, Integer>comparingByValue()
                                .thenComparing(e -> e.getKey().id(), Comparator.reverseOrder()))
                        .map(Map.Entry::getKey);
            }
            if (m.isPresent()) {
                out.put(login, m.get());
            } else if (!login.endsWith("[bot]")) {
                unknown.add(login);
            }
        }
        if (!unknown.isEmpty()) {
            note.accept("Tài khoản GitHub không khớp thành viên nào nên không tính vi phạm: " + String.join(", ", unknown)
                    + ". Nếu là thành viên, khai báo trong file alias dạng 'Tên = email, @login'.");
        }
        return out;
    }

    private static void vote(Map<String, Map<Member, Integer>> votes, String login, Member m) {
        if (login != null) {
            votes.computeIfAbsent(login, k -> new HashMap<>()).merge(m, 1, Integer::sum);
        }
    }

    private static void add(TreeSet<String> all, String... logins) {
        for (String l : logins) {
            if (l != null && !l.isBlank()) {
                all.add(l);
            }
        }
    }
}
