package com.contriblens.process;

import com.contriblens.core.git.Person;
import com.contriblens.core.identity.Member;
import com.contriblens.forge.ForgeData;
import com.contriblens.process.RepoFacts.Branch;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.RuleSpec;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Những gì một quy tắc được xem: các commit và nhánh thuộc khoảng hiệu lực của phiên bản policy đang xét, đã bỏ tác giả
 * được miễn (bot, {@code ignore_authors}) và commit trước {@code effective_from}.
 */
public final class RuleContext {

    private final RepoFacts facts;
    private final Policy policy;
    private final Function<Person, Member> members;
    private final List<Commit> commits;
    private final List<Branch> branches;
    private final java.util.function.Predicate<Instant> window;
    private final Map<String, Double> points;
    private final ForgeData forge;
    private final Function<String, Member> logins;

    RuleContext(RepoFacts facts, Policy policy, Function<Person, Member> members, List<Commit> commits,
                List<Branch> branches, java.util.function.Predicate<Instant> window, Map<String, Double> points,
                ForgeData forge, Function<String, Member> logins) {
        this.window = window;
        this.points = points;
        this.forge = forge;
        this.logins = logins;
        this.facts = facts;
        this.policy = policy;
        this.members = members;
        this.commits = List.copyOf(commits);
        this.branches = List.copyOf(branches);
    }

    /**
     * Điểm đóng góp của từng commit (sha → tổng điểm, trước khi chia cho đồng tác giả) do phân tích đóng góp
     * tính, hoặc rỗng khi chỉ chạy kiểm tra quy trình.
     */
    public java.util.Optional<Map<String, Double>> points() {
        return java.util.Optional.ofNullable(points);
    }

    /** Dữ liệu GitHub (pull request, review, CI, issue), rỗng khi chạy không có {@code --github}. */
    public java.util.Optional<ForgeData> forge() {
        return java.util.Optional.ofNullable(forge);
    }

    /**
     * Mã thành viên của một tài khoản GitHub, {@code null} nếu là bot, bị bỏ qua theo policy, hoặc không khớp thành
     * viên nào (vd. giảng viên chỉ vào review).
     */
    public String memberOfLogin(String login) {
        if (login == null) {
            return null;
        }
        for (String s : policy.ignoreAuthors()) {
            if (s.equalsIgnoreCase(login) || s.equalsIgnoreCase("@" + login)) {
                return null;
            }
        }
        Member m = logins.apply(login);
        return m == null || m.bot() ? null : m.id();
    }

    /** Thời điểm có thuộc khoảng hiệu lực (phiên bản policy và {@code effective_from}) không. */
    public boolean inWindow(Instant t) {
        return t != null && window.test(t);
    }

    /** Mốc "hiện tại" cho pull request còn mở: lúc lấy dữ liệu GitHub (cố định theo bản chụp). */
    public Instant forgeNow() {
        return forge == null ? now() : forge.fetchedAt();
    }

    public RepoFacts facts() {
        return facts;
    }

    public Policy policy() {
        return policy;
    }

    /** Commit của nhánh được xét trong khoảng hiệu lực, kể cả merge commit. */
    public List<Commit> commits() {
        return commits;
    }

    /** Nhánh làm việc thuộc khoảng hiệu lực (theo lúc merge, hoặc commit cuối nếu chưa merge). */
    public List<Branch> branches() {
        return branches;
    }

    /** Mã thành viên của một danh tính git, {@code null} nếu là bot hoặc bị bỏ qua theo policy. */
    public String memberOf(Person p) {
        if (ignored(p)) {
            return null;
        }
        Member m = members.apply(p);
        return m == null || m.bot() ? null : m.id();
    }

    boolean ignored(Person p) {
        for (String s : policy.ignoreAuthors()) {
            if (s.equalsIgnoreCase(p.name()) || s.equalsIgnoreCase(p.email())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Commit có thuộc khoảng hiệu lực (phiên bản policy và {@code effective_from}) không; dùng cho commit lấy ngoài
     * {@link #commits()}, vd. từ {@link RepoFacts#firstParentCommits(String)}.
     */
    public boolean inWindow(Commit c) {
        return window.test(c.authoredAt());
    }

    /** Nhánh được bảo vệ mà quy tắc áp dụng: tham số {@code branches} nếu có, không thì của policy. */
    public List<String> protectedBranches(RuleSpec spec) {
        List<String> own = spec.strings("branches");
        return own.isEmpty() ? policy.protectedBranches() : own;
    }

    /** Mốc "hiện tại" cố định: thời điểm commit của HEAD. */
    public Instant now() {
        return facts.now();
    }
}
