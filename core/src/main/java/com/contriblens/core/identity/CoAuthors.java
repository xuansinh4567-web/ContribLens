package com.contriblens.core.identity;

import com.contriblens.core.git.Person;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đọc các dòng {@code Co-authored-by: Tên <email>} trong commit message (quy ước của GitHub cho pair programming). */
public final class CoAuthors {

    private static final Pattern TRAILER = Pattern.compile("(?im)^\\s*co-authored-by:\\s*(.*?)\\s*<([^<>\\s]+)>\\s*$");

    private CoAuthors() {
    }

    public static List<Person> parse(String message) {
        List<Person> result = new ArrayList<>();
        Matcher m = TRAILER.matcher(message == null ? "" : message);
        while (m.find()) {
            Person p = new Person(m.group(1), m.group(2));
            if (!result.contains(p)) {
                result.add(p);
            }
        }
        return result;
    }
}
