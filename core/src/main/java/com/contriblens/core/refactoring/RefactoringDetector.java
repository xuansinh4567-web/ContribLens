package com.contriblens.core.refactoring;

import com.contriblens.core.ast.Renames;
import gr.uom.java.xmi.diff.RenameAttributeRefactoring;
import gr.uom.java.xmi.diff.RenameClassRefactoring;
import gr.uom.java.xmi.diff.RenameOperationRefactoring;
import gr.uom.java.xmi.diff.RenameVariableRefactoring;
import org.refactoringminer.api.Refactoring;
import org.refactoringminer.api.RefactoringHandler;
import org.refactoringminer.rm1.GitHistoryRefactoringMinerImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Gọi RefactoringMiner trên nội dung các file Java trước và sau một commit.
 * Chỉ đưa vào file .java: với file JS, RefactoringMiner cần thư viện native đã bị loại khỏi build.
 */
public final class RefactoringDetector {

    /**
     * Kết quả cho một commit.
     *
     * @param refactorings mô tả từng refactoring, vd. "Rename Method a() to b() in class X"
     * @param creditable số refactoring được cộng điểm: đổi tên và di chuyển
     * @param error lỗi của RefactoringMiner, hoặc {@code null}
     */
    public record Result(List<String> refactorings, int creditable, Renames renames, String error) {

        public static final Result NONE = new Result(List.of(), 0, Renames.NONE, null);
    }

    private final GitHistoryRefactoringMinerImpl miner = new GitHistoryRefactoringMinerImpl();

    /**
     * @param before đường dẫn → nội dung các file .java trước commit (file đã đổi, kể cả file bị xóa)
     * @param after  đường dẫn → nội dung các file .java sau commit
     */
    public Result detect(Map<String, String> before, Map<String, String> after) {
        if (before.isEmpty() || after.isEmpty()) {
            return Result.NONE;
        }
        List<Refactoring> found = new ArrayList<>();
        String[] error = {null};
        try {
            miner.detectAtFileContents(before, after, new RefactoringHandler() {
                @Override
                public void handle(String commitId, List<Refactoring> refactorings) {
                    found.addAll(refactorings);
                }

                @Override
                public void handleException(String commitId, Exception e) {
                    error[0] = e.toString();
                }
            });
        } catch (RuntimeException | LinkageError e) {
            return new Result(List.of(), 0, Renames.NONE, e.toString());
        }

        List<String> descriptions = new ArrayList<>();
        List<Renames.Pair> pairs = new ArrayList<>();
        int creditable = 0;
        for (Refactoring r : found) {
            descriptions.add(r.toString().replaceAll("\\s+", " ").strip());
            String type = r.getRefactoringType().name();
            if (type.startsWith("RENAME_") || type.startsWith("MOVE_")) {
                creditable++;
            }
            if (r instanceof RenameOperationRefactoring op) {
                pairs.add(new Renames.Pair(op.getOriginalOperation().getName(), op.getRenamedOperation().getName()));
            } else if (r instanceof RenameVariableRefactoring v) {
                pairs.add(new Renames.Pair(v.getOriginalVariable().getVariableName(), v.getRenamedVariable().getVariableName()));
            } else if (r instanceof RenameAttributeRefactoring a) {
                pairs.add(new Renames.Pair(a.getOriginalAttribute().getName(), a.getRenamedAttribute().getName()));
            } else if (r instanceof RenameClassRefactoring c) {
                pairs.add(new Renames.Pair(simple(c.getOriginalClassName()), simple(c.getRenamedClassName())));
            }
        }
        return new Result(descriptions, creditable, new Renames(pairs), error[0]);
    }

    private static String simple(String qualified) {
        return qualified.substring(qualified.lastIndexOf('.') + 1);
    }
}
