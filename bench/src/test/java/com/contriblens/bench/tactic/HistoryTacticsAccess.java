package com.contriblens.bench.tactic;

/** Cho test ở package khác gọi hàm nội bộ. */
public final class HistoryTacticsAccess {

    private HistoryTacticsAccess() {
    }

    public static String allman(String source) {
        return HistoryTactics.allman(source);
    }
}
