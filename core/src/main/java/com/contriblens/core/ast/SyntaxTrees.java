package com.contriblens.core.ast;

import com.github.gumtreediff.tree.Tree;
import com.github.gumtreediff.tree.TreeContext;
import com.github.gumtreediff.tree.TypeSet;
import org.treesitter.TSInputEncoding;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TSTreeCursor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Dựng cây GumTree từ cây cú pháp của tree-sitter, kèm chuẩn hóa để đổi định dạng không làm đổi cây:
 * <ul>
 *   <li>bỏ token không tên (dấu câu, dấu nháy, {@code ;}, dấu phẩy cuối), chỉ giữ toán tử trong biểu thức
 *       và vài từ khóa đổi nghĩa ({@code async}, {@code static}, {@code get}, {@code set}, {@code *});</li>
 *   <li>bỏ cặp ngoặc bao quanh biểu thức ({@code return (<div/>)} giống {@code return <div/>});</li>
 *   <li>tham số đơn của arrow function luôn nằm trong {@code formal_parameters} ({@code x => x} giống {@code (x) => x});</li>
 *   <li>bỏ comment thường; mỗi comment {@code /** … *}{@code /} thành một nút lá {@code jsdoc} mang nội dung đã gom khoảng trắng;</li>
 *   <li>nhãn của nút lá được gom khoảng trắng; text JSX chỉ có khoảng trắng bị bỏ.</li>
 * </ul>
 * Nút không chạm vùng đổi ({@link Changes}) được gộp thành một nút lá cùng loại, nhãn là dấu vân tay của chữ
 * (đã bỏ khoảng trắng), vì phiên bản kia có đúng đoạn chữ đó. Vị trí của nút là byte offset trong bản UTF-8.
 */
final class SyntaxTrees {

    static final String JSDOC = "jsdoc";
    static final String OPERATOR = "operator";
    static final String MODIFIER = "modifier";
    /** Tiền tố nhãn của nút đã gộp. */
    static final String FOLDED = "≡";

    private static final Set<String> OPERATOR_PARENTS = Set.of(
            "binary_expression", "unary_expression", "update_expression", "augmented_assignment_expression");
    private static final Pattern OPERATOR_TOKEN = Pattern.compile(
            "[!~+\\-*/%<>=&|^?]+|typeof|instanceof|in|void|delete|keyof");
    private static final Set<String> MODIFIERS = Set.of("async", "static", "get", "set", "*");
    private static final Set<String> MODIFIER_PARENTS = Set.of(
            "function_declaration", "generator_function_declaration", "function_expression", "function",
            "generator_function", "arrow_function", "method_definition", "field_definition", "public_field_definition");
    private static final Pattern ALNUM = Pattern.compile("[\\p{L}\\p{N}_$]");

    /** Gộp nút ngắn hơn thế này không đáng: dựng thẳng rẻ hơn, và giữ được chi tiết (vd. thuộc tính JSX). */
    private static final int MIN_FOLD_BYTES = 120;

    /** Cây có lỗi cú pháp: không so sánh theo cây được. */
    static final class SyntaxError extends Exception {
        SyntaxError(String message) {
            super(message);
        }
    }

    private SyntaxTrees() {
    }

    /**
     * Một mức của phép duyệt.
     *
     * @param passThrough mức của cặp ngoặc đã bỏ: các con gắn thẳng vào nút ngoài, không ghi nhãn
     * @param pos         byte cuối của nút con gần nhất (để tìm phần chữ nằm ngoài các con)
     * @param own         phần chữ nằm ngoài các con (vd. con số của integer_value trong CSS, đứng trước nút con unit)
     * @param namedChild  đã gặp nút con có tên chưa; nếu không thì nút là lá và lấy chữ của nó làm nhãn
     */
    private record Frame(Tree tree, String type, boolean passThrough, int[] pos, StringBuilder own, boolean[] namedChild) {
        Frame(Tree tree, String type, boolean passThrough, int start) {
            this(tree, type, passThrough, new int[]{start}, new StringBuilder(), new boolean[1]);
        }
    }

    static Tree parse(SyntaxLanguage language, String source) throws SyntaxError {
        return parse(language, source.getBytes(StandardCharsets.UTF_8), Changes.everything());
    }

    static Tree parse(SyntaxLanguage language, byte[] utf8, Changes changes) throws SyntaxError {
        SyntaxLanguage.Grammar grammar = language.grammar();
        try (TSParser parser = new TSParser()) {
            parser.setLanguage(grammar.language());
            // Đưa đúng các byte UTF-8 vào parser để offset của nút khớp với mảng utf8.
            TSTree tsTree = parser.parse(new byte[64 * 1024], null, (buf, offset, point) -> {
                if (offset >= utf8.length) {
                    return 0;
                }
                int n = Math.min(buf.length, utf8.length - offset);
                System.arraycopy(utf8, offset, buf, 0, n);
                return n;
            }, TSInputEncoding.TSInputEncodingUTF8);
            if (tsTree == null) {
                throw new SyntaxError("tree-sitter không trả về cây");
            }
            try (tsTree) {
                TSNode rootNode = tsTree.getRootNode();
                if (rootNode.hasError()) {
                    throw new SyntaxError("có lỗi cú pháp");
                }
                return convert(rootNode, grammar, utf8, changes);
            }
        }
    }

    /**
     * Duyệt bằng cursor: lấy con theo chỉ số trong tree-sitter tốn O(số con), nên duyệt theo chỉ số
     * sẽ thành O(n²) với object hay file có hàng nghìn phần tử.
     */
    private static Tree convert(TSNode rootNode, SyntaxLanguage.Grammar g, byte[] utf8, Changes changes) {
        TreeContext ctx = new TreeContext();
        String rootType = g.names()[NodeAccess.symbol(rootNode)];
        Tree root = ctx.createTree(type(rootType), Tree.NO_LABEL);
        root.setPos(0);
        root.setLength(utf8.length);
        ctx.setRoot(root);
        try (TSTreeCursor cursor = new TSTreeCursor(rootNode)) {
            if (!cursor.gotoFirstChild()) {
                return root;
            }
            Deque<Frame> stack = new ArrayDeque<>();
            stack.push(new Frame(root, rootType, false, 0));
            while (true) {
                TSNode node = cursor.currentNode();
                Frame frame = stack.peek();
                int start = NodeAccess.start(node);
                int end = NodeAccess.end(node);
                gap(frame, utf8, start);
                frame.pos()[0] = Math.max(frame.pos()[0], end);
                int symbol = NodeAccess.symbol(node);
                Frame child = visit(ctx, g.names()[symbol], g.named()[symbol], frame, cursor, utf8, start, end, changes);
                if (child != null && cursor.gotoFirstChild()) {
                    stack.push(child);
                    continue;
                }
                if (child != null) {
                    finish(child, utf8); // nút có tên mà không có con nào
                }
                while (!cursor.gotoNextSibling()) {
                    finish(stack.pop(), utf8);
                    if (stack.isEmpty() || !cursor.gotoParent()) {
                        return root;
                    }
                }
            }
        }
    }

    /** Chuyển một nút; trả về mức mới nếu cần duyệt các con của nó, {@code null} nếu không. */
    private static Frame visit(TreeContext ctx, String type, boolean named, Frame frame, TSTreeCursor cursor,
                               byte[] utf8, int start, int end, Changes changes) {
        Tree parent = frame.tree();
        if (!named) {
            if (OPERATOR_PARENTS.contains(frame.type())) {
                String text = text(utf8, start, end);
                if (OPERATOR_TOKEN.matcher(text).matches()) {
                    add(ctx, parent, OPERATOR, text, start, end);
                }
            } else if (MODIFIER_PARENTS.contains(frame.type()) && MODIFIERS.contains(type)) {
                add(ctx, parent, MODIFIER, type, start, end);
            }
            return null;
        }
        frame.namedChild()[0] = true;
        if (type.equals("comment")) {
            String text = text(utf8, start, end);
            if (text.startsWith("/**")) {
                add(ctx, parent, JSDOC, docText(text), start, end);
            }
            return null;
        }
        if (type.equals("jsx_text")) {
            String text = collapse(text(utf8, start, end));
            if (!text.isEmpty()) {
                add(ctx, parent, type, text, start, end);
            }
            return null;
        }
        if (type.equals("parenthesized_expression")) {
            return new Frame(parent, frame.type(), true, start);
        }
        if (frame.type().equals("arrow_function") && "parameter".equals(cursor.currentFieldName())) {
            // x => … và (x) => … là một: đưa tham số đơn vào formal_parameters.
            parent = add(ctx, parent, "formal_parameters", Tree.NO_LABEL, start, end);
        }
        if (end - start >= MIN_FOLD_BYTES && !changes.touches(start, end)) {
            add(ctx, parent, type, FOLDED + fingerprint(utf8, start, end), start, end);
            return null;
        }
        return new Frame(add(ctx, parent, type, Tree.NO_LABEL, start, end), type, false, start);
    }

    /** Ghi nhận phần chữ từ cuối nút con trước tới {@code upTo} nếu nó không chỉ là khoảng trắng. */
    private static void gap(Frame frame, byte[] utf8, int upTo) {
        int pos = frame.pos()[0];
        if (upTo > pos && !frame.passThrough()) {
            String g = text(utf8, pos, upTo);
            if (!g.isBlank()) {
                frame.own().append(frame.own().isEmpty() ? "" : " ").append(g.strip());
            }
        }
    }

    private static void finish(Frame frame, byte[] utf8) {
        if (frame.passThrough()) {
            return;
        }
        Tree t = frame.tree();
        if (!frame.namedChild()[0]) {
            // Nút lá: nhãn là chữ của nó (kể cả token không tên như dấu nháy của chuỗi rỗng).
            t.setChildren(new ArrayList<>());
            t.setLabel(leafLabel(t.getType().name, text(utf8, t.getPos(), t.getEndPos())));
            return;
        }
        gap(frame, utf8, t.getEndPos());
        if (!frame.own().isEmpty()) {
            t.setLabel(collapse(frame.own().toString()));
        }
    }

    /** Nhãn của nút lá: gom khoảng trắng; bỏ dấu chấm phẩy cuối; chuỗi rỗng không mang dấu nháy. */
    static String leafLabel(String type, String text) {
        String s = collapse(text);
        if (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).strip();
        }
        if ((type.equals("string") || type.equals("template_string")) && s.length() == 2) {
            return "";
        }
        if (!ALNUM.matcher(s).find()) {
            s = s.replaceAll("\\s+", ""); // chỉ có dấu câu: {} và { } là một
        }
        return s;
    }

    private static Tree add(TreeContext ctx, Tree parent, String type, String label, int start, int end) {
        Tree t = ctx.createTree(type(type), label);
        t.setPos(start);
        t.setLength(end - start);
        parent.addChild(t);
        return t;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, com.github.gumtreediff.tree.Type> TYPES =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Như {@link TypeSet#type}, nhưng không khóa: hàm đó có {@code synchronized} và được gọi cho mọi nút, nên các luồng
     * dựng cây song song sẽ phải chờ nhau.
     */
    private static com.github.gumtreediff.tree.Type type(String name) {
        com.github.gumtreediff.tree.Type t = TYPES.get(name);
        if (t == null) {
            t = TypeSet.type(name);
            TYPES.putIfAbsent(name, t);
        }
        return t;
    }

    private static String text(byte[] utf8, int start, int end) {
        int s = Math.max(0, Math.min(utf8.length, start));
        int e = Math.max(s, Math.min(utf8.length, end));
        return new String(utf8, s, e - s, StandardCharsets.UTF_8);
    }

    /**
     * Thay mỗi dấu {@code &} trần (không phải {@code &&}, {@code &=} hay thực thể HTML như {@code &amp;}) bằng
     * {@code +}, giữ nguyên độ dài. Babel và React chấp nhận {@code &} trần trong text và thuộc tính JSX
     * ("Sân 2 & 3", "?q=80&w=1470") nhưng grammar tree-sitter coi đó là lỗi cú pháp.
     */
    static byte[] withoutBareAmpersands(byte[] utf8) {
        byte[] out = utf8.clone();
        for (int i = 0; i < out.length; i++) {
            if (out[i] != '&') {
                continue;
            }
            boolean pair = (i > 0 && utf8[i - 1] == '&') || (i + 1 < out.length && (utf8[i + 1] == '&' || utf8[i + 1] == '='));
            if (!pair && !entityAt(utf8, i)) {
                out[i] = '+';
            }
        }
        return out;
    }

    private static boolean entityAt(byte[] s, int amp) {
        int i = amp + 1;
        int limit = Math.min(s.length, amp + 34);
        if (i < limit && s[i] == '#') {
            i++;
            if (i < limit && (s[i] == 'x' || s[i] == 'X')) {
                i++;
            }
        }
        int startName = i;
        while (i < limit && Character.isLetterOrDigit(s[i])) {
            i++;
        }
        return i > startName && i < limit && s[i] == ';';
    }

    /** FNV-1a 64 bit trên các byte không phải khoảng trắng. */
    private static String fingerprint(byte[] utf8, int start, int end) {
        long h = 0xcbf29ce484222325L;
        for (int i = Math.max(0, start); i < Math.min(end, utf8.length); i++) {
            byte b = utf8[i];
            if (b != ' ' && b != '\t' && b != '\n' && b != '\r' && b != '\f') {
                h ^= b & 0xff;
                h *= 0x100000001b3L;
            }
        }
        return Long.toHexString(h);
    }

    static String collapse(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }

    private static String docText(String raw) {
        return raw.replaceFirst("^/\\*\\*", "").replaceFirst("\\*/$", "")
                .replaceAll("(?m)^\\s*\\*", " ").replaceAll("\\s+", " ").strip();
    }
}
