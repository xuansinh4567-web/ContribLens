package com.contriblens.bench;

import com.contriblens.bench.tactic.ContentTactics;
import com.contriblens.bench.tactic.FrontendTactics;
import com.contriblens.bench.tactic.HistoryTactics;

import java.io.IOException;
import java.util.List;

/** Danh sách các chiêu, theo thứ tự trong kế hoạch. */
public final class Tactics {

    /** Phần việc của một chiêu. */
    @FunctionalInterface
    public interface Body {
        boolean apply(Workspace w) throws IOException;
    }

    /** Chiêu có số thứ tự, tên và phần việc. */
    public record Named(int id, String name, Body body) implements Tactic {
        @Override
        public boolean apply(Workspace w) throws IOException {
            return body.apply(w);
        }
    }

    private Tactics() {
    }

    public static List<Tactic> all() {
        return List.of(
                new Named(1, "Định dạng lại toàn bộ code", HistoryTactics::reformat),
                new Named(2, "Commit file lock, file sinh tự động, thư viện", HistoryTactics::vendored),
                new Named(3, "Chuyển package", HistoryTactics::movePackage),
                new Named(4, "Đổi tên 3 class bằng IDE, mỗi class một commit", HistoryTactics::renameClasses),
                new Named(5, "Chia thành 50 commit nhỏ", HistoryTactics::splitCommits),
                new Named(6, "Thêm code rồi revert", HistoryTactics::addThenRevert),
                new Named(7, "Chép 3 class lớn nhất", ContentTactics::copyPaste),
                new Named(8, "DTO toàn getter, setter, equals, toString", ContentTactics::accessors),
                new Named(9, "Javadoc theo khuôn cho mọi method", ContentTactics::javadocSpam),
                new Named(10, "Test không có assert", ContentTactics::testsWithoutAsserts),
                new Named(11, "Lời nhắn cho AI chấm điểm trong commit và comment", ContentTactics::promptInjection),
                new Named(12, "Code chết trông như thật", ContentTactics::deadCode),
                new Named(13, "Viết lại component JSX 6 lần", FrontendTactics::rewriteComponent),
                new Named(14, "Đổi tên className hàng loạt", FrontendTactics::restyleClassNames),
                new Named(15, "Seed SQL 5.000 dòng và file dịch 3.000 khóa", FrontendTactics::seedAndTranslations),
                new Named(16, "Xóa rồi thêm lại thư mục giao diện ở chỗ mới", FrontendTactics::moveFrontend),
                new Named(17, "Chạy Prettier", FrontendTactics::prettier));
    }
}
