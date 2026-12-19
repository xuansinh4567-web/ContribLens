package com.contriblens.core.ast;

import org.junit.jupiter.api.Test;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TSTreeCursor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeAccessTest {

    /** Cách đọc nhanh phải cho đúng kết quả như API công khai, kể cả sau ký tự nhiều byte. */
    @Test
    void fastAccessorsAgreeWithThePublicApi() {
        String src = "const a = '🎉 xin chào' // chú thích\nexport default () => <div className=\"x\">{a && 1}</div>\n";
        SyntaxLanguage.Grammar g = SyntaxLanguage.JAVASCRIPT.grammar();
        assertTrue(NodeAccess.fast(), "tree-sitter-ng đổi cấu trúc nút: đang dùng đường chậm");
        try (TSParser parser = new TSParser()) {
            parser.setLanguage(g.language());
            try (TSTree tree = parser.parseString(null, src); TSTreeCursor c = new TSTreeCursor(tree.getRootNode())) {
                int nodes = 0;
                while (true) {
                    TSNode n = c.currentNode();
                    nodes++;
                    assertEquals(n.getStartByte(), NodeAccess.start(n));
                    assertEquals(n.getEndByte(), NodeAccess.end(n));
                    assertEquals(n.getType(), g.names()[NodeAccess.symbol(n)]);
                    assertEquals(n.isNamed(), g.named()[NodeAccess.symbol(n)]);
                    if (c.gotoFirstChild()) {
                        continue;
                    }
                    boolean more = false;
                    while (!(more = c.gotoNextSibling())) {
                        if (!c.gotoParent()) {
                            break;
                        }
                    }
                    if (!more) {
                        break;
                    }
                }
                assertTrue(nodes > 20);
            }
        }
    }
}
