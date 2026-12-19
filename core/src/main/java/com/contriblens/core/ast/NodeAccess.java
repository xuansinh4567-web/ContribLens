package com.contriblens.core.ast;

import org.treesitter.TSNode;
import org.treesitter.TSParser;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;

/**
 * Đọc thuộc tính của nút tree-sitter nhanh hơn API công khai của tree-sitter-ng.
 * <p>
 * Mỗi getter công khai gọi native hai lần (kiểm tra null rồi mới đọc), mỗi lần vài micro giây, nên file
 * vài chục nghìn nút tốn hàng trăm mili giây chỉ để đọc cây. Ở đây vị trí bắt đầu được đọc thẳng từ trường
 * {@code context0} của nút (tree-sitter lưu byte bắt đầu ở đó), còn symbol và vị trí kết thúc gọi thẳng hàm
 * native. Nếu phiên bản thư viện khác không cho làm vậy thì quay về API công khai.
 */
final class NodeAccess {

    private static final VarHandle START;
    private static final MethodHandle SYMBOL;
    private static final MethodHandle END;

    static {
        VarHandle start = null;
        MethodHandle symbol = null;
        MethodHandle end = null;
        try {
            MethodHandles.Lookup node = MethodHandles.privateLookupIn(TSNode.class, MethodHandles.lookup());
            start = node.findVarHandle(TSNode.class, "context0", int.class);
            MethodHandles.Lookup parser = MethodHandles.privateLookupIn(TSParser.class, MethodHandles.lookup());
            symbol = parser.findStatic(TSParser.class, "ts_node_symbol", MethodType.methodType(int.class, TSNode.class));
            end = parser.findStatic(TSParser.class, "ts_node_end_byte", MethodType.methodType(int.class, TSNode.class));
        } catch (ReflectiveOperationException | RuntimeException e) {
            start = null;
            symbol = null;
            end = null;
        }
        START = start;
        SYMBOL = symbol;
        END = end;
    }

    private NodeAccess() {
    }

    static boolean fast() {
        return START != null;
    }

    static int start(TSNode n) {
        return START != null ? (int) START.get(n) : n.getStartByte();
    }

    static int end(TSNode n) {
        if (END == null) {
            return n.getEndByte();
        }
        try {
            return (int) END.invokeExact(n);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    static int symbol(TSNode n) {
        if (SYMBOL == null) {
            return n.getSymbol();
        }
        try {
            return (int) SYMBOL.invokeExact(n);
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
