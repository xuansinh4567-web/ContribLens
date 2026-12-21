package com.contriblens.bench;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;

/** Repo nhỏ có Java, JSX và CSS của hai thành viên thật, dùng cho test các chiêu. */
final class Fixture {

    static final String PKG_DIR = "src/main/java/shop/order";

    private Fixture() {
    }

    static Path create(Path dir) throws Exception {
        try (Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()) {
            commit(git, dir, "An", "an@x.vn", 0, "feat: order service",
                    PKG_DIR + "/OrderService.java", CodeGen.javaClass("shop.order", "OrderService", 6, 1),
                    PKG_DIR + "/Order.java", """
                            package shop.order;

                            public class Order {
                                private final int id;
                                private int total;

                                public Order(int id) {
                                    this.id = id;
                                }

                                public int discounted(int percent) {
                                    if (percent > 50) {
                                        throw new IllegalArgumentException("too much");
                                    }
                                    int cut = total * percent / 100;
                                    return total - cut;
                                }
                            }
                            """);
            commit(git, dir, "Binh", "binh@x.vn", 1, "feat: pricing and cart",
                    "src/main/java/shop/price/PriceService.java", CodeGen.javaClass("shop.price", "PriceService", 4, 2),
                    "frontend/src/components/Cart.jsx", """
                            import React from 'react';

                            export default function Cart({ items }) {
                              const total = items.reduce((sum, item) => sum + item.price, 0);
                              const count = items.length;
                              const empty = count === 0;
                              if (empty) {
                                return <p className="cart-empty">Giỏ hàng trống</p>;
                              }
                              return (
                                <div className="cart">
                                  <ul className="cart-list">
                                    {items.map((item) => (
                                      <li key={item.id} className="cart-item">{item.name}: {item.price}</li>
                                    ))}
                                  </ul>
                                  <p className="cart-total">Tổng: {total} ({count} món)</p>
                                </div>
                              );
                            }
                            """,
                    "frontend/src/components/Header.jsx", """
                            import React from 'react';

                            export default function Header({ title }) {
                              const upper = title.toUpperCase();
                              return <h1 className="header">{upper}</h1>;
                            }
                            """,
                    "frontend/src/components/Footer.jsx", """
                            import React from 'react';

                            export default function Footer() {
                              const year = 2026;
                              return <footer className="footer">© {year}</footer>;
                            }
                            """,
                    "frontend/src/app.css", ".cart {\n  color: #222;\n  padding: 8px;\n}\n.header {\n  background-color: #fff;\n}\n",
                    "frontend/package.json", "{\n  \"name\": \"shop\",\n  \"private\": true\n}\n");
            commit(git, dir, "An", "an@x.vn", 2, "feat: order lookup",
                    PKG_DIR + "/OrderRepository.java", CodeGen.javaClass("shop.order", "OrderRepository", 3, 3),
                    PKG_DIR + "/OrderController.java", """
                            package shop.order;

                            import java.util.List;

                            public class OrderController {
                                private final OrderService service = new OrderService();

                                public int total(Order order, List<Integer> values) {
                                    int sum = service.totals().size() + values.size();
                                    return sum + order.discounted(10);
                                }
                            }
                            """);
        }
        return dir;
    }

    private static void commit(Git git, Path dir, String name, String email, int day, String msg, String... files)
            throws Exception {
        for (int i = 0; i < files.length; i += 2) {
            Path f = dir.resolve(files[i]);
            Files.createDirectories(f.getParent());
            Files.writeString(f, files[i + 1]);
        }
        git.add().addFilepattern(".").call();
        PersonIdent who = new PersonIdent(name, email, Instant.parse("2026-10-01T08:00:00Z").plusSeconds(86_400L * day),
                ZoneOffset.UTC);
        git.commit().setAuthor(who).setCommitter(who).setMessage(msg).setSign(false).call();
    }
}
