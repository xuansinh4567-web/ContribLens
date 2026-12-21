package com.contriblens.process;

import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.policy.Policy;
import com.contriblens.process.policy.PolicyLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Đọc các phiên bản file policy trong lịch sử của nhánh được xét. Mỗi lần file đổi trên đường first-parent (commit
 * thẳng hay merge pull request) là một phiên bản, có hiệu lực từ lúc thay đổi đó vào nhánh. Nhờ vậy quy tắc không hồi
 * tố: commit cũ được xét theo phiên bản có hiệu lực lúc nó được viết.
 */
public final class PolicyHistory {

    /** Tên file policy mặc định ở gốc repo. */
    public static final String FILE = ".contriblens.yml";

    private PolicyHistory() {
    }

    /**
     * @param timeline các phiên bản hợp lệ, rỗng nếu file chưa từng có hoặc chưa có phiên bản nào hợp lệ
     * @param notes phiên bản bị bỏ qua và lý do, số phiên bản không tăng, file bị xóa
     */
    public record Result(Optional<PolicyTimeline> timeline, List<String> notes) {
    }

    public static Result read(RepoFacts facts, String path) {
        List<PolicyTimeline.Entry> entries = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        String previous = null;
        for (Commit c : facts.firstParentCommits(facts.target())) {
            String text = facts.readAt(c.sha(), path).orElse(null);
            if (Objects.equals(text, previous)) {
                continue;
            }
            previous = text;
            if (text == null) {
                if (!entries.isEmpty()) {
                    notes.add(path + " bị xóa ở commit " + c.shortSha() + "; vẫn dùng phiên bản cuối.");
                }
                continue;
            }
            PolicyLoader.Result r = PolicyLoader.load(text);
            if (!r.ok()) {
                notes.add(path + " ở commit " + c.shortSha() + " không hợp lệ, giữ phiên bản trước: "
                        + String.join("; ", r.problems()));
                continue;
            }
            Policy p = r.policy();
            if (!entries.isEmpty() && p.version() <= entries.get(entries.size() - 1).policy().version()) {
                notes.add(path + " đổi ở commit " + c.shortSha() + " nhưng số phiên bản " + p.version()
                        + " không lớn hơn phiên bản trước.");
            }
            entries.add(new PolicyTimeline.Entry(c.committedAt(), c.sha(), p));
        }
        return new Result(entries.isEmpty() ? Optional.empty() : Optional.of(new PolicyTimeline(entries)), notes);
    }
}
