package com.contriblens.core.analysis;

import java.util.BitSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tách một file SQL thành câu lệnh để biết dòng nào là dữ liệu ({@code INSERT}, {@code REPLACE}, {@code COPY})
 * và dòng nào là code ({@code CREATE}, {@code ALTER}, thủ tục…).
 *
 * <p>Không phải bộ phân tích cú pháp đầy đủ: chỉ đủ để bỏ qua chuỗi, comment và thân thủ tục. Câu lệnh kết thúc
 * ở dấu {@code ;} (hoặc ký tự đặt bằng {@code DELIMITER}), ở dòng {@code GO}, hoặc khi một dòng mới bắt đầu bằng
 * từ khóa mở câu lệnh (script SQL Server thường không có dấu {@code ;}).
 *
 * <p>Trong file seed (tên hay thư mục có {@code seed}, {@code data}, {@code demo}, {@code fixture}…), mọi câu lệnh
 * trừ định nghĩa cấu trúc ({@code CREATE}, {@code ALTER}, {@code DROP}…) đều là dữ liệu, vì {@code UPDATE} hay
 * {@code DELETE} ở đó là sửa dữ liệu mẫu.
 */
final class SqlScript {

    private static final Set<String> DATA = Set.of("INSERT", "REPLACE", "COPY");

    /** Từ khóa ở đầu dòng mở một câu lệnh mới dù câu trước chưa có dấu {@code ;}. */
    private static final Set<String> STARTERS = Set.of("INSERT", "REPLACE", "COPY", "CREATE", "ALTER", "DROP",
            "TRUNCATE", "USE");

    /** Câu lệnh định nghĩa cấu trúc: luôn là code, kể cả trong file seed. */
    private static final Set<String> DEFINITIONS = Set.of("CREATE", "ALTER", "DROP", "TRUNCATE", "RENAME",
            "COMMENT", "GRANT", "REVOKE", "DELIMITER");

    private static final Pattern SEED_WORD = Pattern.compile(
            "(^|.*[^a-z])(seeds?|seeding|seeders?|data|dataset|datasets|sample|samples|demo|fixtures?|mocks?|dummy|testdata)([^a-z].*|$)");

    private static final Set<String> ROUTINES = Set.of("PROCEDURE", "FUNCTION", "TRIGGER", "EVENT", "PROC");

    private SqlScript() {
    }

    /** Loại của một dòng: code, dữ liệu, hoặc không tính (dòng trống, dòng chỉ có comment). */
    static final int CODE = 0;
    static final int DATA_LINE = 1;
    static final int SKIP = 2;

    /**
     * Kết quả tách dòng.
     *
     * @param data dòng (đếm từ 0, tách theo {@code \n}) thuộc câu lệnh dữ liệu
     * @param tokens dòng có ít nhất một phần không phải comment
     */
    record Lines(BitSet data, BitSet tokens) {
        int classOf(int line) {
            return !tokens.get(line) ? SKIP : data.get(line) ? DATA_LINE : CODE;
        }
    }

    /**
     * @param seed file seed: mọi câu lệnh không phải định nghĩa cấu trúc đều là dữ liệu
     */
    static Lines lines(String sql, boolean seed) {
        return new Scanner(sql, seed).run();
    }

    static BitSet dataLines(String sql) {
        return dataLines(sql, false);
    }

    static BitSet dataLines(String sql, boolean seed) {
        return lines(sql, seed).data();
    }

    /** File chứa dữ liệu mẫu, nhận ra theo tên file hoặc thư mục, vd. {@code V31__seed_users.sql}, {@code data.sql}. */
    static boolean seedFile(String path) {
        String[] parts = path.replace('\\', '/').toLowerCase(Locale.ROOT).split("/");
        for (int i = 0; i < parts.length; i++) {
            String part = i == parts.length - 1 && parts[i].contains(".")
                    ? parts[i].substring(0, parts[i].lastIndexOf('.')) : parts[i];
            if (SEED_WORD.matcher(part).matches()) {
                return true;
            }
        }
        return false;
    }

    private static final class Scanner {
        private final String s;
        private final boolean seed;
        private final BitSet data = new BitSet();
        private final BitSet tokens = new BitSet();
        private int i;
        private int line;
        private String delimiter = ";";

        // Câu lệnh đang đọc.
        private int startLine = -1;
        /** Dòng có ký tự có nghĩa cuối cùng của câu lệnh. */
        private int lastLine;
        private String keyword;
        private boolean routine;
        private int words;
        private int depth;
        private boolean copyFromStdin;

        Scanner(String s, boolean seed) {
            this.s = s;
            this.seed = seed;
        }

        Lines run() {
            boolean lineStart = true;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '\n') {
                    line++;
                    i++;
                    lineStart = true;
                    continue;
                }
                if (c == ' ' || c == '\t' || c == '\r') {
                    i++;
                    continue;
                }
                if (lineStart) {
                    lineStart = false;
                    if (lineBreaksStatement()) {
                        continue;
                    }
                }
                if (s.startsWith("--", i)) {
                    skipToLineEnd();
                } else if (s.startsWith("/*", i)) {
                    skipBlockComment();
                } else if (s.startsWith(delimiter, i)) {
                    tokens.set(line);
                    lastLine = line;
                    i += delimiter.length();
                    end();
                } else if (c == '\'' || c == '"' || c == '`') {
                    mark();
                    int from = line;
                    skipQuoted(c);
                    tokens.set(from, line + 1);
                    lastLine = line;
                } else if (c == '$' && dollarTag() != null) {
                    mark();
                    int from = line;
                    String tag = dollarTag();
                    int close = s.indexOf(tag, i + tag.length());
                    advanceTo(close < 0 ? s.length() : close + tag.length());
                    tokens.set(from, line + 1);
                    lastLine = line;
                } else if (Character.isLetter(c) || c == '_') {
                    int from = i;
                    while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                        i++;
                    }
                    word(s.substring(from, i).toUpperCase(Locale.ROOT));
                    tokens.set(line);
                    lastLine = line;
                } else {
                    mark();
                    if (c == '(') {
                        depth++;
                    } else if (c == ')') {
                        depth = Math.max(0, depth - 1);
                    }
                    tokens.set(line);
                    lastLine = line;
                    i++;
                }
            }
            end();
            return new Lines(data, tokens);
        }

        /** Xử lý dòng {@code GO}, {@code DELIMITER} và từ khóa mở câu lệnh ở đầu dòng; trả về true nếu đã tiêu thụ cả dòng. */
        private boolean lineBreaksStatement() {
            int eol = s.indexOf('\n', i);
            String rest = s.substring(i, eol < 0 ? s.length() : eol).strip();
            String upper = rest.toUpperCase(Locale.ROOT);
            if (upper.equals("GO") || upper.startsWith("GO ") || upper.equals("GO;")) {
                end();
                skipToLineEnd();
                return true;
            }
            if (upper.startsWith("DELIMITER ") && startLine < 0) {
                delimiter = rest.substring("DELIMITER ".length()).strip();
                if (delimiter.isEmpty()) {
                    delimiter = ";";
                }
                skipToLineEnd();
                return true;
            }
            if (startLine >= 0 && !routine && depth == 0) {
                int n = 0;
                while (n < upper.length() && Character.isLetter(upper.charAt(n))) {
                    n++;
                }
                boolean call = n < upper.length() && upper.charAt(n) == '(';
                if (STARTERS.contains(upper.substring(0, n)) && !call) {
                    end();
                }
            }
            return false;
        }

        private void word(String w) {
            if (startLine < 0) {
                startLine = line;
                keyword = w;
                words = 0;
            } else if (keyword.equals("CREATE") && words < 6 && ROUTINES.contains(w)) {
                routine = true;
            } else if (keyword.equals("COPY") && w.equals("STDIN")) {
                copyFromStdin = true;
            }
            words++;
        }

        /** Gặp một ký tự có nghĩa: mở câu lệnh nếu đang ở giữa hai câu lệnh. */
        private void mark() {
            if (startLine < 0) {
                startLine = line;
                keyword = "";
                words = 0;
            }
        }

        private void end() {
            if (startLine < 0) {
                return;
            }
            boolean isData = seed ? !DEFINITIONS.contains(keyword) : DATA.contains(keyword);
            if (isData) {
                data.set(startLine, lastLine + 1);
            }
            boolean stdin = copyFromStdin;
            startLine = -1;
            keyword = null;
            routine = false;
            depth = 0;
            copyFromStdin = false;
            if (stdin) {
                skipCopyData();
            }
        }

        /** Dữ liệu của {@code COPY … FROM stdin} nằm ở các dòng sau, đến dòng {@code \.}. */
        private void skipCopyData() {
            skipToLineEnd();
            while (i < s.length()) {
                i++;
                line++;
                int eol = s.indexOf('\n', i);
                String row = s.substring(i, eol < 0 ? s.length() : eol).strip();
                data.set(line);
                tokens.set(line);
                if (row.equals("\\.")) {
                    skipToLineEnd();
                    return;
                }
                skipToLineEnd();
            }
        }

        private String dollarTag() {
            int j = i + 1;
            while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) {
                j++;
            }
            return j < s.length() && s.charAt(j) == '$' ? s.substring(i, j + 1) : null;
        }

        private void skipQuoted(char q) {
            i++;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '\\' && q == '\'') {
                    advanceTo(i + 2);
                    continue;
                }
                if (c == q) {
                    if (i + 1 < s.length() && s.charAt(i + 1) == q) {
                        i += 2;
                        continue;
                    }
                    i++;
                    return;
                }
                if (c == '\n') {
                    line++;
                }
                i++;
            }
        }

        private void skipBlockComment() {
            int close = s.indexOf("*/", i + 2);
            advanceTo(close < 0 ? s.length() : close + 2);
        }

        private void skipToLineEnd() {
            int eol = s.indexOf('\n', i);
            i = eol < 0 ? s.length() : eol;
        }

        private void advanceTo(int to) {
            to = Math.min(to, s.length());
            for (int k = i; k < to; k++) {
                if (s.charAt(k) == '\n') {
                    line++;
                }
            }
            i = to;
        }

    }
}
