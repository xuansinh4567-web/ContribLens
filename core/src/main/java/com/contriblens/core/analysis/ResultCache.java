package com.contriblens.core.analysis;

import com.contriblens.core.ast.ChangeUnit;
import com.contriblens.core.ast.FileDiff;
import com.contriblens.core.ast.MethodBody;
import com.contriblens.core.ast.Renames;
import com.contriblens.core.ast.UnitKind;
import com.contriblens.core.git.Person;
import com.contriblens.core.refactoring.RefactoringDetector;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Lưu kết quả tốn thời gian để lần chạy sau dùng lại: diff cây cú pháp theo cặp blob, kết quả RefactoringMiner theo
 * nội dung các file của commit, git blame theo commit đầu nhánh. Khóa là mã nội dung (blob id) nên vẫn đúng khi lịch sử
 * có thêm commit: lần sau chỉ phải diff những gì mới.
 * <p>
 * File cache nằm ngoài repo được phân tích (mặc định {@code ~/.contriblens/cache}), để không ai đưa sẵn kết quả giả
 * vào repo nộp cho giảng viên. Định dạng nhị phân tự viết, không dùng Java serialization: file hỏng hay bị sửa tay chỉ
 * làm mất cache, không chạy được code lạ. Cache bị bỏ khi phiên bản thuật toán hoặc bản build thay đổi.
 */
final class ResultCache {

    private static final int MAGIC = 0x434C4331; // "CLC1"
    /** Dấu vân tay của code đang chạy: cache của bản build khác không được dùng. */
    private static final String BUILD = build();

    /**
     * Blame của một file.
     *
     * @param code file là code: {@code surviving} đã được tính
     */
    record BlameCounts(Map<Person, Long> lines, Map<Person, Long> surviving, boolean code) {
    }

    private final Path file;
    private final Map<String, FileDiff> diffs = new ConcurrentHashMap<>();
    private final Map<String, RefactoringDetector.Result> refactorings = new ConcurrentHashMap<>();
    private final Map<String, BlameCounts> blames = new ConcurrentHashMap<>();
    private final AtomicInteger hits = new AtomicInteger();
    private final AtomicInteger misses = new AtomicInteger();
    private volatile boolean dirty;
    private String loadError;

    private ResultCache(Path file) {
        this.file = file;
    }

    /** Cache không lưu gì: mọi kết quả đều được tính lại. */
    static ResultCache disabled() {
        return new ResultCache(null);
    }

    /** Mở cache của repo {@code repoDir} trong thư mục {@code dir}; file hỏng hay của bản build khác bị bỏ qua. */
    static ResultCache open(Path dir, Path repoDir) {
        ResultCache cache = new ResultCache(dir.resolve(sha1(repoDir.toAbsolutePath().normalize().toString())
                .substring(0, 16) + ".bin"));
        if (Files.isRegularFile(cache.file)) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(cache.file), 1 << 16))) {
                cache.read(in);
            } catch (IOException | RuntimeException e) {
                cache.diffs.clear();
                cache.refactorings.clear();
                cache.blames.clear();
                cache.loadError = e.toString();
            }
        }
        return cache;
    }

    boolean enabled() {
        return file != null;
    }

    Path file() {
        return file;
    }

    /** Lỗi khi đọc file cache (cache khi đó bị bỏ), hoặc {@code null}. */
    String loadError() {
        return loadError;
    }

    int hits() {
        return hits.get();
    }

    int misses() {
        return misses.get();
    }

    FileDiff diff(String key, Supplier<FileDiff> compute) {
        return get(diffs, key, compute);
    }

    RefactoringDetector.Result refactorings(String key, Supplier<RefactoringDetector.Result> compute) {
        return get(refactorings, key, compute);
    }

    BlameCounts blame(String key) {
        return file == null ? null : blames.get(key);
    }

    void putBlame(String key, BlameCounts counts) {
        if (file != null) {
            blames.put(key, counts);
            dirty = true;
        }
    }

    private <T> T get(Map<String, T> map, String key, Supplier<T> compute) {
        if (file == null) {
            return compute.get();
        }
        T value = map.get(key);
        if (value != null) {
            hits.incrementAndGet();
            return value;
        }
        misses.incrementAndGet();
        value = compute.get();
        map.put(key, value);
        dirty = true;
        return value;
    }

    /** Khóa của diff một file. {@code oldBlob} là {@code null} khi so với file rỗng. */
    static String diffKey(String language, boolean test, String oldBlob, String newBlob, Renames renames) {
        return language + '|' + test + '|' + oldBlob + '|' + newBlob + '|'
                + (renames.isEmpty() ? "-" : sha1(renames.key()));
    }

    /** Khóa của RefactoringMiner cho một commit: đường dẫn và blob của các file Java trước và sau. */
    static String refactoringKey(Map<String, String> beforeBlobs, Map<String, String> afterBlobs) {
        return sha1(new java.util.TreeMap<>(beforeBlobs) + "\n" + new java.util.TreeMap<>(afterBlobs));
    }

    static String blameKey(String head, String path) {
        return head + '|' + path;
    }

    /**
     * Ghi cache nếu có kết quả mới. Blame của commit đầu nhánh khác {@code head} bị bỏ: nó không còn dùng lại được.
     */
    void save(String head) throws IOException {
        if (file == null || !dirty) {
            return;
        }
        blames.keySet().removeIf(k -> !k.startsWith(head + '|'));
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {
                write(out);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        dirty = false;
    }

    // ---- Định dạng file ----

    private void write(DataOutputStream out) throws IOException {
        Strings s = new Strings();
        out.writeInt(MAGIC);
        s.write(out, BUILD);
        out.writeInt(diffs.size());
        for (var e : diffs.entrySet()) {
            s.write(out, e.getKey());
            writeDiff(out, s, e.getValue());
        }
        out.writeInt(refactorings.size());
        for (var e : refactorings.entrySet()) {
            s.write(out, e.getKey());
            RefactoringDetector.Result r = e.getValue();
            out.writeInt(r.refactorings().size());
            for (String d : r.refactorings()) {
                s.write(out, d);
            }
            out.writeInt(r.creditable());
            List<Renames.Pair> pairs = r.renames().pairs();
            out.writeInt(pairs.size());
            for (Renames.Pair p : pairs) {
                s.write(out, p.before());
                s.write(out, p.after());
            }
            s.write(out, r.error());
        }
        out.writeInt(blames.size());
        for (var e : blames.entrySet()) {
            s.write(out, e.getKey());
            BlameCounts b = e.getValue();
            writeCounts(out, s, b.lines());
            writeCounts(out, s, b.surviving());
            out.writeBoolean(b.code());
        }
    }

    private void read(DataInputStream in) throws IOException {
        Strings s = new Strings();
        if (in.readInt() != MAGIC || !BUILD.equals(s.read(in))) {
            return; // bản build khác: bỏ cả file, lần ghi sau sẽ thay
        }
        for (int i = in.readInt(); i > 0; i--) {
            diffs.put(s.read(in), readDiff(in, s));
        }
        for (int i = in.readInt(); i > 0; i--) {
            String key = s.read(in);
            List<String> descriptions = new ArrayList<>();
            for (int k = in.readInt(); k > 0; k--) {
                descriptions.add(s.read(in));
            }
            int creditable = in.readInt();
            List<Renames.Pair> pairs = new ArrayList<>();
            for (int k = in.readInt(); k > 0; k--) {
                pairs.add(new Renames.Pair(s.read(in), s.read(in)));
            }
            String error = s.read(in);
            refactorings.put(key, new RefactoringDetector.Result(List.copyOf(descriptions), creditable,
                    pairs.isEmpty() ? Renames.NONE : new Renames(pairs), error));
        }
        for (int i = in.readInt(); i > 0; i--) {
            String key = s.read(in);
            Map<Person, Long> lines = readCounts(in, s);
            Map<Person, Long> surviving = readCounts(in, s);
            blames.put(key, new BlameCounts(lines, surviving, in.readBoolean()));
        }
    }

    private static void writeDiff(DataOutputStream out, Strings s, FileDiff d) throws IOException {
        out.writeInt(d.units().size());
        for (ChangeUnit u : d.units()) {
            out.writeByte(u.kind().ordinal());
            s.write(out, u.nodeType());
            s.write(out, u.owner());
            out.writeBoolean(u.deleted());
        }
        out.writeInt(d.moves());
        out.writeBoolean(d.parseFailed());
        writeMethods(out, s, d.addedMethods());
        writeMethods(out, s, d.removedMethods());
    }

    private static FileDiff readDiff(DataInputStream in, Strings s) throws IOException {
        UnitKind[] kinds = UnitKind.values();
        List<ChangeUnit> units = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) {
            units.add(new ChangeUnit(kinds[in.readByte()], s.read(in), s.read(in), in.readBoolean()));
        }
        int moves = in.readInt();
        boolean parseFailed = in.readBoolean();
        return new FileDiff(units, moves, parseFailed, readMethods(in, s), readMethods(in, s));
    }

    private static void writeMethods(DataOutputStream out, Strings s, List<MethodBody> methods) throws IOException {
        out.writeInt(methods.size());
        for (MethodBody m : methods) {
            s.write(out, m.owner());
            out.writeLong(m.hash());
            out.writeInt(m.statements());
        }
    }

    private static List<MethodBody> readMethods(DataInputStream in, Strings s) throws IOException {
        List<MethodBody> methods = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) {
            methods.add(new MethodBody(s.read(in), in.readLong(), in.readInt()));
        }
        return methods;
    }

    private static void writeCounts(DataOutputStream out, Strings s, Map<Person, Long> counts) throws IOException {
        out.writeInt(counts.size());
        for (var e : counts.entrySet()) {
            s.write(out, e.getKey().name());
            s.write(out, e.getKey().email());
            out.writeLong(e.getValue());
        }
    }

    private static Map<Person, Long> readCounts(DataInputStream in, Strings s) throws IOException {
        Map<Person, Long> counts = new LinkedHashMap<>();
        for (int n = in.readInt(); n > 0; n--) {
            counts.put(new Person(s.read(in), s.read(in)), in.readLong());
        }
        return counts;
    }

    /** Mỗi chuỗi chỉ ghi một lần; lần sau ghi số thứ tự của nó (tên loại nút, tên hàm lặp lại rất nhiều). */
    private static final class Strings {
        private final Map<String, Integer> index = new HashMap<>();
        private final List<String> table = new ArrayList<>();

        void write(DataOutputStream out, String value) throws IOException {
            if (value == null) {
                out.writeInt(-2);
                return;
            }
            Integer i = index.get(value);
            if (i != null) {
                out.writeInt(i);
                return;
            }
            index.put(value, index.size());
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            out.writeInt(-1);
            out.writeInt(bytes.length);
            out.write(bytes);
        }

        String read(DataInputStream in) throws IOException {
            int i = in.readInt();
            if (i == -2) {
                return null;
            }
            if (i >= 0) {
                return table.get(i);
            }
            int length = in.readInt();
            if (length < 0 || length > 1 << 26) {
                throw new IOException("chuỗi hỏng trong file cache");
            }
            byte[] bytes = in.readNBytes(length);
            if (bytes.length != length) {
                throw new IOException("file cache bị cắt");
            }
            String value = new String(bytes, StandardCharsets.UTF_8);
            table.add(value);
            return value;
        }
    }

    // ---- Tiện ích ----

    static String sha1(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Phiên bản thuật toán cộng dấu vân tay của file jar đang chạy (kích thước, thời điểm sửa). Khi chạy từ thư mục class
     * (lúc phát triển, khi test) thì là một giá trị ngẫu nhiên cho mỗi lần chạy JVM: cache chỉ dùng lại được trong cùng
     * một lần chạy, không bao giờ dùng kết quả của code cũ.
     */
    private static String build() {
        String code = UUID.randomUUID().toString();
        try {
            var source = ResultCache.class.getProtectionDomain().getCodeSource();
            if (source != null) {
                Path p = Path.of(source.getLocation().toURI());
                if (Files.isRegularFile(p)) {
                    code = Files.size(p) + "-" + Files.getLastModifiedTime(p).toMillis();
                }
            }
        } catch (IOException | URISyntaxException | RuntimeException e) {
            // giữ giá trị ngẫu nhiên
        }
        return AnalysisReport.ALGORITHM_VERSION + "/" + code;
    }
}
