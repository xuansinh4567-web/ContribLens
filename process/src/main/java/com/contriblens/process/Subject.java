package com.contriblens.process;

/**
 * Đối tượng bị xét: một commit (mã đầy đủ), một nhánh (tên), một thành viên (mã thành viên), một pull request hoặc
 * một issue (số trên GitHub).
 */
public record Subject(Kind kind, String id) {

    public enum Kind {
        COMMIT, BRANCH, MEMBER, PULL_REQUEST, ISSUE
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

    public static Subject pull(int number) {
        return new Subject(Kind.PULL_REQUEST, String.valueOf(number));
    }

    public static Subject issue(int number) {
        return new Subject(Kind.ISSUE, String.valueOf(number));
    }
}
