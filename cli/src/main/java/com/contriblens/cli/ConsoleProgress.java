package com.contriblens.cli;

import com.contriblens.core.analysis.Progress;

import java.io.PrintStream;
import java.util.Locale;

/**
 * In tiến độ ra console. Ở terminal thật thì cập nhật phần trăm và thời gian còn lại trên cùng một dòng;
 * khi bị chuyển hướng ra file thì chỉ in dòng bắt đầu và kết thúc mỗi bước.
 */
final class ConsoleProgress implements Progress {

    private final PrintStream out;
    private final boolean live;
    private String stage;
    private int total;
    private int done;
    private long startedAt;
    private long lastPrint;

    ConsoleProgress(PrintStream out, boolean live) {
        this.out = out;
        this.live = live;
    }

    @Override
    public void start(String stage, int total) {
        this.stage = stage;
        this.total = total;
        this.done = 0;
        this.startedAt = System.nanoTime();
        this.lastPrint = 0;
        String count = total >= 0 ? " (" + total + ")" : "";
        if (live) {
            out.print("  " + stage + count + " ...");
        } else {
            out.println("  " + stage + count + " ...");
        }
        out.flush();
    }

    @Override
    public void advance() {
        done++;
        if (!live || total <= 0) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastPrint < 500_000_000L && done < total) {
            return; // tối đa 2 lần mỗi giây
        }
        lastPrint = now;
        double elapsed = (now - startedAt) / 1e9;
        double left = done == 0 ? 0 : elapsed / done * (total - done);
        out.printf(Locale.ROOT, "\r  %s: %d/%d (%d%%), còn khoảng %s   ", stage, done, total,
                100L * done / total, duration(left));
        out.flush();
    }

    @Override
    public void finish(double seconds) {
        String line = String.format(Locale.ROOT, "  %s: xong sau %s", stage, duration(seconds));
        out.println(live ? "\r" + line + " ".repeat(20) : line);
        out.flush();
    }

    static String duration(double seconds) {
        if (seconds < 60) {
            return String.format(Locale.ROOT, "%.1f giây", seconds);
        }
        long s = Math.round(seconds);
        return (s / 60) + " phút " + (s % 60) + " giây";
    }
}
