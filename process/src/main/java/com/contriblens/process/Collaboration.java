package com.contriblens.process;

import com.contriblens.core.identity.Member;
import com.contriblens.forge.ForgeData;
import com.contriblens.forge.ForgeData.Issue;
import com.contriblens.forge.ForgeData.PullRequest;
import com.contriblens.forge.ForgeData.Review;
import com.contriblens.forge.ForgeData.ReviewComment;
import com.contriblens.process.rules.Pulls;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phần phối hợp của một người mà lịch sử git không thấy, đếm từ GitHub. Chỉ là số đếm để đọc cùng điểm đóng góp, không
 * quy ra điểm và không cộng vào tổng: chưa có cơ sở nào để nói một lượt review đáng bao nhiêu dòng code.
 *
 * @param pullsOpened số pull request đã mở
 * @param pullsMerged trong đó số đã được merge
 * @param pullsReviewed số pull request của người khác đã review
 * @param pullsReviewedInDepth trong đó số có nhận xét thật, không chỉ bấm duyệt hoặc "LGTM"
 * @param reviewComments số nhận xét có nội dung trên code của người khác
 * @param issuesClosed số issue đã đóng nhờ pull request của người này ("Closes #12")
 */
public record Collaboration(String memberId, int pullsOpened, int pullsMerged, int pullsReviewed,
                            int pullsReviewedInDepth, int reviewComments, int issuesClosed) {

    private static final Pattern CLOSES = Pattern.compile("(?i)\\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?):?\\s+#(\\d+)");

    static List<Collaboration> of(ForgeData forge, Map<String, Member> logins) {
        Map<String, Integer> closed = new HashMap<>();
        for (Issue i : forge.issues()) {
            if ("closed".equals(i.state())) {
                closed.put(String.valueOf(i.number()), i.number());
            }
        }
        Map<String, int[]> n = new TreeMap<>();
        Set<Integer> credited = new HashSet<>();
        for (PullRequest p : forge.pulls()) {
            int[] author = row(n, logins, p.author());
            if (author != null) {
                author[0]++;
                if (p.merged()) {
                    author[1]++;
                    Matcher m = CLOSES.matcher((p.title() == null ? "" : p.title()) + "\n" + (p.body() == null ? "" : p.body()));
                    while (m.find()) {
                        Integer issue = closed.get(m.group(1));
                        if (issue != null && credited.add(issue)) {
                            author[5]++;
                        }
                    }
                }
            }
            // Một người có thể review nhiều lần: mỗi pull request chỉ đếm một lần cho họ.
            Set<int[]> reviewed = new HashSet<>();
            Set<int[]> inDepth = new HashSet<>();
            for (Review r : p.reviews()) {
                int[] who = row(n, logins, r.author());
                if (who != null && who != author) {
                    reviewed.add(who);
                    if (Pulls.substantive(r.body())) {
                        inDepth.add(who);
                    }
                }
            }
            for (ReviewComment c : p.comments()) {
                int[] who = row(n, logins, c.author());
                if (who != null && who != author && Pulls.substantive(c.body())) {
                    who[4]++;
                    reviewed.add(who);
                    inDepth.add(who);
                }
            }
            reviewed.forEach(w -> w[2]++);
            inDepth.forEach(w -> w[3]++);
        }
        return n.entrySet().stream().map(e -> new Collaboration(e.getKey(), e.getValue()[0], e.getValue()[1],
                e.getValue()[2], e.getValue()[3], e.getValue()[4], e.getValue()[5])).toList();
    }

    private static int[] row(Map<String, int[]> n, Map<String, Member> logins, String login) {
        Member m = login == null ? null : logins.get(login);
        return m == null || m.bot() ? null : n.computeIfAbsent(m.id(), k -> new int[6]);
    }
}
