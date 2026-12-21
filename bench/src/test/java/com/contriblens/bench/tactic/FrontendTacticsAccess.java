package com.contriblens.bench.tactic;

/** Cho test ở package khác gọi hàm nội bộ. */
public final class FrontendTacticsAccess {

    private FrontendTacticsAccess() {
    }

    public static String renameLocals(String source, String suffix) {
        return FrontendTactics.renameLocals(source, suffix);
    }
}
