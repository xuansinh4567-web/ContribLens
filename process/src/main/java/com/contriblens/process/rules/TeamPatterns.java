package com.contriblens.process.rules;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chạy regex và glob mà nhóm viết trong file quy ước. File đó nằm trong repo được kiểm tra, và một mẫu viết dở như
 * {@code (.*a){20}$} có thể chạy hàng giờ trên một dòng ngắn, nên mỗi lần so khớp có giới hạn số bước.
 */
final class TeamPatterns {

    /** Khoảng 0,1 giây. Mẫu bình thường trên commit message dài cũng chỉ cần vài nghìn bước. */
    private static final int MAX_STEPS = 20_000_000;

    private TeamPatterns() {
    }

    static boolean find(Pattern p, String text) {
        return run(p, text, Matcher::find);
    }

    static boolean matches(Pattern p, String text) {
        return run(p, text, Matcher::matches);
    }

    private static boolean run(Pattern p, String text, Predicate<Matcher> op) {
        try {
            return op.test(p.matcher(new Counted(text)));
        } catch (TooManySteps | StackOverflowError e) {
            throw new IllegalStateException("mẫu \"" + p.pattern() + "\" trong file quy ước quá nặng, không chạy xong trên \""
                    + (text.length() > 60 ? text.substring(0, 60) + "…" : text) + "\". Hãy viết lại mẫu cho đơn giản hơn.");
        }
    }

    private static final class TooManySteps extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TooManySteps() {
            super(null, null, false, false);
        }
    }

    /** Đếm số lần regex đọc một ký tự. */
    private static final class Counted implements CharSequence {
        private final String text;
        private int steps;

        Counted(String text) {
            this.text = text;
        }

        @Override
        public char charAt(int i) {
            if (++steps > MAX_STEPS) {
                throw new TooManySteps();
            }
            return text.charAt(i);
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public CharSequence subSequence(int from, int to) {
            return text.substring(from, to);
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
