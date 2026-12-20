package com.contriblens.core.ast;

import com.github.gumtreediff.actions.ChawatheScriptGenerator;
import com.github.gumtreediff.actions.EditScript;
import com.github.gumtreediff.actions.model.Action;
import com.github.gumtreediff.actions.model.Delete;
import com.github.gumtreediff.actions.model.Insert;
import com.github.gumtreediff.actions.model.TreeDelete;
import com.github.gumtreediff.actions.model.TreeInsert;
import com.github.gumtreediff.matchers.MappingStore;
import com.github.gumtreediff.tree.Tree;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Cùng kết quả với {@code SimplifiedChawatheScriptGenerator} của GumTree, nhưng bước gộp chạy trong thời gian tuyến
 * tính. Bản của GumTree duyệt lại cây con của mỗi nút được thêm và xóa phần tử khỏi danh sách theo giá trị, nên với
 * file JSX vài nghìn dòng chiếm phần lớn thời gian chấm điểm.
 */
final class EditScripts {

    private EditScripts() {
    }

    /**
     * Kịch bản sửa đã gộp: nút được thêm (hoặc xóa) mà mọi nút con cháu cũng được thêm thành một {@link TreeInsert}
     * ({@link TreeDelete}); các nút con cháu đó không còn thao tác riêng. Thứ tự các thao tác giữ nguyên.
     */
    static EditScript simplified(MappingStore mappings) {
        EditScript actions = new ChawatheScriptGenerator().computeActions(mappings);
        Set<Tree> added = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Tree> deleted = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Action a : actions) {
            if (a instanceof Insert) {
                added.add(a.getNode());
            } else if (a instanceof Delete) {
                deleted.add(a.getNode());
            }
        }
        Map<Tree, Boolean> wholeAdded = new IdentityHashMap<>();
        Map<Tree, Boolean> wholeDeleted = new IdentityHashMap<>();
        EditScript result = new EditScript();
        for (Action a : actions) {
            Tree t = a.getNode();
            if (a instanceof Insert insert) {
                if (whole(t.getParent(), added, wholeAdded)) {
                    continue;
                }
                result.add(!t.getChildren().isEmpty() && whole(t, added, wholeAdded)
                        ? new TreeInsert(t, insert.getParent(), insert.getPosition()) : a);
            } else if (a instanceof Delete) {
                if (whole(t.getParent(), deleted, wholeDeleted)) {
                    continue;
                }
                result.add(!t.getChildren().isEmpty() && whole(t, deleted, wholeDeleted) ? new TreeDelete(t) : a);
            } else {
                result.add(a);
            }
        }
        return result;
    }

    /** {@code t} và mọi nút con cháu của nó đều thuộc {@code set}. Duyệt không đệ quy, nhớ kết quả từng nút. */
    private static boolean whole(Tree t, Set<Tree> set, Map<Tree, Boolean> memo) {
        if (t == null) {
            return false;
        }
        Boolean known = memo.get(t);
        if (known != null) {
            return known;
        }
        Deque<Tree> stack = new ArrayDeque<>();
        stack.push(t);
        while (!stack.isEmpty()) {
            Tree x = stack.peek();
            if (memo.containsKey(x)) {
                stack.pop();
                continue;
            }
            if (!set.contains(x)) {
                memo.put(x, false);
                stack.pop();
                continue;
            }
            boolean pending = false;
            for (Tree c : x.getChildren()) {
                if (!memo.containsKey(c)) {
                    stack.push(c);
                    pending = true;
                }
            }
            if (pending) {
                continue;
            }
            boolean all = true;
            for (Tree c : x.getChildren()) {
                if (!memo.get(c)) {
                    all = false;
                    break;
                }
            }
            memo.put(x, all);
            stack.pop();
        }
        return memo.get(t);
    }
}
