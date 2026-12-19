package com.contriblens.core.analysis;

import com.contriblens.core.git.Person;
import com.contriblens.core.identity.Member;

import java.util.List;

/** Kết quả của một thành viên. */
public record MemberReport(Member member, List<Person> identities, Baselines baselines, Contribution contribution) {

    public String id() {
        return member.id();
    }
}
