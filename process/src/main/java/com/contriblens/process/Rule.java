package com.contriblens.process;

import com.contriblens.process.policy.RuleSpec;

/** Cách kiểm tra một loại quy tắc trong danh mục. */
public interface Rule {

    /** Loại quy tắc, trùng với {@link com.contriblens.process.policy.RuleType#type()}. */
    String type();

    /**
     * Báo mọi lần xét (opportunity) và mọi vi phạm cho {@code sink}. Mỗi vi phạm phải đi kèm một lần xét cùng đối
     * tượng và cùng người.
     */
    void check(RuleContext ctx, RuleSpec spec, Sink sink);

    /** Nơi quy tắc báo kết quả. */
    interface Sink {
        void opportunity(String memberId, Subject subject);

        void finding(String memberId, Subject subject, java.time.Instant at, String message,
                     java.util.Map<String, String> evidence);
    }
}
