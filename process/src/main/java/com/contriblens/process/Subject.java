package com.contriblens.process;

/** Đối tượng bị xét: một commit (mã đầy đủ), một nhánh (tên) hoặc một thành viên (mã thành viên). */
public record Subject(Kind kind, String id) {

    public enum Kind {
        COMMIT, BRANCH, MEMBER
    }

    public static Subject commit(String sha) {
        return new Subject(Kind.COMMIT, sha);
    }

    public static Subject branch(String name) {
        return new Subject(Kind.BRANCH, name);
    }

    public static Subject member(String id) {
        return new Subject(Kind.MEMBER, id);
    }
}
