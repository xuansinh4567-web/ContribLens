package com.contriblens.spike;

import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;
import org.refactoringminer.api.Refactoring;
import org.refactoringminer.api.RefactoringHandler;
import org.refactoringminer.rm1.GitHistoryRefactoringMinerImpl;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thử kỹ thuật: áp từng "chiêu" lên một file Java thật rồi so ba cách đo:
 * số dòng thay đổi, số đơn vị thay đổi (GumTree), và refactoring mà RefactoringMiner nhận ra.
 *
 * <pre>
 * java ... SyntheticCases &lt;file.java&gt; &lt;đường-dẫn-trong-repo&gt;
 * </pre>
 *
 * Các chiêu viết riêng cho file StepValidator.java của AutoTestFlow (dựa vào tên hàm có trong file).
 */
public final class SyntheticCases {

    public static void main(String[] args) throws Exception {
        String original = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8).replace("\r\n", "\n");
        String repoPath = args[1];

        Map<String, UnaryOperator<String>> cases = new LinkedHashMap<>();
        cases.put("1. Định dạng lại (tab, dòng trống, khoảng trắng cuối dòng)", SyntheticCases::reformat);
        cases.put("2. Thêm comment // trước mỗi hàm", s -> beforeMethods(s, "// Ghi chú cho hàm bên dưới"));
        cases.put("3. Thêm Javadoc trước mỗi hàm", s -> beforeMethods(s, "/** Mô tả hàm bên dưới. */"));
        cases.put("4. Đổi tên hàm isBlank -> isEmptyOrSpaces", s -> s.replaceAll("\\bisBlank\\b", "isEmptyOrSpaces"));
        cases.put("5. Đổi tên hằng HTTP_URL -> WEB_URL", s -> s.replaceAll("\\bHTTP_URL\\b", "WEB_URL"));
        cases.put("6. Di chuyển hàm isBlank lên đầu class", SyntheticCases::moveIsBlankUp);
        cases.put("7. Nhân bản hàm resolveUrl thành resolveUrlCopy", SyntheticCases::duplicateResolveUrl);
        cases.put("8. Thêm field + getter + setter", SyntheticCases::addGetterSetter);
        cases.put("9. Thêm code chết if (false) {...}", SyntheticCases::addDeadCode);
        cases.put("10. Logic thật: thêm một quy tắc kiểm tra", SyntheticCases::addRealRule);

        UnitCounter counter = new UnitCounter();
        GitHistoryRefactoringMinerImpl miner = new GitHistoryRefactoringMinerImpl();
        System.out.println("| Chiêu | Dòng đổi | Đơn vị (câu lệnh + khai báo) | Import / Javadoc / Move | RefactoringMiner |");
        System.out.println("|---|---|---|---|---|");
        for (var c : cases.entrySet()) {
            String changed = c.getValue().apply(original);
            if (changed.equals(original)) {
                throw new IllegalStateException("Chiêu không làm đổi file: " + c.getKey());
            }
            UnitCounter.Result r = counter.diff(original, changed);
            List<String> refactorings = new ArrayList<>();
            miner.detectAtFileContents(Map.of(repoPath, original), Map.of(repoPath, changed), new RefactoringHandler() {
                @Override
                public void handle(String commitId, List<Refactoring> list) {
                    list.forEach(x -> refactorings.add(x.getName()));
                }
            });
            System.out.printf("| %s | %d | %d (%d + %d) | %d / %d / %d | %s |%n", c.getKey(), changedLines(original, changed),
                    r.units(), r.statements(), r.declarations(), r.imports(), r.javadoc(), r.moves(),
                    refactorings.isEmpty() ? "—" : String.join(", ", refactorings));
        }
    }

    static int changedLines(String a, String b) {
        RawText ra = new RawText(a.getBytes(StandardCharsets.UTF_8));
        RawText rb = new RawText(b.getBytes(StandardCharsets.UTF_8));
        int n = 0;
        for (Edit e : DiffAlgorithm.getAlgorithm(DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                .diff(RawTextComparator.DEFAULT, ra, rb)) {
            n += e.getLengthA() + e.getLengthB();
        }
        return n;
    }

    private static final Pattern METHOD_LINE = Pattern.compile("(?m)^(\\s*)((public|private|protected)[^=;\\n]*\\([^;\\n]*\\)\\s*\\{)$");

    static String reformat(String s) {
        StringBuilder out = new StringBuilder();
        for (String line : s.split("\n", -1)) {
            int spaces = 0;
            while (spaces < line.length() && line.charAt(spaces) == ' ') spaces++;
            String body = line.substring(spaces);
            out.append("\t".repeat(spaces / 4)).append(" ".repeat(spaces % 4)).append(body);
            if (!body.isEmpty()) out.append("  ");
            out.append('\n');
            if (body.endsWith("{")) out.append('\n');
        }
        return out.toString();
    }

    static String beforeMethods(String s, String text) {
        return METHOD_LINE.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + text + "\n" + m.group(1) + m.group(2)));
    }

    /** Lấy khối hàm bắt đầu ở dòng chứa {@code signature}, tới dấu } đóng ở cùng mức thụt lề. */
    static int[] methodBlock(String s, String signature) {
        int start = s.lastIndexOf('\n', s.indexOf(signature)) + 1;
        int end = s.indexOf("\n    }\n", start) + "\n    }\n".length();
        return new int[]{start, end};
    }

    static String moveIsBlankUp(String s) {
        int[] b = methodBlock(s, "private static boolean isBlank(");
        String block = s.substring(b[0], b[1]);
        String without = s.substring(0, b[0]) + s.substring(b[1]);
        int at = without.indexOf("    public static boolean isAllowedUrl(");
        return without.substring(0, at) + block + "\n" + without.substring(at);
    }

    static String duplicateResolveUrl(String s) {
        int[] b = methodBlock(s, "public static String resolveUrl(");
        String copy = s.substring(b[0], b[1]).replace("resolveUrl(", "resolveUrlCopy(");
        return s.substring(0, b[1]) + "\n" + copy + s.substring(b[1]);
    }

    static String addGetterSetter(String s) {
        int at = s.lastIndexOf("\n}");
        return s.substring(0, at) + """

                    private String note;

                    public String getNote() {
                        return note;
                    }

                    public void setNote(String note) {
                        this.note = note;
                    }
                """.stripTrailing() + s.substring(at);
    }

    static String addDeadCode(String s) {
        String sig = "public void validate(int order, TestStepRequest s, String baseUrl) {";
        int at = s.indexOf('\n', s.indexOf(sig)) + 1;
        return s.substring(0, at) + """
                        if (false) {
                            int unused = order * 2;
                            System.out.println("debug " + unused);
                        }
                """ + s.substring(at);
    }

    static String addRealRule(String s) {
        String sig = "public void validate(int order, TestStepRequest s, String baseUrl) {";
        int at = s.indexOf('\n', s.indexOf(sig)) + 1;
        return s.substring(0, at) + """
                        if (s.getValue() != null && s.getValue().length() > 2000) {
                            throw new IllegalArgumentException("Step " + order + ": value is too long");
                        }
                """ + s.substring(at);
    }
}
