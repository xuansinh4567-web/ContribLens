package com.contriblens.core.analysis;

import com.contriblens.core.git.Person;
import com.contriblens.core.identity.Member;

import java.util.List;

/**
 * Kết quả của một thành viên.
 *
 * @param survivingLines số dòng code có nghĩa ở HEAD mà {@code git blame -w -M -C} gán cho người này:
 *                       bỏ qua đổi khoảng trắng, code di chuyển hay chép giữa các file vẫn thuộc về người viết gốc;
 *                       chỉ tính file code đã qua bộ lọc, không tính dòng trống, dòng chỉ có dấu ngoặc hay comment
 * @param aiAssisted phần của {@code contribution} đến từ commit có dấu vết trợ lý AI
 */
public record MemberReport(Member member, List<Person> identities, Baselines baselines, Contribution contribution,
                           Contribution aiAssisted, long survivingLines) {

    public String id() {
        return member.id();
    }
}
