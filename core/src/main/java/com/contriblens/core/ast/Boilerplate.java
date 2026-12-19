package com.contriblens.core.ast;

import com.github.gumtreediff.tree.Tree;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Nhận ra các hàm "viết theo khuôn" và hàm test, dựa trên cây AST của GumTree. */
final class Boilerplate {

    private static final Pattern GETTER = Pattern.compile("^(get|is)[A-Z0-9_].*");
    private static final Pattern SETTER = Pattern.compile("^set[A-Z0-9_].*");
    private static final Set<String> TEST_ANNOTATIONS = Set.of(
            "Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate");
    private static final Pattern ASSERTION = Pattern.compile(
            "^(assert|verify|expect|fail|should|then|check|andExpect|expectThrows).*");

    private Boilerplate() {
    }

    /** Getter, setter, equals, hashCode, toString, hoặc constructor chỉ gán tham số vào field. */
    static boolean isBoilerplate(Tree method) {
        String name = JavaDiffer.nameOf(method);
        int params = params(method);
        List<Tree> body = statements(method);
        if (body == null) {
            return false; // hàm abstract hoặc trong interface
        }
        if ((name.equals("equals") && params == 1) || (name.equals("hashCode") && params == 0)
                || (name.equals("toString") && params == 0)) {
            return true;
        }
        if (GETTER.matcher(name).matches() && params == 0 && body.size() == 1
                && type(body.get(0)).equals("ReturnStatement")
                && body.get(0).getChildren().size() == 1 && isFieldRef(body.get(0).getChild(0))) {
            return true;
        }
        if (SETTER.matcher(name).matches() && params == 1 && body.size() == 1 && isFieldAssignment(body.get(0))) {
            return true;
        }
        Tree type = method.getParent();
        boolean constructor = type != null && name.equals(JavaDiffer.nameOf(type)) && !hasReturnType(method);
        return constructor && !body.isEmpty() && body.stream().allMatch(s -> isFieldAssignment(s)
                || (type(s).equals("SuperConstructorInvocation") && onlySimpleNames(s)));
    }

    static boolean isTestMethod(Tree method) {
        for (Tree c : method.getChildren()) {
            if (type(c).endsWith("Annotation")) {
                for (Tree n : c.getChildren()) {
                    String label = n.getLabel();
                    String simple = label.substring(label.lastIndexOf('.') + 1);
                    if (TEST_ANNOTATIONS.contains(simple)) {
                        return true;
                    }
                }
            }
        }
        return JavaDiffer.nameOf(method).startsWith("test") && params(method) == 0;
    }

    static boolean hasAssertion(Tree method) {
        for (Tree t : method.preOrder()) {
            if (type(t).equals("AssertStatement")) {
                return true;
            }
            if (type(t).equals("MethodInvocation")) {
                for (Tree c : t.getChildren()) {
                    if (type(c).equals("SimpleName") && ASSERTION.matcher(c.getLabel()).matches()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Câu lệnh trong thân hàm, hoặc {@code null} nếu hàm không có thân. */
    static List<Tree> statements(Tree method) {
        for (Tree c : method.getChildren()) {
            if (type(c).equals("Block")) {
                return c.getChildren();
            }
        }
        return null;
    }

    private static int params(Tree method) {
        return (int) method.getChildren().stream().filter(c -> type(c).equals("SingleVariableDeclaration")).count();
    }

    private static boolean hasReturnType(Tree method) {
        for (Tree c : method.getChildren()) {
            String t = type(c);
            if (t.equals("SimpleName")) {
                return false;
            }
            if (t.endsWith("Type")) {
                return true;
            }
        }
        return false;
    }

    /** {@code x} hoặc {@code this.x}. */
    private static boolean isFieldRef(Tree t) {
        return type(t).equals("SimpleName") || (type(t).equals("FieldAccess") && onlySimpleNames(t));
    }

    /** {@code this.x = x;} hoặc {@code x = value;}. */
    private static boolean isFieldAssignment(Tree statement) {
        if (!type(statement).equals("ExpressionStatement") || statement.getChildren().size() != 1) {
            return false;
        }
        Tree a = statement.getChild(0);
        if (!type(a).equals("Assignment")) {
            return false;
        }
        // GumTree thêm một nút ASSIGNMENT_OPERATOR giữa hai vế.
        List<Tree> sides = a.getChildren().stream().filter(c -> !type(c).endsWith("_OPERATOR")).toList();
        boolean plain = a.getChildren().stream().filter(c -> type(c).endsWith("_OPERATOR")).allMatch(c -> c.getLabel().equals("="));
        return plain && sides.size() == 2 && isFieldRef(sides.get(0)) && type(sides.get(1)).equals("SimpleName");
    }

    private static boolean onlySimpleNames(Tree t) {
        for (Tree d : t.getDescendants()) {
            String type = type(d);
            if (!type.equals("SimpleName") && !type.equals("ThisExpression") && !type.equals("METHOD_INVOCATION_ARGUMENTS")) {
                return false;
            }
        }
        return true;
    }

    private static String type(Tree t) {
        return t.getType().name;
    }
}
