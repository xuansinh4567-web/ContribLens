package com.contriblens.spike;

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
import com.github.gumtreediff.tree.TreeContext;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Đếm "đơn vị thay đổi" giữa hai phiên bản của một file Java: số câu lệnh và khai báo
 * khác nhau bị thêm, xóa hoặc sửa. Một câu lệnh viết trên nhiều dòng vẫn là một đơn vị;
 * đổi khoảng trắng không làm đổi AST nên là 0 đơn vị.
 *
 * <p>Bản thử kỹ thuật: chưa có trọng số, chưa trừ phần do refactoring gây ra.
 */
final class UnitCounter {

    /** Câu lệnh: đơn vị "logic". */
    static final Set<String> STATEMENTS = Set.of(
            "ExpressionStatement", "VariableDeclarationStatement", "IfStatement", "ForStatement",
            "EnhancedForStatement", "WhileStatement", "DoStatement", "ReturnStatement", "ThrowStatement",
            "TryStatement", "CatchClause", "SwitchStatement", "SwitchCase", "YieldStatement",
            "BreakStatement", "ContinueStatement", "SynchronizedStatement", "AssertStatement",
            "LabeledStatement", "ConstructorInvocation", "SuperConstructorInvocation",
            "TypeDeclarationStatement");

    /** Khai báo: đơn vị "cấu trúc". */
    static final Set<String> DECLARATIONS = Set.of(
            "TypeDeclaration", "EnumDeclaration", "RecordDeclaration", "AnnotationTypeDeclaration",
            "MethodDeclaration", "FieldDeclaration", "EnumConstantDeclaration",
            "AnnotationTypeMemberDeclaration", "Initializer");

    static final Set<String> IMPORTS = Set.of("ImportDeclaration", "PackageDeclaration");
    static final String JAVADOC = "Javadoc";

    record Result(int statements, int declarations, int imports, int javadoc,
                  int moves, int actions, int updates) {
        static final Result EMPTY = new Result(0, 0, 0, 0, 0, 0, 0);

        int units() {
            return statements + declarations;
        }

        Result plus(Result o) {
            return new Result(statements + o.statements, declarations + o.declarations,
                    imports + o.imports, javadoc + o.javadoc, moves + o.moves,
                    actions + o.actions, updates + o.updates);
        }
    }

    Result diff(String before, String after) throws IOException {
        TreeContext src = new JdtTreeGenerator().generateFrom().string(before);
        TreeContext dst = new JdtTreeGenerator().generateFrom().string(after);
        MappingStore mappings = Matchers.getInstance().getMatcher().match(src.getRoot(), dst.getRoot());
        EditScript script = new SimplifiedChawatheScriptGenerator().computeActions(mappings);

        Set<Tree> touched = Collections.newSetFromMap(new IdentityHashMap<>());
        int moves = 0;
        int updates = 0;
        for (Action action : script) {
            Tree node = action.getNode();
            if (action instanceof Move) {
                moves++;
            } else if (action instanceof TreeInsert || action instanceof TreeDelete) {
                boolean found = false;
                for (Tree t : node.preOrder()) {
                    if (isAnchor(t)) {
                        touched.add(toDstIfMapped(t, mappings));
                        found = true;
                    }
                }
                if (!found) {
                    addAnchorOf(node, mappings, touched);
                }
            } else if (action instanceof Insert || action instanceof Delete || action instanceof Update) {
                if (action instanceof Update) {
                    updates++;
                }
                addAnchorOf(node, mappings, touched);
            }
        }

        int statements = 0, declarations = 0, imports = 0, javadoc = 0;
        for (Tree t : touched) {
            String type = t.getType().name;
            if (STATEMENTS.contains(type)) statements++;
            else if (DECLARATIONS.contains(type)) declarations++;
            else if (IMPORTS.contains(type)) imports++;
            else if (JAVADOC.equals(type)) javadoc++;
        }
        return new Result(statements, declarations, imports, javadoc, moves, script.size(), updates);
    }

    private static boolean isAnchor(Tree t) {
        String type = t.getType().name;
        return STATEMENTS.contains(type) || DECLARATIONS.contains(type)
                || IMPORTS.contains(type) || JAVADOC.equals(type);
    }

    /** Gán thay đổi cho câu lệnh/khai báo gần nhất chứa nút bị đổi. */
    private static void addAnchorOf(Tree node, MappingStore mappings, Set<Tree> touched) {
        for (Tree t = node; t != null; t = t.getParent()) {
            if (isAnchor(t)) {
                touched.add(toDstIfMapped(t, mappings));
                return;
            }
        }
    }

    /** Nút bên cũ đã ghép được với bên mới thì quy về bên mới, để một câu lệnh bị sửa không bị đếm hai lần. */
    private static Tree toDstIfMapped(Tree t, MappingStore mappings) {
        return mappings.isSrcMapped(t) ? mappings.getDstForSrc(t) : t;
    }
}
