package com.contriblens.process;

import com.contriblens.process.ProcessReport.MemberCompliance;
import com.contriblens.process.ProcessReport.RuleCompliance;
import com.contriblens.process.ProcessReport.RuleInfo;
import com.contriblens.process.ProcessReport.Tally;
import com.contriblens.process.policy.RuleTypes;
import com.contriblens.process.policy.Severity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Tỉ lệ tuân thủ theo quy tắc và theo người, tính từ bảng đếm. */
public final class Compliance {

    private Compliance() {
    }

    /** {@code 1 − vi phạm / lần xét}, làm tròn 4 chữ số; {@code null} khi chưa được xét lần nào. */
    public static Double rate(double findings, double opportunities) {
        return opportunities <= 0 ? null : Math.round((1 - findings / opportunities) * 10_000) / 10_000.0;
    }

    /** Quy tắc AI đánh giá không có trong bảng: kết quả của chúng chỉ là gợi ý, xem {@link AiReview}. */
    public static List<RuleCompliance> byRule(List<RuleInfo> rules, List<Tally> tallies) {
        Map<String, int[]> sums = new LinkedHashMap<>();
        rules.stream().filter(r -> RuleTypes.find(r.type()).map(t -> !t.ai()).orElse(true))
                .forEach(r -> sums.put(r.id(), new int[3]));
        for (Tally t : tallies) {
            int[] s = sums.computeIfAbsent(t.ruleId(), k -> new int[3]);
            s[0] += t.opportunities();
            s[1] += t.findings();
            s[2] += t.waived();
        }
        Map<String, Severity> severity = severities(rules);
        List<RuleCompliance> out = new ArrayList<>();
        sums.forEach((id, s) -> out.add(new RuleCompliance(id, severity.get(id), s[0], s[1], s[2], rate(s[1], s[0]))));
        return out;
    }

    public static List<MemberCompliance> byMember(List<RuleInfo> rules, List<Tally> tallies, List<Finding> findings) {
        Map<String, Severity> severity = severities(rules);
        Map<String, long[]> sums = new TreeMap<>();
        for (Tally t : tallies) {
            int w = severity.getOrDefault(t.ruleId(), Severity.MINOR).weight;
            long[] s = sums.computeIfAbsent(t.memberId(), k -> new long[6]);
            s[0] += t.opportunities();
            s[1] += t.findings();
            s[2] += t.waived();
            s[3] += (long) w * t.opportunities();
            s[4] += (long) w * t.findings();
        }
        for (Finding f : findings) {
            if (!f.waived() && f.severity() == Severity.CRITICAL && sums.containsKey(f.memberId())) {
                sums.get(f.memberId())[5]++;
            }
        }
        List<MemberCompliance> out = new ArrayList<>();
        sums.forEach((m, s) -> out.add(new MemberCompliance(m, (int) s[0], (int) s[1], (int) s[2], rate(s[4], s[3]),
                (int) s[5])));
        return out;
    }

    private static Map<String, Severity> severities(List<RuleInfo> rules) {
        Map<String, Severity> out = new LinkedHashMap<>();
        rules.forEach(r -> out.put(r.id(), r.severity()));
        return out;
    }
}
