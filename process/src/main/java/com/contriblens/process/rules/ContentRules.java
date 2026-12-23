package com.contriblens.process.rules;

import com.contriblens.core.filter.FileClassifier;
import com.contriblens.core.filter.FileKind;
import com.contriblens.core.git.FileChange;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Quy tắc về nội dung commit: kích thước, số vùng, file cấm, file nhị phân lớn. */
public final class ContentRules {

    private ContentRules() {
    }

    interface PerCommit {
        void check(Commit c, String member, Subject subject);
    }

    /** Commit thường (không merge, không phải commit đầu tiên của repo) của người có mã thành viên. */
    static void eachChange(RuleContext ctx, PerCommit body) {
        for (Commit c : ctx.commits()) {
            String m = ctx.memberOf(c.author());
            if (m != null && !c.merge() && !c.parents().isEmpty()) {
                body.check(c, m, Subject.commit(c.sha()));
            }
        }
    }

    /**
     * Số dòng thêm và xóa có nghĩa của một commit: bỏ file bị bỏ qua (lock, build, sinh tự động…) và file dữ liệu.
     *
     * @param byFile nhận số dòng của từng file được tính
     */
    static int meaningfulLines(RuleContext ctx, Commit c, FileClassifier classifier, Map<String, Integer> byFile) {
        int lines = 0;
        for (FileChange f : c.changes()) {
            String content = f.newBlob() == null || f.binary() ? null : ctx.facts().read(f.newBlob());
            FileKind kind = classifier.classify(f.path(), f.binary(), content).kind();
            if (kind == FileKind.IGNORED || kind == FileKind.DATA) {
                continue;
            }
            lines += f.linesChanged();
            byFile.merge(f.path(), f.linesChanged(), Integer::sum);
        }
        return lines;
    }

    static String list(List<String> paths) {
        return paths.size() <= 5 ? String.join(", ", paths)
                : String.join(", ", paths.subList(0, 5)) + " và " + (paths.size() - 5) + " file khác";
    }

    static String size(long bytes) {
        double kb = bytes / 1024.0;
        return kb < 1024 ? String.format(Locale.ROOT, "%.0f KB", kb) : String.format(Locale.ROOT, "%.1f MB", kb / 1024);
    }

    /** {@code commit-size}: số dòng có nghĩa, sau bộ lọc file của lõi đóng góp và không tính dữ liệu mẫu. */
    public static final class Size implements Rule {
        private final FileClassifier classifier = new FileClassifier();

        public String type() {
            return "commit-size";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            int max = spec.integer("max_meaningful_lines");
            Pattern exempt = spec.string("exempt_message_pattern") == null ? null
                    : Pattern.compile(spec.string("exempt_message_pattern"));
            eachChange(ctx, (c, m, s) -> {
                if (exempt != null && TeamPatterns.find(exempt, c.subject())) {
                    return;
                }
                sink.opportunity(m, s);
                Map<String, Integer> byFile = new LinkedHashMap<>();
                int lines = meaningfulLines(ctx, c, classifier, byFile);
                if (lines > max) {
                    List<String> top = byFile.entrySet().stream()
                            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                            .limit(3).map(e -> e.getKey() + " (" + e.getValue() + ")").toList();
                    sink.finding(m, s, c.authoredAt(), "Commit sửa " + lines + " dòng có nghĩa (tối đa " + max + ")",
                            Map.of("lines", String.valueOf(lines), "max", String.valueOf(max), "largest", String.join(", ", top),
                                    "subject", c.subject()));
                }
            });
        }
    }

    /** {@code commit-mixed-concerns}: commit chạm từ {@code max_areas} vùng trở lên. */
    public static final class MixedConcerns implements Rule {
        public String type() {
            return "commit-mixed-concerns";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            Map<String, List<Pattern>> areas = new LinkedHashMap<>();
            spec.groups("areas").forEach((name, globs) -> areas.put(name, Globs.compile(globs)));
            int max = spec.integer("max_areas");
            eachChange(ctx, (c, m, s) -> {
                sink.opportunity(m, s);
                TreeSet<String> touched = new TreeSet<>();
                for (FileChange f : c.changes()) {
                    areas.forEach((name, globs) -> {
                        if (Globs.any(globs, f.path())) {
                            touched.add(name);
                        }
                    });
                }
                if (touched.size() >= max) {
                    sink.finding(m, s, c.authoredAt(), "Commit chạm " + touched.size() + " vùng: " + String.join(", ", touched),
                            Map.of("areas", String.join(", ", touched), "subject", c.subject()));
                }
            });
        }
    }

    /** {@code forbidden-path}: commit thêm file khớp mẫu cấm. */
    public static final class ForbiddenPath implements Rule {
        public String type() {
            return "forbidden-path";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            List<Pattern> globs = Globs.compile(spec.strings("patterns"));
            eachChange(ctx, (c, m, s) -> {
                sink.opportunity(m, s);
                List<String> hits = new ArrayList<>();
                for (FileChange f : c.changes()) {
                    boolean added = f.type() == FileChange.Type.ADD || f.type() == FileChange.Type.COPY
                            || f.type() == FileChange.Type.RENAME;
                    if (added && Globs.any(globs, f.newPath())) {
                        hits.add(f.newPath());
                    }
                }
                if (!hits.isEmpty()) {
                    hits.sort(Comparator.naturalOrder());
                    sink.finding(m, s, c.authoredAt(), "Commit thêm file cấm: " + list(hits),
                            Map.of("paths", String.join(", ", hits), "count", String.valueOf(hits.size())));
                }
            });
        }
    }

    /** {@code large-binary}: file nhị phân lớn hơn ngưỡng (ảnh, font trong thư mục tài nguyên có ngưỡng riêng). */
    public static final class LargeBinary implements Rule {
        public String type() {
            return "large-binary";
        }

        public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
            double max = spec.number("max_mb");
            double assetMax = spec.number("asset_max_mb");
            List<Pattern> assets = Globs.compile(spec.strings("asset_globs"));
            eachChange(ctx, (c, m, s) -> {
                sink.opportunity(m, s);
                List<String> hits = new ArrayList<>();
                for (FileChange f : c.changes()) {
                    if (!f.binary() || f.newBlob() == null) {
                        continue;
                    }
                    long bytes = ctx.facts().size(f.newBlob());
                    double limit = Globs.any(assets, f.newPath()) ? assetMax : max;
                    if (bytes / (1024.0 * 1024.0) > limit) {
                        hits.add(f.newPath() + " (" + size(bytes) + ")");
                    }
                }
                if (!hits.isEmpty()) {
                    sink.finding(m, s, c.authoredAt(), "Commit thêm file nhị phân lớn: " + list(hits),
                            Map.of("files", String.join(", ", hits)));
                }
            });
        }
    }
}
