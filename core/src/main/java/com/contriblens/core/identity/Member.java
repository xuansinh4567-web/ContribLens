package com.contriblens.core.identity;

/**
 * Một thành viên sau khi gộp danh tính.
 *
 * @param id khóa ổn định (email, {@code @login} GitHub, hoặc {@code alias:Tên})
 * @param displayName tên hiển thị
 * @param bot tài khoản tự động (vd. dependabot[bot]); không tính vào phần trăm của nhóm
 */
public record Member(String id, String displayName, boolean bot) {
}
