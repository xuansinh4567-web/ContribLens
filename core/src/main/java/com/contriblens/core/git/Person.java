package com.contriblens.core.git;

/** Tên và email đúng như ghi trong commit (chưa gộp danh tính). */
public record Person(String name, String email) {

    public Person {
        name = name == null ? "" : name.trim();
        email = email == null ? "" : email.trim();
    }

    @Override
    public String toString() {
        return name + " <" + email + ">";
    }
}
