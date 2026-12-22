package com.contriblens.process.weekly;

import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.CommitReport;
import com.contriblens.core.analysis.Contribution;
import com.contriblens.core.analysis.MemberReport;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.process.ExceptionRequest;
import com.contriblens.process.Finding;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.ProcessReport.MemberCompliance;
import com.contriblens.process.ProcessReport.MemberInfo;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.Severity;
import com.contriblens.process.rules.Pulls;
import com.contriblens.process.weekly.WeeklyReport.Flag;
import com.contriblens.process.weekly.WeeklyReport.MemberWeek;
import com.contriblens.process.weekly.WeeklyReport.WeekStats;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;

/** Tính bản tin tuần và các cờ cảnh báo từ kết quả phân tích đóng góp và kiểm tra quy trình. */
public final class Weekly {

    /** Số tuần trước dùng để so tỉ lệ tuân thủ. */
    public static final int BEFORE = 3;

    /** Hai tuần có đóng góp dưới mức này so với mức trung bình một người thì coi là im lặng. */
    static final double SILENT_RATIO = 0.05;
    static final double LOAD_SHARE = 0.6;
    static final int LOAD_MIN_PEOPLE = 4;
    static final double INFLATION_RATIO = 3;
    static final double INFLATION_MIN_SHARE = 0.1;
    static final int INFLATION_MIN_LINES = 200;
    static final double COMPLIANCE_DROP = 0.2;
    static final int COMPLIANCE_MIN_CASES = 5;
    static final double UNREVIEWED_SHARE = 0.5;
    static final int UNREVIEWED_MIN_PULLS = 2;

    /**
     * @param weekly kết quả kiểm tra quy trình của riêng từng tuần, cũ trước, tuần cuối là tuần của bản tin
     * @param previousWeek tuần của bản tin trước, {@code null} nếu chưa có
     * @param rewritten commit đầu nhánh của bản tin trước không còn trên nhánh
     * @param fresh commit mới có trên nhánh kể từ bản tin trước, rỗng nếu không biết
     * @param unknown mã thành viên không có trong file alias, rỗng nếu không dùng file alias
     * @param absent tên có trong file alias mà chưa có commit nào
     */
    public record Input(Week week, AnalysisReport analysis, ProcessReport process, List<ProcessReport> weekly, ForgeData forge,
                        String previousWeek, boolean rewritten, Set<String> fresh, Set<String> unknown, List<String> absent) {
    }

    private final Input in;
    private final AnalysisReport r;
    private final List<MemberReport> people;
    private final List<WeekStats> weeks = new ArrayList<>();
    private final List<Flag> flags = new ArrayList<>();

    private Weekly(Input in) {
        this.in = in;
        this.r = in.analysis();
        this.people = r.people();
    }

    public static WeeklyReport of(Input in) {
        return new Weekly(in).report();
    }

    private WeeklyReport report() {
        int n = in.weekly().size();
        for (int i = 0; i < n; i++) {
            weeks.add(stats(in.week().minus(n - 1 - i), in.weekly().get(i)));
        }
        List<Finding> findings = in.process().findings().stream().filter(f -> !f.waived()).filter(this::isNew).toList();
        for (Finding f : findings) {
            if (f.severity() == Severity.CRITICAL) {
                flag(Flag.Type.CRITICAL, f.memberId(), f.message() + where(f.subject()), true);
            }
        }
        if (in.rewritten()) {
            flag(Flag.Type.HISTORY_REWRITTEN, null, "Commit đầu nhánh của bản tin " + in.previousWeek() + " không còn trên nhánh "
                    + r.branch() + ".", true);
        }
        in.absent().forEach(name -> flag(Flag.Type.SILENT, name, "Chưa có commit nào trên nhánh " + r.branch() + ".", false));
        silent();
        for (Finding f : findings) {
            if (f.ruleType().equals("deadline-cramming")) {
                flag(Flag.Type.CRAMMING, f.memberId(), f.message(), false);
            }
        }
        complianceDrop();
        unreviewed();
        inflated();
        load();
        for (MemberReport m : people) {
            if (in.unknown().contains(m.id()) && commits(in.week(), m.id()) > 0) {
                flag(Flag.Type.UNKNOWN_IDENTITY, m.id(), "Có commit trong tuần từ " + String.join(", ",
                        m.identities().stream().map(p -> p.email()).distinct().sorted().toList()) + ", chưa có trong file alias.", false);
            }
        }

        Map<String, String> names = new TreeMap<>();
        in.process().members().forEach(m -> names.put(m.id(), m.name()));
        people.forEach(m -> names.put(m.id(), m.member().displayName()));
        List<String> notes = new ArrayList<>(in.process().notes());
        notes.add("Tuần được tính theo ngày viết commit. Commit viết từ tuần trước nhưng mới push không cộng vào tuần này, "
                + "chạy lại bản tin tuần trước để cập nhật.");
        return new WeeklyReport(in.week().id(), in.week().start().toString(), in.week().end().toString(), r.branch(), r.head(),
                in.previousWeek(), r.algorithmVersion(), in.process().fingerprint().engineVersion(),
                names.entrySet().stream().map(e -> new MemberInfo(e.getKey(), e.getValue())).toList(), weeks, flags, findings,
                in.process().exceptions().stream().filter(x -> x.status() == ExceptionRequest.Status.PENDING).toList(),
                in.process().aiReviews().stream().filter(a -> "fail".equals(a.verdict()) && a.decision() == null
                        && in.week().contains(Instant.parse(a.at()))).toList(), notes);
    }

    /** Vi phạm xảy ra trong tuần, hoặc của commit vừa được đưa lên nhánh sau bản tin trước. */
    private boolean isNew(Finding f) {
        return in.week().contains(Instant.parse(f.at()))
                || f.subject().kind() == Subject.Kind.COMMIT && in.fresh().contains(f.subject().id());
    }

    private static String where(Subject s) {
        return s.kind() == Subject.Kind.COMMIT ? " (commit " + s.id().substring(0, 7) + ")" : "";
    }

    private WeekStats stats(Week w, ProcessReport p) {
        Map<String, Contribution> credit = credit(w.from(), w.until());
        Map<String, MemberCompliance> rates = new TreeMap<>();
        p.memberCompliance().forEach(c -> rates.put(c.memberId(), c));
        List<MemberWeek> members = new ArrayList<>();
        for (MemberReport m : people) {
            MemberCompliance c = rates.get(m.id());
            members.add(new MemberWeek(m.id(), commits(w, m.id()), lines(w, m.id()), credit.getOrDefault(m.id(), Contribution.ZERO),
                    c == null ? 0 : c.opportunities(), c == null ? 0 : c.findings(), c == null ? null : c.compliance()));
        }
        members.sort(Comparator.comparing(MemberWeek::memberId));
        if (in.forge() == null) {
            return new WeekStats(w.id(), members, null, null);
        }
        List<PullRequest> merged = in.forge().pulls().stream().filter(x -> x.merged() && w.contains(x.mergedAt())).toList();
        return new WeekStats(w.id(), members, merged.size(),
                (int) merged.stream().filter(x -> Pulls.reviewsByOthers(x, x.mergedAt()).isEmpty()).count());
    }

    private int commits(Week w, String member) {
        return (int) r.commits().stream().filter(c -> !c.merge() && c.memberId().equals(member) && w.contains(c.authoredAt())).count();
    }

    private long lines(Week w, String member) {
        return r.commits().stream().filter(c -> !c.merge() && c.memberId().equals(member) && w.contains(c.authoredAt()))
                .mapToLong(CommitReport::linesChanged).sum();
    }

    private Map<String, Contribution> credit(Instant from, Instant until) {
        Map<String, Contribution> out = new TreeMap<>();
        for (CommitReport c : r.commits()) {
            if (c.inWindow() && (from == null || !c.authoredAt().isBefore(from)) && c.authoredAt().isBefore(until)) {
                c.creditShares().forEach((m, k) -> out.merge(m, c.contribution().times(k), Contribution::plus));
            }
        }
        return out;
    }

    /** Hai tuần liền gần như không đóng góp gì, trong khi nhóm vẫn làm việc cả hai tuần. */
    private void silent() {
        Week before = in.week().minus(1);
        Map<String, Contribution> now = credit(in.week().from(), in.week().until());
        Map<String, Contribution> last = credit(before.from(), before.until());
        double a = sum(now, Contribution::total);
        double b = sum(last, Contribution::total);
        if (a <= 0 || b <= 0) {
            return;
        }
        double enough = SILENT_RATIO * (a + b) / people.size();
        for (MemberReport m : people) {
            boolean joined = r.commits().stream().anyMatch(c -> c.creditedIds().contains(m.id()) && c.authoredAt().isBefore(before.from()));
            double own = now.getOrDefault(m.id(), Contribution.ZERO).total() + last.getOrDefault(m.id(), Contribution.ZERO).total();
            if (joined && own < enough) {
                Instant lastSeen = r.commits().stream().filter(c -> c.creditedIds().contains(m.id()) && c.authoredAt().isBefore(in.week().until()))
                        .map(CommitReport::authoredAt).max(Comparator.naturalOrder()).orElseThrow();
                flag(Flag.Type.SILENT, m.id(), "Hai tuần liền gần như không có thay đổi đáng kể, trong khi nhóm vẫn làm việc. "
                        + "Commit gần nhất: tuần " + Week.of(lastSeen).id() + ".", false);
            }
        }
    }

    private void complianceDrop() {
        if (weeks.size() < 2) {
            return;
        }
        for (MemberWeek m : weeks.get(weeks.size() - 1).members()) {
            if (m.compliance() == null || m.opportunities() < COMPLIANCE_MIN_CASES) {
                continue;
            }
            double[] before = weeks.subList(0, weeks.size() - 1).stream().flatMap(w -> w.members().stream())
                    .filter(x -> x.memberId().equals(m.memberId()) && x.compliance() != null && x.opportunities() >= COMPLIANCE_MIN_CASES)
                    .mapToDouble(MemberWeek::compliance).toArray();
            double avg = java.util.Arrays.stream(before).average().orElse(0);
            if (before.length > 0 && avg - m.compliance() > COMPLIANCE_DROP) {
                flag(Flag.Type.COMPLIANCE_DROP, m.memberId(), String.format(Locale.ROOT,
                        "Tuân thủ quy ước %.0f%%, trung bình %d tuần trước là %.0f%%.", 100 * m.compliance(), before.length, 100 * avg), false);
            }
        }
    }

    private void unreviewed() {
        WeekStats w = weeks.get(weeks.size() - 1);
        if (w.pullsMerged() != null && w.pullsMerged() >= UNREVIEWED_MIN_PULLS
                && w.pullsUnreviewed() > UNREVIEWED_SHARE * w.pullsMerged()) {
            flag(Flag.Type.REVIEW_SKIPPED, null, w.pullsUnreviewed() + "/" + w.pullsMerged()
                    + " pull request merge trong tuần không có ai khác review.", false);
        }
    }

    /** Nhiều dòng nhưng ít nội dung. Tính mọi chiều kể cả dọn dẹp, để người viết test hay xóa code cũ không bị gắn cờ oan. */
    private void inflated() {
        List<MemberWeek> w = weeks.get(weeks.size() - 1).members();
        double lines = w.stream().mapToLong(MemberWeek::lines).sum();
        double work = w.stream().mapToDouble(m -> work(m.contribution())).sum();
        for (MemberWeek m : w) {
            double lineShare = lines <= 0 ? 0 : m.lines() / lines;
            double workShare = work <= 0 ? 0 : work(m.contribution()) / work;
            if (m.lines() >= INFLATION_MIN_LINES && lineShare >= INFLATION_MIN_SHARE && lineShare > INFLATION_RATIO * workShare) {
                flag(Flag.Type.INFLATED, m.memberId(), String.format(Locale.ROOT,
                        "%d dòng, bằng %.0f%% số dòng của nhóm trong tuần, nhưng chỉ %.0f%% đóng góp.", m.lines(), 100 * lineShare,
                        100 * workShare), false);
            }
        }
    }

    private static double work(Contribution c) {
        return c.total() + c.cleanup();
    }

    /** Từ đầu dự án tới hết tuần này, một người viết phần lớn code. */
    private void load() {
        if (people.size() < LOAD_MIN_PEOPLE) {
            return;
        }
        Map<String, Contribution> all = credit(null, in.week().until());
        ToDoubleFunction<Contribution> code = c -> c.volume() + c.ui();
        double total = sum(all, code);
        for (MemberReport m : people) {
            double share = total <= 0 ? 0 : code.applyAsDouble(all.getOrDefault(m.id(), Contribution.ZERO)) / total;
            if (share > LOAD_SHARE) {
                flag(Flag.Type.LOAD, m.id(), String.format(Locale.ROOT, "Viết %.0f%% code và giao diện của nhóm %d người tính tới tuần này.",
                        100 * share, people.size()), false);
            }
        }
    }

    private double sum(Map<String, Contribution> by, ToDoubleFunction<Contribution> f) {
        return people.stream().mapToDouble(m -> f.applyAsDouble(by.getOrDefault(m.id(), Contribution.ZERO))).sum();
    }

    private void flag(Flag.Type type, String member, String message, boolean urgent) {
        flags.add(new Flag(type, member, message, urgent));
    }
}
