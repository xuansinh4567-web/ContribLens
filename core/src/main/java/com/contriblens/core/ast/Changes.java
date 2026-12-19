package com.contriblens.core.ast;

import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;

import java.util.Arrays;

/**
 * Các vùng byte bị đổi của một phiên bản file, lấy từ diff theo dòng (bỏ qua khoảng trắng).
 * Nút cú pháp không chạm vùng nào thì có chữ y hệt ở phiên bản kia, nên được gộp thành một nút lá
 * thay vì dựng cả cây con: đỡ tốn thời gian đọc cây và so cây với file lớn chỉ sửa vài dòng.
 */
final class Changes {

    /** Vùng [starts[i], ends[i]); vùng rỗng (starts == ends) là chỗ phiên bản kia chèn hoặc xóa dòng. */
    private final int[] starts;
    private final int[] ends;
    private final boolean all;

    private Changes(int[] starts, int[] ends, boolean all) {
        this.starts = starts;
        this.ends = ends;
        this.all = all;
    }

    /** Coi mọi chỗ là đã đổi: dựng cây đầy đủ. */
    static Changes everything() {
        return new Changes(new int[0], new int[0], true);
    }

    /** Vùng đổi của bản cũ ({@code [0]}) và bản mới ({@code [1]}). */
    static Changes[] between(byte[] before, byte[] after) {
        RawText a = new RawText(before);
        RawText b = new RawText(after);
        EditList edits = DiffAlgorithm.getAlgorithm(DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
                .diff(RawTextComparator.WS_IGNORE_ALL, a, b);
        int[] lineA = lineStarts(before);
        int[] lineB = lineStarts(after);
        int n = edits.size();
        int[] sa = new int[n];
        int[] ea = new int[n];
        int[] sb = new int[n];
        int[] eb = new int[n];
        for (int i = 0; i < n; i++) {
            Edit e = edits.get(i);
            sa[i] = lineA[e.getBeginA()];
            ea[i] = lineA[e.getEndA()];
            sb[i] = lineB[e.getBeginB()];
            eb[i] = lineB[e.getEndB()];
        }
        return new Changes[]{new Changes(sa, ea, false), new Changes(sb, eb, false)};
    }

    /** Byte bắt đầu của từng dòng, thêm một phần tử cuối bằng độ dài nội dung. */
    private static int[] lineStarts(byte[] content) {
        int[] starts = new int[16];
        int n = 0;
        starts[n++] = 0;
        for (int i = 0; i < content.length; i++) {
            if (content[i] == '\n' && i + 1 < content.length) {
                if (n == starts.length) {
                    starts = Arrays.copyOf(starts, n * 2);
                }
                starts[n++] = i + 1;
            }
        }
        int[] result = Arrays.copyOf(starts, n + 1);
        result[n] = content.length;
        return result;
    }

    /**
     * Nút [start, end) có chạm vùng đổi không. Chỗ chèn/xóa (vùng rỗng) chỉ tính khi nằm hẳn bên trong nút:
     * chèn dòng ngay trước hay ngay sau một nút không làm đổi nút đó.
     */
    boolean touches(int start, int end) {
        if (all) {
            return true;
        }
        // các vùng đã xếp theo thứ tự tăng dần: tìm vùng đầu tiên có thể chạm
        int lo = 0;
        int hi = starts.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (ends[mid] < start) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        for (int i = lo; i < starts.length && starts[i] <= end; i++) {
            int s = starts[i];
            int e = ends[i];
            if (s == e ? s > start && s < end : s < end && e > start) {
                return true;
            }
        }
        return false;
    }
}
