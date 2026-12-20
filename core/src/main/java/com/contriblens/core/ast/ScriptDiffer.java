package com.contriblens.core.ast;

import com.github.gumtreediff.actions.EditScript;
import com.github.gumtreediff.actions.SimplifiedChawatheScriptGenerator;
import com.github.gumtreediff.actions.model.Action;
import com.github.gumtreediff.actions.model.Delete;
import com.github.gumtreediff.actions.model.Insert;
import com.github.gumtreediff.actions.model.Move;
import com.github.gumtreediff.actions.model.TreeDelete;
import com.github.gumtreediff.actions.model.TreeInsert;
import com.github.gumtreediff.actions.model.Update;
import com.github.gumtreediff.matchers.ConfigurationOptions;
import com.github.gumtreediff.matchers.GumtreeProperties;
import com.github.gumtreediff.matchers.MappingStore;
import com.github.gumtreediff.matchers.Matcher;
import com.github.gumtreediff.matchers.Matchers;
import com.github.gumtreediff.tree.Tree;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * So hai phiên bản của một file JavaScript, TypeScript (kể cả JSX) hoặc CSS theo cây cú pháp, rồi quy về
 * đơn vị thay đổi giống {@link JavaDiffer}: mỗi câu lệnh, khai báo, phần tử JSX, thuộc tính giao diện hay
 * khai báo CSS bị thêm, xóa hoặc sửa được tính một lần. Đổi định dạng (Prettier, dấu nháy, dấu chấm phẩy,
 * xuống dòng) không làm đổi cây nên không sinh đơn vị nào.
 */
public final class ScriptDiffer {

    static final Set<String> STATEMENTS = Set.of(
            "expression_statement", "if_statement", "for_statement", "for_in_statement", "while_statement",
            "do_statement", "return_statement", "throw_statement", "try_statement", "catch_clause",
            "finally_clause", "switch_statement", "switch_case", "switch_default", "break_statement",
            "continue_statement", "labeled_statement", "debugger_statement", "lexical_declaration",
            "variable_declaration");

    static final Set<String> DECLARATIONS = Set.of(
            "function_declaration", "generator_function_declaration", "class_declaration",
            "abstract_class_declaration", "method_definition", "field_definition", "public_field_definition",
            "interface_declaration", "type_alias_declaration", "enum_declaration", "internal_module", "module",
            "function_signature", "method_signature", "abstract_method_signature", "property_signature",
            "ambient_declaration");

    static final Set<String> MARKUP = Set.of("jsx_element", "jsx_self_closing_element");

    /** Thuộc tính JSX chỉ quyết định giao diện. */
    static final Set<String> STYLE_ATTRIBUTES = Set.of(
            "className", "class", "style", "sx", "css", "tw", "classes", "classNames");

    static final Set<String> CSS_RULES = Set.of(
            "rule_set", "declaration", "media_statement", "keyframes_statement", "keyframe_block",
            "supports_statement", "at_rule", "charset_statement", "namespace_statement", "scope_statement");

    static final Set<String> FUNCTIONS = Set.of(
            "function_declaration", "generator_function_declaration", "method_definition", "function_expression",
            "function", "generator_function", "arrow_function");

    /** Giá trị hằng: object hay mảng chỉ gồm những thứ này là dữ liệu, không phải logic. */
    private static final Set<String> CONSTANTS = Set.of(
            "string", "string_fragment", "escape_sequence", "number", "true", "false", "null", "undefined",
            "object", "array", "pair", "property_identifier", "shorthand_property_identifier", "template_string",
            "unary_expression", "operator", "regex", "regex_pattern", "regex_flags");

    private record Touch(Tree anchor, boolean inDst) {
    }

    /**
     * @param testFile file nằm trong mã test (hiện chưa dùng để hạ loại, để dành cho hàm test không có expect)
     */
    public FileDiff diff(SyntaxLanguage language, String before, String after, boolean testFile) {
        return diff(language, before, after, testFile, true);
    }

    /**
     * @param fold gộp các nút không chạm vùng đổi (mặc định); {@code false} dựng cây đầy đủ, chỉ dùng để kiểm tra
     */
    FileDiff diff(SyntaxLanguage language, String before, String after, boolean testFile, boolean fold) {
        Tree src;
        Tree dst;
        try {
            byte[] a = before.getBytes(StandardCharsets.UTF_8);
            byte[] b = after.getBytes(StandardCharsets.UTF_8);
            Changes[] changes = fold ? Changes.between(a, b) : new Changes[]{Changes.everything(), Changes.everything()};
            try {
                src = SyntaxTrees.parse(language, a, changes[0]);
                dst = SyntaxTrees.parse(language, b, changes[1]);
            } catch (SyntaxTrees.SyntaxError e) {
                if (language == SyntaxLanguage.CSS) {
                    throw e;
                }
                // Thử lại với dấu & trần đã được thay ở cả hai bản, để nhãn hai bên vẫn so được với nhau.
                src = SyntaxTrees.parse(language, SyntaxTrees.withoutBareAmpersands(a), changes[0]);
                dst = SyntaxTrees.parse(language, SyntaxTrees.withoutBareAmpersands(b), changes[1]);
            }
        } catch (SyntaxTrees.SyntaxError | RuntimeException | StackOverflowError e) {
            return new FileDiff(List.of(), 0, true, List.of(), List.of());
        }
        MappingStore mappings = matcher().match(src, dst);
        EditScript script = new SimplifiedChawatheScriptGenerator().computeActions(mappings);

        boolean css = language == SyntaxLanguage.CSS;
        Map<Tree, Touch> touched = new LinkedHashMap<>();
        Set<Tree> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int moves = 0;
        for (Action action : script) {
            Tree node = action.getNode();
            if (action instanceof Move) {
                moves++;
            } else if (action instanceof TreeInsert || action instanceof TreeDelete) {
                boolean inDst = action instanceof TreeInsert;
                boolean found = false;
                for (Tree t : node.preOrder()) {
                    if (isAnchor(t, css)) {
                        add(touched, seen, t, inDst, mappings);
                        found = true;
                    }
                }
                if (!found) {
                    addAnchorOf(touched, seen, node, inDst, mappings, css);
                }
            } else if (action instanceof Update || action instanceof Insert || action instanceof Delete) {
                addAnchorOf(touched, seen, node, action instanceof Insert, mappings, css);
            }
        }

        List<ChangeUnit> units = new ArrayList<>();
        for (Touch t : touched.values()) {
            units.add(new ChangeUnit(kindOf(t.anchor(), css), t.anchor().getType().name, owner(t.anchor()), !t.inDst()));
        }
        return new FileDiff(units, moves, false, functions(dst, mappings::isDstMapped), functions(src, mappings::isSrcMapped));
    }

    /**
     * GumTree "simple", nhưng không đưa nút lá vào bước ghép từ trên xuống ({@code st_minprio = 2}). Trang JSX có
     * hàng trăm nút lá giống hệt nhau ({@code className}, {@code div}); xếp hạng các cách ghép chúng là phần tốn
     * thời gian nhất. Nút lá vẫn được ghép ở bước từ dưới lên. Trên lịch sử SWP391: nhanh hơn 1/3, ca chậm nhất
     * từ 2,8 s xuống 0,44 s, tổng điểm lệch 1,3%.
     */
    private static Matcher matcher() {
        Matcher m = Matchers.getInstance().getMatcher("gumtree-simple");
        GumtreeProperties properties = new GumtreeProperties();
        properties.tryConfigure(ConfigurationOptions.st_minprio, 2);
        m.configure(properties);
        return m;
    }

    static Tree parse(SyntaxLanguage language, String source) throws SyntaxTrees.SyntaxError {
        return SyntaxTrees.parse(language, source);
    }

    static boolean isAnchor(Tree t, boolean css) {
        String type = t.getType().name;
        if (css) {
            return CSS_RULES.contains(type) || type.equals("import_statement");
        }
        return switch (type) {
            case "import_statement", SyntaxTrees.JSDOC -> true;
            case "export_statement" -> !exportsDeclaration(t);
            case "jsx_attribute" -> isStyleAttribute(t);
            case "pair" -> !insideFunction(t);
            default -> STATEMENTS.contains(type) || DECLARATIONS.contains(type) || MARKUP.contains(type);
        };
    }

    /** {@code export function f…}, {@code export const x…}: phần khai báo bên trong mới là đơn vị. */
    private static boolean exportsDeclaration(Tree export) {
        for (Tree c : export.getChildren()) {
            String type = c.getType().name;
            if (DECLARATIONS.contains(type) || STATEMENTS.contains(type) || FUNCTIONS.contains(type)
                    || type.equals("class")) {
                return true;
            }
        }
        return false;
    }

    static boolean isStyleAttribute(Tree attribute) {
        if (attribute.getChildren().isEmpty()) {
            return false;
        }
        Tree name = attribute.getChild(0);
        return name.getType().name.equals("property_identifier") && STYLE_ATTRIBUTES.contains(name.getLabel());
    }

    private static boolean insideFunction(Tree t) {
        for (Tree p = t.getParent(); p != null; p = p.getParent()) {
            if (FUNCTIONS.contains(p.getType().name)) {
                return true;
            }
        }
        return false;
    }

    private static void addAnchorOf(Map<Tree, Touch> touched, Set<Tree> seen, Tree node, boolean inDst,
                                    MappingStore m, boolean css) {
        for (Tree t = node; t != null; t = t.getParent()) {
            if (isAnchor(t, css)) {
                add(touched, seen, t, inDst, m);
                return;
            }
        }
    }

    /** Nút bên cũ đã ghép được với bên mới thì quy về bên mới, để một đơn vị bị sửa chỉ được đếm một lần. */
    private static void add(Map<Tree, Touch> touched, Set<Tree> seen, Tree t, boolean inDst, MappingStore m) {
        Tree key = !inDst && m.isSrcMapped(t) ? m.getDstForSrc(t) : t;
        if (seen.add(key)) {
            touched.put(key, new Touch(key, inDst || key != t));
        }
    }

    static UnitKind kindOf(Tree anchor, boolean css) {
        String type = anchor.getType().name;
        if (type.equals("import_statement") || type.equals("export_statement")) {
            return UnitKind.IMPORT;
        }
        if (css) {
            return UnitKind.STYLE;
        }
        if (type.equals(SyntaxTrees.JSDOC)) {
            return UnitKind.JAVADOC;
        }
        if (type.equals("jsx_attribute")) {
            return UnitKind.STYLE;
        }
        if (MARKUP.contains(type)) {
            return UnitKind.MARKUP;
        }
        if (type.equals("pair")) {
            Tree value = anchor.getChildren().size() > 1 ? anchor.getChild(anchor.getChildren().size() - 1) : null;
            if (value == null || isConstant(value)) {
                return UnitKind.DATA;
            }
            if (MARKUP.contains(value.getType().name)) {
                return UnitKind.MARKUP;
            }
            return UnitKind.STRUCTURE;
        }
        if (DECLARATIONS.contains(type)) {
            return UnitKind.STRUCTURE;
        }
        if ((type.equals("lexical_declaration") || type.equals("variable_declaration")) && !insideFunction(anchor)) {
            return UnitKind.STRUCTURE;
        }
        return UnitKind.LOGIC;
    }

    /** Giá trị chỉ gồm hằng (chuỗi, số, object và mảng của hằng). */
    static boolean isConstant(Tree value) {
        for (Tree t : value.preOrder()) {
            if (!CONSTANTS.contains(t.getType().name)) {
                return false;
            }
        }
        return true;
    }

    /** Tên của hàm, class, method hoặc biến giữ hàm; {@code null} nếu nút không đặt tên cho phạm vi nào. */
    static String nameOf(Tree t) {
        String type = t.getType().name;
        switch (type) {
            case "function_declaration", "generator_function_declaration", "class_declaration",
                 "abstract_class_declaration", "interface_declaration", "type_alias_declaration",
                 "enum_declaration", "method_definition" -> {
                for (Tree c : t.getChildren()) {
                    String ct = c.getType().name;
                    if (ct.equals("identifier") || ct.equals("type_identifier") || ct.equals("property_identifier")
                            || ct.equals("private_property_identifier")) {
                        return c.getLabel();
                    }
                }
                return null;
            }
            case "arrow_function", "function_expression", "function", "generator_function" -> {
                Tree p = t.getParent();
                if (p == null || p.getChildren().isEmpty()) {
                    return null;
                }
                Tree first = p.getChild(0);
                String pt = p.getType().name;
                if (pt.equals("variable_declarator") || pt.equals("pair") || pt.equals("public_field_definition")
                        || pt.equals("field_definition") || pt.equals("assignment_expression")) {
                    return first == t ? null : labelOf(first);
                }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    private static String labelOf(Tree t) {
        if (!t.getLabel().isEmpty()) {
            return t.getLabel();
        }
        for (Tree c : t.preOrder()) {
            if (!c.getLabel().isEmpty()) {
                return c.getLabel();
            }
        }
        return null;
    }

    /** {@code Component.handleSubmit}, {@code Class.method}, hoặc chuỗi rỗng nếu nằm ngoài mọi hàm và class. */
    static String owner(Tree t) {
        List<String> names = new ArrayList<>();
        for (Tree p = t; p != null; p = p.getParent()) {
            String n = nameOf(p);
            if (n != null) {
                names.add(0, n);
            }
        }
        return String.join(".", names);
    }

    /** Hàm có tên ở một phía mà không ghép được với phía kia: hàm mới thêm hoặc bị xóa. */
    private static List<MethodBody> functions(Tree root, Predicate<Tree> mapped) {
        List<MethodBody> result = new ArrayList<>();
        for (Tree t : root.preOrder()) {
            if (FUNCTIONS.contains(t.getType().name) && nameOf(t) != null && !mapped.test(t)) {
                result.add(new MethodBody(owner(t), hash(t), countStatements(t)));
            }
        }
        return result;
    }

    private static int countStatements(Tree fn) {
        int n = 0;
        for (Tree t : fn.preOrder()) {
            String type = t.getType().name;
            n += STATEMENTS.contains(type) || MARKUP.contains(type) ? 1 : 0;
        }
        return n;
    }

    /**
     * Dấu vân tay của tham số và thân hàm: không gồm tên hàm, không phụ thuộc định dạng, comment thường
     * hay tên tham số và biến cục bộ.
     */
    static long hash(Tree fn) {
        Set<String> locals = new HashSet<>();
        for (Tree t : fn.preOrder()) {
            String type = t.getType().name;
            if (type.equals("shorthand_property_identifier_pattern")) {
                locals.add(t.getLabel());
            } else if (type.equals("identifier") && t.getParent() != null) {
                String pt = t.getParent().getType().name;
                boolean first = t.getParent().getChild(0) == t;
                if ((first && (pt.equals("variable_declarator") || pt.equals("for_in_statement")
                        || pt.equals("catch_clause")))
                        || pt.equals("formal_parameters") || pt.equals("array_pattern")
                        || pt.equals("required_parameter") || pt.equals("optional_parameter")) {
                    locals.add(t.getLabel());
                }
            }
        }
        Map<String, String> canonical = new HashMap<>();
        long h = 0xcbf29ce484222325L;
        boolean named = !fn.getType().name.equals("arrow_function");
        boolean skippedName = false;
        for (Tree c : fn.getChildren()) {
            String ct = c.getType().name;
            if (named && !skippedName && (ct.equals("identifier") || ct.equals("property_identifier")
                    || ct.equals("private_property_identifier"))) {
                skippedName = true;
                continue;
            }
            if (ct.equals(SyntaxTrees.JSDOC)) {
                continue;
            }
            for (Tree t : c.preOrder()) {
                String label = t.getLabel();
                if (t.getType().name.equals("identifier") || t.getType().name.equals("shorthand_property_identifier_pattern")) {
                    if (locals.contains(label)) {
                        label = canonical.computeIfAbsent(label, k -> "$" + canonical.size());
                    }
                }
                h = MethodBody.mix(h, t.getType().name);
                h = MethodBody.mix(h, label);
                h = MethodBody.mix(h, Integer.toString(t.getChildren().size()));
            }
        }
        return h;
    }
}
