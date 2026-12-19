package com.contriblens.core.identity;

/**
 * Một thành viên sau khi gộp danh tính.
 *
 * @param id khóa ổn định (email, {@code @login} GitHub, hoặc {@code alias:Tên})
 * @param displayName tên hiển thị
 * @param bot tài khoản tự động (vd. dependabot[bot]) hoặc trợ lý AI; không tính vào phần trăm của nhóm
 * @param ai trợ lý AI (vd. Claude, GitHub Copilot) đứng tên tác giả hoặc đồng tác giả
 */
public record Member(String id, String displayName, boolean bot, boolean ai) {
}
