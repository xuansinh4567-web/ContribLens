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
import com.github.gumtreediff.gen.jdt.JdtTreeGenerator;
import com.github.gumtreediff.matchers.MappingStore;
import com.github.gumtreediff.matchers.Matchers;
import com.github.gumtreediff.tree.Tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * So hai phiên bản của một file Java bằng GumTree và quy các thao tác sửa cây về
 * "đơn vị thay đổi": mỗi câu lệnh hoặc khai báo bị thêm, xóa hoặc sửa được tính một lần,
 * dù nó trải trên bao nhiêu dòng. Đổi khoảng trắng hay comment thường không làm đổi AST,
 * nên không sinh đơn vị nào.
 */
public final class JavaDiffer {

    static final Set<String> STATEMENTS = Set.of(
            "ExpressionStatement", "VariableDeclarationStatement", "IfStatement", "ForStatement",
            "EnhancedForStatement", "WhileStatement", "DoStatement", "ReturnStatement", "ThrowStatement",
            "TryStatement", "CatchClause", "SwitchStatement", "SwitchCase", "YieldStatement",
            "BreakStatement", "ContinueStatement", "SynchronizedStatement", "AssertStatement",
            "LabeledStatement", "ConstructorInvocation", "SuperConstructorInvocation",
            "TypeDeclarationStatement");

    static final Set<String> DECLARATIONS = Set.of(
            "TypeDeclaration", "EnumDeclaration", "RecordDeclaration", "AnnotationTypeDeclaration",
            "MethodDeclaration", "FieldDeclaration", "EnumConstantDeclaration",
            "AnnotationTypeMemberDeclaration", "Initializer");

    static final Set<String> IMPORTS = Set.of("ImportDeclaration", "PackageDeclaration");
    static final String JAVADOC = "Javadoc";

    /**
     * Một thay đổi trên AST, trước khi được phân loại.
     *
     * @param renameOnly thay đổi duy nhất là đổi tên đã được RefactoringMiner xác nhận
     */
    record Touch(Tree anchor, boolean inDst, boolean renameOnly) {
    }

    public JavaFileDiff diff(String before, String after) {
        return diff(before, after, false, Renames.NONE);
    }

    public JavaFileDiff diff(String before, String after, boolean testFile) {
        return diff(before, after, testFile, Renames.NONE);
    }

    /**
     * @param testFile file nằm trong mã test: hàm test không có assert được đánh dấu
     *                 {@link UnitKind#TEST_WITHOUT_ASSERT}
     * @param renames các cặp đổi tên đã biết; chỗ chỉ đổi theo các cặp này được đánh dấu {@link UnitKind#REFACTORING}
     */
    public JavaFileDiff diff(String before, String after, boolean testFile, Renames renames) {
        Tree src;
        Tree dst;
        try {
            src = parse(before);
            dst = parse(after);
        } catch (Exception | StackOverflowError e) {
            return new JavaFileDiff(List.of(), 0, true, List.of(), List.of());
        }
        MappingStore mappings = Matchers.getInstance().getMatcher().match(src, dst);
        EditScript script = new SimplifiedChawatheScriptGenerator().computeActions(mappings);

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
                    if (isAnchor(t) && !insideJavadoc(t)) {
                        add(touched, seen, t, inDst, mappings);
                        found = true;
                    }
                }
                if (!found) {
                    addAnchorOf(touched, seen, node, inDst, mappings);
                }
            } else if (action instanceof Update u) {
                addAnchorOf(touched, seen, node, false, mappings, renames.explains(node.getLabel(), u.getValue()));
            } else if (action instanceof Insert || action instanceof Delete) {
                addAnchorOf(touched, seen, node, action instanceof Insert, mappings);
            }
        }

        List<ChangeUnit> units = new ArrayList<>();
        for (Touch t : touched.values()) {
            UnitKind kind = t.renameOnly() ? UnitKind.REFACTORING : classify(t.anchor(), testFile);
            units.add(new ChangeUnit(kind, t.anchor().getType().name, owner(t.anchor())));
        }
        return new JavaFileDiff(units, moves, false, methods(dst, mappings::isDstMapped), methods(src, mappings::isSrcMapped));
    }

    /** Các method có ở một phía mà không ghép được với phía kia: method mới thêm hoặc bị xóa. */
    private static List<MethodBody> methods(Tree root, java.util.function.Predicate<Tree> mapped) {
        List<MethodBody> result = new ArrayList<>();
        for (Tree t : root.preOrder()) {
            if (t.getType().name.equals("MethodDeclaration") && !mapped.test(t)) {
                List<Tree> body = Boilerplate.statements(t);
                if (body != null) {
                    result.add(new MethodBody(owner(t), MethodBody.hash(t), countStatements(t)));
                }
            }
        }
        return result;
    }

    private static int countStatements(Tree method) {
        int n = 0;
        for (Tree t : method.preOrder()) {
            n += STATEMENTS.contains(t.getType().name) ? 1 : 0;
        }
        return n;
    }

    static Tree parse(String source) throws java.io.IOException {
        Tree root = new JdtTreeGenerator().generateFrom().string(source).getRoot();
        normalizeJavadoc(root, source);
        return root;
    }

    /**
     * Thu mỗi Javadoc về một nút lá mang nội dung chữ đã gom khoảng trắng: xuống dòng hay thụt lề lại
     * không làm đổi nhãn, còn sửa chữ thì thành đúng một thay đổi trên Javadoc đó.
     */
    private static void normalizeJavadoc(Tree root, String source) {
        List<Tree> docs = new ArrayList<>();
        for (Tree t : root.preOrder()) {
            if (JAVADOC.equals(t.getType().name)) {
                docs.add(t);
            }
        }
        for (Tree doc : docs) {
            String raw = source.substring(doc.getPos(), Math.min(source.length(), doc.getEndPos()));
            String text = raw.replaceFirst("^/\\*\\*", "").replaceFirst("\\*/$", "")
                    .replaceAll("(?m)^\\s*\\*", " ").replaceAll("\\s+", " ").strip();
            doc.setChildren(new ArrayList<>());
            doc.setLabel(text);
        }
    }

    private static boolean isAnchor(Tree t) {
        String type = t.getType().name;
        return STATEMENTS.contains(type) || DECLARATIONS.contains(type) || IMPORTS.contains(type) || JAVADOC.equals(type);
    }

    private static boolean insideJavadoc(Tree t) {
        for (Tree p = t.getParent(); p != null; p = p.getParent()) {
            if (JAVADOC.equals(p.getType().name)) {
                return true;
            }
        }
        return false;
    }

    /** Gán thay đổi cho câu lệnh, khai báo, import hoặc Javadoc gần nhất chứa nút bị đổi. */
    private static void addAnchorOf(Map<Tree, Touch> touched, Set<Tree> seen, Tree node, boolean inDst, MappingStore m) {
        addAnchorOf(touched, seen, node, inDst, m, false);
    }

    private static void addAnchorOf(Map<Tree, Touch> touched, Set<Tree> seen, Tree node, boolean inDst, MappingStore m,
                                    boolean renameOnly) {
        for (Tree t = node; t != null; t = t.getParent()) {
            if (isAnchor(t)) {
                add(touched, seen, t, inDst, m, renameOnly);
                return;
            }
        }
    }

    /** Nút bên cũ đã ghép được với bên mới thì quy về bên mới, để một câu lệnh bị sửa chỉ được đếm một lần. */
    private static void add(Map<Tree, Touch> touched, Set<Tree> seen, Tree t, boolean inDst, MappingStore m) {
        add(touched, seen, t, inDst, m, false);
    }

    /** Một thay đổi thật luôn thắng thay đổi chỉ do đổi tên trên cùng câu lệnh. */
    private static void add(Map<Tree, Touch> touched, Set<Tree> seen, Tree t, boolean inDst, MappingStore m,
                            boolean renameOnly) {
        Tree key = !inDst && m.isSrcMapped(t) ? m.getDstForSrc(t) : t;
        boolean keyInDst = inDst || key != t;
        if (seen.add(key)) {
            touched.put(key, new Touch(key, keyInDst, renameOnly));
        } else if (!renameOnly && touched.get(key).renameOnly()) {
            touched.put(key, new Touch(key, keyInDst, false));
        }
    }

    /** Loại của đơn vị, có xét hàm chứa nó: boilerplate và hàm test không assert được hạ loại. */
    static UnitKind classify(Tree anchor, boolean testFile) {
        UnitKind kind = kindOf(anchor);
        if (kind != UnitKind.LOGIC && kind != UnitKind.STRUCTURE) {
            return kind;
        }
        Tree method = enclosingMethod(anchor);
        if (method == null) {
            return kind;
        }
        if (Boilerplate.isBoilerplate(method)) {
            return UnitKind.BOILERPLATE;
        }
        if (testFile && Boilerplate.isTestMethod(method) && !Boilerplate.hasAssertion(method)) {
            return UnitKind.TEST_WITHOUT_ASSERT;
        }
        return kind;
    }

    static Tree enclosingMethod(Tree t) {
        for (Tree p = t; p != null; p = p.getParent()) {
            String type = p.getType().name;
            if (type.equals("MethodDeclaration")) {
                return p;
            }
            if (type.equals("LambdaExpression") || type.equals("AnonymousClassDeclaration")
                    || type.equals("TypeDeclaration") || type.equals("EnumDeclaration") || type.equals("RecordDeclaration")) {
                return null;
            }
        }
        return null;
    }

    static UnitKind kindOf(Tree anchor) {
        String type = anchor.getType().name;
        if (STATEMENTS.contains(type)) return UnitKind.LOGIC;
        if (DECLARATIONS.contains(type)) return UnitKind.STRUCTURE;
        if (IMPORTS.contains(type)) return UnitKind.IMPORT;
        return UnitKind.JAVADOC;
    }

    /** {@code Class.method}, {@code Class}, hoặc chuỗi rỗng nếu nằm ngoài mọi class. */
    static String owner(Tree t) {
        String method = null;
        List<String> types = new ArrayList<>();
        for (Tree p = t; p != null; p = p.getParent()) {
            String type = p.getType().name;
            if (method == null && type.equals("MethodDeclaration")) {
                method = nameOf(p);
            } else if (type.equals("TypeDeclaration") || type.equals("EnumDeclaration")
                    || type.equals("RecordDeclaration") || type.equals("AnnotationTypeDeclaration")) {
                types.add(0, nameOf(p));
            }
        }
        String cls = String.join(".", types);
        return method == null ? cls : (cls.isEmpty() ? method : cls + "." + method);
    }

    static String nameOf(Tree declaration) {
        for (Tree c : declaration.getChildren()) {
            if (c.getType().name.equals("SimpleName")) {
                return c.getLabel();
            }
        }
        return "?";
    }
}
