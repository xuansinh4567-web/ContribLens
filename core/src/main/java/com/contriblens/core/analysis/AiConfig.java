package com.contriblens.core.analysis;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Một file hay thư mục cấu hình trợ lý AI trong repo, và mọi lần nó xuất hiện hay biến mất. Đây là dấu hiệu gián tiếp
 * rằng nhóm có dùng AI khi viết code, không cho biết code nào do AI viết.
 *
 * @param path   gốc cấu hình: file (vd. {@code CLAUDE.md}) hoặc thư mục kết thúc bằng {@code /} (vd. {@code .agents/})
 * @param agent  trợ lý dùng file này, theo {@code ai-agents.txt}
 * @param atHead còn ở bản cuối của nhánh được phân tích
 * @param events các lần thêm và xóa, theo thứ tự lịch sử
 * @param changedBy số commit của mỗi thành viên sửa, thêm hay xóa file bên trong mà cấu hình vẫn còn (vd. thêm một skill
 *                  vào {@code .agents/})
 */
public record AiConfig(String path, String agent, boolean atHead, List<Event> events, Map<String, Integer> changedBy) {

    public AiConfig {
        events = List.copyOf(events);
        changedBy = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(changedBy));
    }

    /**
     * Một commit làm file cấu hình xuất hiện (trước đó chưa có) hoặc biến mất (sau đó không còn), so với commit cha
     * đầu tiên. Thêm file vào một thư mục cấu hình đã có, hay sửa file, không phải sự kiện.
     *
     * @param added {@code true} nếu thêm, {@code false} nếu xóa
     */
    public record Event(boolean added, String sha, String memberId, Instant at) {
    }
}
