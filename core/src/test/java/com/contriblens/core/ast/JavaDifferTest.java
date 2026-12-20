package com.contriblens.core.ast;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        FileDiff d = differ.diff(BASE, reformatted);
        assertFalse(d.parseFailed());
        assertEquals(List.of(), d.units());
    }

    @Test
    void modifiedStatementCountsOnceEvenAcrossLines() {
        String changed = BASE.replace("sum += p;", "sum += p\n                        * 2;");
        FileDiff d = differ.diff(BASE, changed);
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
        FileDiff d = differ.diff(BASE, changed);
        assertEquals(1, d.count(UnitKind.STRUCTURE));
        assertEquals(5, d.count(UnitKind.LOGIC)); // khai báo biến, for, if, gán, return
        assertTrue(d.units().stream().allMatch(u -> u.owner().equals("Cart.max")));
    }

    @Test
    void deletionsAreCountedSeparately() {
        String changed = BASE.replace("""
                        for (int p : prices) {
                            sum += p;
                        }
                """, "");
        FileDiff d = differ.diff(BASE, changed);
        assertEquals(0, d.count(UnitKind.LOGIC));
        assertEquals(java.util.Map.of(UnitKind.LOGIC, 2), d.deletedCounts(), "vòng for và câu lệnh trong nó");
    }

    @Test
    void importsAndJavadocAreSeparated() {
        String changed = BASE.replace("import java.util.List;", "import java.util.List;\nimport java.util.Map;")
                .replace("/** Tổng tiền. */", "/** Tổng tiền, tính bằng đồng. */");
        FileDiff d = differ.diff(BASE, changed);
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
        FileDiff d = differ.diff(withHelper, moved);
        assertEquals(List.of(), d.units());
        assertTrue(d.moves() > 0);
    }

    @Test
    void newAndDeletedFilesCountEverything() {
        FileDiff added = differ.diff("", BASE);
        assertEquals(3, added.count(UnitKind.STRUCTURE)); // class, field, total
        assertEquals(2, added.count(UnitKind.BOILERPLATE)); // constructor chỉ gán field
        assertEquals(4, added.count(UnitKind.LOGIC));
        assertEquals(added.units().size(), differ.diff(BASE, "").units().size());
    }

    @Test
    void gettersSettersAndFieldConstructorsAreBoilerplate() {
        String before = "class User {\n    private String name;\n}\n";
        String after = """
                class User {
                    private String name;
                    private int age;

                    public User(String name, int age) {
                        this.name = name;
                        this.age = age;
                    }

                    public String getName() {
                        return name;
                    }

                    public void setName(String name) {
                        this.name = name;
                    }

                    public boolean isAdult() {
                        return age >= 18;
                    }

                    @Override
                    public String toString() {
                        return "User " + name;
                    }
                }
                """;
        FileDiff d = differ.diff(before, after);
        assertEquals(2, d.count(UnitKind.STRUCTURE), "field age và hàm isAdult");
        assertEquals(9, d.count(UnitKind.BOILERPLATE), "4 hàm + 5 câu lệnh");
        assertEquals(1, d.count(UnitKind.LOGIC), "isAdult có tính toán nên không phải getter");
        assertTrue(d.units().stream().filter(u -> u.kind() == UnitKind.LOGIC).allMatch(u -> u.owner().equals("User.isAdult")));
    }

    @Test
    void testMethodsWithoutAssertionsAreMarked() {
        String after = """
                import org.junit.jupiter.api.Test;
                import static org.assertj.core.api.Assertions.assertThat;

                class CartTest {
                    @Test
                    void totalRuns() {
                        Cart c = new Cart(java.util.List.of(1, 2));
                        c.total();
                    }

                    @Test
                    void totalAddsPrices() {
                        Cart c = new Cart(java.util.List.of(1, 2));
                        assertThat(c.total()).isEqualTo(3);
                    }
                }
                """;
        FileDiff asTest = differ.diff("", after, true);
        assertEquals(3, asTest.count(UnitKind.TEST_WITHOUT_ASSERT));
        assertTrue(asTest.units().stream().filter(u -> u.kind() == UnitKind.TEST_WITHOUT_ASSERT)
                .allMatch(u -> u.owner().equals("CartTest.totalRuns")));
        assertEquals(0, differ.diff("", after, false).count(UnitKind.TEST_WITHOUT_ASSERT), "chỉ xét trong file test");
    }

    @Test
    void brokenSourceIsReportedNotThrown() {
        FileDiff d = differ.diff("class A {", "class A { void f( { }");
        assertNotNull(d);
    }
}
