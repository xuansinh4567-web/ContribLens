package com.contriblens.core.analysis;

import com.contriblens.core.git.CommitInfo;
import com.contriblens.core.git.FileChange;
import com.contriblens.core.git.GitRepository;
import com.contriblens.core.identity.AiAgents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ghi lại mọi lần file cấu hình trợ lý AI được thêm vào hay bị xóa khỏi repo, khi duyệt lịch sử theo thứ tự. */
final class AiConfigHistory {

    private final GitRepository repo;
    private final Map<String, String> agents = new LinkedHashMap<>();
    private final Map<String, List<AiConfig.Event>> events = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> changedBy = new LinkedHashMap<>();

    AiConfigHistory(GitRepository repo) {
        this.repo = repo;
    }

    /** Xét một commit (không phải merge) do thành viên {@code memberId} làm. */
    void add(CommitInfo c, String memberId) {
        Map<String, String> touched = new LinkedHashMap<>();
        for (FileChange f : c.changes()) {
            for (String path : new String[] {f.oldPath(), f.newPath()}) {
                if (path != null) {
                    AiAgents.config(path).ifPresent(r -> touched.putIfAbsent(r.path(), r.agent()));
                }
            }
        }
        String parent = c.parents().isEmpty() ? null : c.parents().get(0);
        for (var e : touched.entrySet()) {
            String path = treePath(e.getKey());
            boolean before = parent != null && repo.exists(parent, path);
            boolean after = repo.exists(c.sha(), path);
            agents.putIfAbsent(e.getKey(), e.getValue());
            if (before != after) {
                events.computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                        .add(new AiConfig.Event(after, c.sha(), memberId, c.authoredAt()));
            } else if (after) {
                changedBy.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>()).merge(memberId, 1, Integer::sum);
            }
        }
    }

    /** Các file cấu hình AI đã từng có, theo thứ tự được nhắc tới lần đầu. */
    List<AiConfig> result(String head) {
        List<AiConfig> result = new ArrayList<>();
        for (String root : agents.keySet()) {
            if (!events.containsKey(root) && !changedBy.containsKey(root)) {
                continue;
            }
            result.add(new AiConfig(root, agents.get(root), repo.exists(head, treePath(root)),
                    events.getOrDefault(root, List.of()), changedBy.getOrDefault(root, Map.of())));
        }
        return result;
    }

    private static String treePath(String root) {
        return root.endsWith("/") ? root.substring(0, root.length() - 1) : root;
    }
}
