package com.contriblens.process;

import com.contriblens.process.RepoFacts.Commit;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đề nghị miễn trừ do người viết commit ghi bằng trailer {@code Process-Exception: <mã quy tắc> <lý do>}. Chỉ là đề nghị:
 * vi phạm vẫn tính cho tới khi người duyệt thêm một {@code waiver} vào file quy tắc.
 *
 * @param memberId người viết commit
 */
public record ExceptionRequest(String ruleId, String commit, String memberId, String reason, Status status) {

    public enum Status {
        /** Có vi phạm tương ứng, chờ người duyệt. */
        PENDING("chờ duyệt"),
        /** Đã có waiver. */
        APPROVED("đã miễn"),
        /** Commit này không vi phạm quy tắc được nêu, hoặc policy không có quy tắc đó. */
        NOT_NEEDED("không có vi phạm tương ứng");

        public final String label;

        Status(String label) {
            this.label = label;
        }
    }

    private static final Pattern TRAILER = Pattern.compile("(?im)^Process-Exception:[ \\t]*(\\S+)[ \\t]+(\\S.*)$");

    static List<ExceptionRequest> of(List<Commit> commits, Function<Commit, String> memberOf, List<Finding> findings) {
        Set<String> open = new HashSet<>();
        Set<String> waived = new HashSet<>();
        for (Finding f : findings) {
            if (f.subject().kind() == Subject.Kind.COMMIT) {
                (f.waived() ? waived : open).add(f.ruleId() + " " + f.subject().id());
            }
        }
        List<ExceptionRequest> out = new ArrayList<>();
        for (Commit c : commits) {
            Matcher m = TRAILER.matcher(c.message());
            while (m.find()) {
                String key = m.group(1) + " " + c.sha();
                out.add(new ExceptionRequest(m.group(1), c.sha(), memberOf.apply(c), m.group(2).strip(),
                        open.contains(key) ? Status.PENDING : waived.contains(key) ? Status.APPROVED : Status.NOT_NEEDED));
            }
        }
        return out;
    }
}
