package com.contriblens.core.ast;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaDifferTest {

    static final String BASE = """
            package shop;

            import java.util.List;

            /**
             * Tính tiền giỏ hàng.
             */
            public class Cart {
                private final List<Integer> prices;

                public Cart(List<Integer> prices) {
                    this.prices = prices;
                }

                /** Tổng tiền. */
                public int total() {
                    int sum = 0;
                    for (int p : prices) {
                        sum += p;
                    }
                    return sum;
                }
            }
            """;

    private final JavaDiffer differ = new JavaDiffer();

    @Test
    void reformattingAndLineCommentsGiveNoUnits() {
        String reformatted = BASE.replace("    ", "\t").replace(") {", ")\n{").replace("\n\n", "\n\n\n")
                .replace("/** Tổng tiền. */", "/**   Tổng\n     *  tiền. */")
                .replace("int sum = 0;", "int sum = 0; // bắt đầu từ 0");
        JavaFileDiff d = differ.diff(BASE, reformatted);
        assertFalse(d.parseFailed());
        assertEquals(List.of(), d.units());
    }

    @Test
    void modifiedStatementCountsOnceEvenAcrossLines() {
        String changed = BASE.replace("sum += p;", "sum += p\n                        * 2;");
        JavaFileDiff d = differ.diff(BASE, changed);
        assertEquals(1, d.units().size());
        ChangeUnit u = d.units().get(0);
        assertEquals(UnitKind.LOGIC, u.kind());
        assertEquals("ExpressionStatement", u.nodeType());
        assertEquals("Cart.total", u.owner());
    }

    @Test
    void newMethodCountsEachStatementAndTheDeclaration() {
        String changed = BASE.replace("    }\n}\n", """
                    }

                    public int max() {
                        int best = 0;
                        for (int p : prices) {
                            if (p > best) {
                                best = p;
                            }
                        }
                        return best;
                    }
                }
                """);
        JavaFileDiff d = differ.diff(BASE, changed);
        assertEquals(1, d.count(UnitKind.STRUCTURE));
        assertEquals(5, d.count(UnitKind.LOGIC)); // khai báo biến, for, if, gán, return
        assertTrue(d.units().stream().allMatch(u -> u.owner().equals("Cart.max")));
    }

    @Test
    void deletionsCountToo() {
        String changed = BASE.replace("""
                        for (int p : prices) {
                            sum += p;
                        }
                """, "");
        JavaFileDiff d = differ.diff(BASE, changed);
        assertEquals(2, d.count(UnitKind.LOGIC));
    }

    @Test
    void importsAndJavadocAreSeparated() {
        String changed = BASE.replace("import java.util.List;", "import java.util.List;\nimport java.util.Map;")
                .replace("/** Tổng tiền. */", "/** Tổng tiền, tính bằng đồng. */");
        JavaFileDiff d = differ.diff(BASE, changed);
        assertEquals(1, d.count(UnitKind.IMPORT));
        assertEquals(1, d.count(UnitKind.JAVADOC));
        assertEquals(2, d.units().size());
    }

    @Test
    void movingAMethodInsideTheFileIsOnlyAMove() {
        String withHelper = BASE.replace("    }\n}\n", "    }\n\n    int zero() {\n        return 0;\n    }\n}\n");
        String moved = withHelper.replace("\n    int zero() {\n        return 0;\n    }\n", "")
                .replace("    private final List<Integer> prices;\n",
                        "    private final List<Integer> prices;\n\n    int zero() {\n        return 0;\n    }\n");
        JavaFileDiff d = differ.diff(withHelper, moved);
        assertEquals(List.of(), d.units());
        assertTrue(d.moves() > 0);
    }

    @Test
    void newAndDeletedFilesCountEverything() {
        JavaFileDiff added = differ.diff("", BASE);
        assertEquals(4, added.count(UnitKind.STRUCTURE)); // class, field, constructor, total
        assertEquals(5, added.count(UnitKind.LOGIC));
        assertEquals(added.units().size(), differ.diff(BASE, "").units().size());
    }
}
