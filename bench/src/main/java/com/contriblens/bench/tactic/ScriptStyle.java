package com.contriblens.bench.tactic;

import java.util.BitSet;

/**
 * Định dạng lại JavaScript/TypeScript/JSX kiểu Prettier: gấp đôi thụt lề và đổi nháy đơn thành nháy kép, chỉ với những
 * thứ Prettier thật cũng đổi. Chuỗi có sẵn nháy kép hoặc ký tự thoát, nháy đơn nằm trong chuỗi khác, nội dung template,
 * comment, regex và dấu nháy trong chữ JSX ("Don't") được giữ nguyên, để code sau khi đổi vẫn đúng cú pháp.
 */
final class ScriptStyle {

    private final String src;
    private final StringBuilder out;
    /** Vị trí đầu dòng nằm trong phần chữ của template: thụt lề ở đó là nội dung, không được đổi. */
    private final BitSet literal = new BitSet();
    private int i;

    private ScriptStyle(String src) {
        this.src = src;
        this.out = new StringBuilder(src.length() + src.length() / 4);
    }

    static String prettier(String src) {
        ScriptStyle s = new ScriptStyle(src);
        while (s.i < src.length()) {
            s.code(false);
        }
        // Đổi nháy không làm thay đổi độ dài nên vị trí trong out và src trùng nhau.
        StringBuilder r = new StringBuilder(src.length() * 5 / 4);
        for (int at = 0; at < s.out.length(); ) {
            int end = s.out.indexOf("\n", at);
            end = end < 0 ? s.out.length() : end + 1;
            if (!s.literal.get(at)) {
                for (int k = at; k < end && s.out.charAt(k) == ' '; k++) {
                    r.append(' ');
                }
            }
            r.append(s.out, at, end);
            at = end;
        }
        return r.toString();
    }

    /** Đọc code tới hết file, hoặc tới dấu đóng của phần {@code ${…}} trong template. */
    private void code(boolean inTemplate) {
        int depth = 0;
        while (i < src.length()) {
            char c = src.charAt(i);
            if (inTemplate && c == '}' && depth == 0) {
                return;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
            if (src.startsWith("//", i) && (i == 0 || src.charAt(i - 1) != ':')) {
                copyTo(orEnd(src.indexOf('\n', i)));
            } else if (src.startsWith("/*", i)) {
                int e = src.indexOf("*/", i + 2);
                copyTo(e < 0 ? src.length() : e + 2);
            } else if (c == '`') {
                template();
            } else if (c == '/' && regexAllowed()) {
                copyTo(regexEnd());
            } else if (c == '"' || c == '\'' && !(i > 0 && Character.isLetterOrDigit(src.charAt(i - 1)))) {
                string(c);
            } else {
                copyTo(i + 1);
            }
        }
    }

    private void template() {
        copyTo(i + 1);
        while (i < src.length() && src.charAt(i) != '`') {
            if (src.charAt(i) == '\\') {
                copyTo(Math.min(src.length(), i + 2));
            } else if (src.startsWith("${", i)) {
                copyTo(i + 2);
                code(true);
            } else {
                boolean newline = src.charAt(i) == '\n';
                copyTo(i + 1);
                if (newline) {
                    literal.set(i);
                }
            }
        }
        copyTo(Math.min(src.length(), i + 1));
    }

    private void string(char quote) {
        int e = i + 1;
        boolean plain = true;
        while (e < src.length() && src.charAt(e) != quote && src.charAt(e) != '\n') {
            if (src.charAt(e) == '\\') {
                plain = false;
                e++;
            } else if (src.charAt(e) == '"') {
                plain = false;
            }
            e++;
        }
        if (e >= src.length() || src.charAt(e) != quote) {
            copyTo(i + 1); // dấu nháy lẻ trong chữ JSX
        } else if (quote == '\'' && plain) {
            out.append('"').append(src, i + 1, e).append('"');
            i = e + 1;
        } else {
            copyTo(e + 1);
        }
    }

    /** Dấu {@code /} mở đầu một regex (đứng sau toán tử hoặc dấu mở), không phải phép chia hay thẻ đóng JSX. */
    private boolean regexAllowed() {
        int k = i - 1;
        while (k >= 0 && src.charAt(k) == ' ') {
            k--;
        }
        return k >= 0 && "(,=:[!&|?;".indexOf(src.charAt(k)) >= 0 && regexEnd() > i + 1;
    }

    private int regexEnd() {
        boolean set = false;
        for (int e = i + 1; e < src.length() && src.charAt(e) != '\n'; e++) {
            char c = src.charAt(e);
            if (c == '\\') {
                e++;
            } else if (c == '[') {
                set = true;
            } else if (c == ']') {
                set = false;
            } else if (c == '/' && !set) {
                return e + 1;
            }
        }
        return i + 1;
    }

    private void copyTo(int end) {
        out.append(src, i, end);
        i = end;
    }

    private int orEnd(int at) {
        return at < 0 ? src.length() : at;
    }
}
