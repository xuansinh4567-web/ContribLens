package com.contriblens.cli;

import com.contriblens.process.PolicyHistory;
import com.contriblens.process.policy.Presets;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

/**
 * Lệnh {@code demo}: tạo repo của một nhóm hư cấu để xem thử báo cáo mà không cần repo thật.
 * <p>
 * An viết phần lõi, Bình viết giao diện, Chi định dạng lại code và commit file lock, Dũng commit cẩu thả rồi im lặng.
 * Mọi lần chạy cho ra đúng các commit như nhau.
 */
final class DemoCommand {

    static final String USAGE = """
            Cách dùng: contriblens demo [thư mục]

            Tạo repo git của một nhóm bốn người hư cấu làm trong sáu tuần (mặc định ở contriblens-demo), để xem thử
            báo cáo khi chưa có repo thật. Thư mục phải chưa có hoặc đang trống.
            """;

    private static final PersonIdent AN = new PersonIdent("Lê An", "an@example.com");
    private static final PersonIdent BINH = new PersonIdent("Phạm Bình", "binh@example.com");
    private static final PersonIdent CHI = new PersonIdent("Vũ Chi", "chi@example.com");
    private static final PersonIdent DUNG = new PersonIdent("Hồ Dũng", "dung@example.com");
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String JAVA = "src/main/java/clinic/";
    private static final String WEB = "web/src/";

    private final Path dir;
    private final Git git;

    private DemoCommand(Path dir, Git git) {
        this.dir = dir;
        this.git = git;
    }

    static int run(List<String> args, PrintStream out, PrintStream err) {
        if (args.size() > 1 || !args.isEmpty() && args.get(0).startsWith("-")) {
            err.println("Lệnh demo chỉ nhận một thư mục.");
            err.print(USAGE);
            return 2;
        }
        Path dir = Path.of(args.isEmpty() ? "contriblens-demo" : args.get(0));
        try {
            if (Files.exists(dir)) {
                try (Stream<Path> files = Files.isDirectory(dir) ? Files.list(dir) : Stream.of(dir)) {
                    if (files.findAny().isPresent()) {
                        err.println(dir + " đã có nội dung. Chọn thư mục khác, hoặc tự xóa thư mục đó trước.");
                        return 2;
                    }
                }
            }
            create(dir);
        } catch (IOException | GitAPIException e) {
            err.println("Không tạo được repo mẫu: " + e.getMessage());
            return 1;
        }
        out.println("Đã tạo repo mẫu ở " + dir.toAbsolutePath().normalize() + " (nhóm hư cấu). Xem thử:");
        out.println("  contriblens analyze \"" + dir + "\" --with-process --out bao-cao");
        out.println("  contriblens weekly \"" + dir + "\" --week 2026-W42 --out ban-tin");
        return 0;
    }

    static void create(Path dir) throws IOException, GitAPIException {
        try (Git git = Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()) {
            var config = git.getRepository().getConfig();
            config.setBoolean("core", null, "autocrlf", false);
            config.save();
            new DemoCommand(dir, git).history();
        }
    }

    private void history() throws IOException, GitAPIException {
        // Tuần 1
        write(PolicyHistory.FILE, Presets.text(Presets.DEFAULT).orElseThrow());
        write("README.md", "# Đặt lịch phòng khám\n\nRepo mẫu của ContribLens. Nhóm và số liệu là hư cấu.\n");
        commit(AN, "2026-09-07T09:00", "chore: khởi tạo dự án và quy ước nhóm");
        branch("feature/dat-lich");
        add(JAVA, "Appointment.java");
        commit(AN, "2026-09-08T20:10", "feat: thêm lịch hẹn, hủy trước giờ khám 2 tiếng");
        add(JAVA, "AppointmentService.java");
        commit(AN, "2026-09-10T21:30", "feat: đặt lịch và tìm giờ còn trống");
        merge("feature/dat-lich", AN, "2026-09-11T19:00");

        // Tuần 2: Dũng commit thẳng lên main
        branch("feature/form-dat-lich");
        add(WEB, "BookingForm.jsx");
        commit(BINH, "2026-09-15T20:45", "feat: form đặt lịch theo giờ còn trống");
        add(WEB, "booking.css");
        commit(BINH, "2026-09-16T22:00", "feat: giao diện form đặt lịch");
        merge("feature/form-dat-lich", BINH, "2026-09-17T18:20");
        add(JAVA, "DoctorService.java");
        commit(DUNG, "2026-09-18T23:50", "update");

        // Tuần 3: Dũng để lộ mật khẩu
        branch("feature/tinh-phi");
        add(JAVA, "FeeCalculator.java");
        commit(AN, "2026-09-22T20:00", "feat: tính phí khám theo tuổi, giờ và bảo hiểm");
        add("src/test/java/clinic/", "FeeCalculatorTest.java");
        commit(AN, "2026-09-23T21:15", "test: phí ngày thường, chủ nhật và bảo hiểm");
        merge("feature/tinh-phi", AN, "2026-09-24T19:30");
        write("src/main/resources/application.properties", "spring.datasource.url=jdbc:postgresql://localhost/clinic\n"
                + "spring.datasource.username=clinic\nspring.datasource.pass" + "word=PhongKham2026xyz\n");
        commit(DUNG, "2026-09-25T23:58", "fix");

        // Tuần 4
        branch("feature/danh-sach-lich");
        add(WEB, "AppointmentList.jsx");
        commit(BINH, "2026-09-29T21:00", "feat: danh sách lịch hẹn, tìm theo bệnh nhân");
        merge("feature/danh-sach-lich", BINH, "2026-09-30T18:00");
        branch("chi");
        add(JAVA, "PatientDto.java");
        commit(CHI, "2026-10-01T22:10", "feat: thêm hồ sơ bệnh nhân");
        write("docs/hướng dẫn chạy.md", "# Chạy thử\n\nMở hai cửa sổ dòng lệnh.\n\n- Máy chủ: `mvn spring-boot:run`\n"
                + "- Giao diện: `npm run dev` trong thư mục `web`\n");
        commit(CHI, "2026-10-01T22:50", "docs: hướng dẫn chạy dự án");
        write("web/package-lock.json", lockFile());
        commit(CHI, "2026-10-02T22:30", "npm install");
        merge("chi", CHI, "2026-10-02T22:40");

        // Tuần 5: Chi định dạng lại mọi file
        branch("feature/hang-cho");
        add(JAVA, "WaitingList.java");
        commit(AN, "2026-10-06T20:20", "feat: hàng chờ khi bác sĩ kín lịch");
        merge("feature/hang-cho", AN, "2026-10-07T19:10");
        reformat();
        commit(CHI, "2026-10-08T23:20", "format code");

        // Tuần 6: Dũng im lặng tuần thứ hai
        branch("feature/nhac-lich");
        add(JAVA, "ReminderJob.java");
        commit(AN, "2026-10-13T20:40", "feat: nhắc lịch khám trước 24 giờ");
        merge("feature/nhac-lich", AN, "2026-10-14T19:00");
        branch("fix/loi-form");
        Path form = dir.resolve(WEB + "BookingForm.jsx");
        Files.writeString(form, Files.readString(form).replace("setError(e.message);",
                "setError(e.message || \"Không đặt được lịch, thử lại sau\");\n\t\t\tsetSlots(slots.filter((s) => s !== slot));"));
        commit(BINH, "2026-10-15T21:05", "fix: bỏ giờ vừa bị người khác đặt khỏi danh sách");
        merge("fix/loi-form", BINH, "2026-10-16T18:30");
    }

    /** Đổi thụt lề từ dấu cách sang tab ở mọi file code: nhiều dòng thay đổi, không có gì mới. */
    private void reformat() throws IOException {
        for (String root : List.of("src", "web/src")) {
            try (Stream<Path> files = Files.walk(dir.resolve(root))) {
                for (Path f : files.filter(p -> p.toString().matches(".*\\.(java|jsx|css)")).toList()) {
                    String indent = f.toString().endsWith(".java") ? "    " : "  ";
                    StringBuilder text = new StringBuilder();
                    for (String line : Files.readAllLines(f)) {
                        int depth = 0;
                        while (line.startsWith(indent, depth * indent.length())) {
                            depth++;
                        }
                        text.append("\t".repeat(depth)).append(line.substring(depth * indent.length())).append('\n');
                    }
                    Files.writeString(f, text);
                }
            }
        }
    }

    private static String lockFile() {
        StringBuilder s = new StringBuilder("{\n  \"name\": \"clinic-web\",\n  \"lockfileVersion\": 3,\n  \"packages\": {\n");
        for (int i = 1; i <= 400; i++) {
            s.append("    \"node_modules/goi-").append(i).append("\": {\n      \"version\": \"1.").append(i % 20)
                    .append(".0\",\n      \"license\": \"MIT\"\n    }").append(i < 400 ? ",\n" : "\n");
        }
        return s.append("  }\n}\n").toString();
    }

    private void add(String folder, String name) throws IOException {
        try (InputStream in = DemoCommand.class.getResourceAsStream("demo/" + name)) {
            write(folder + name, new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n"));
        }
    }

    private void write(String path, String text) throws IOException {
        Path f = dir.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text);
    }

    private void branch(String name) throws GitAPIException {
        git.checkout().setCreateBranch(true).setName(name).call();
    }

    private void commit(PersonIdent who, String at, String message) throws GitAPIException {
        PersonIdent when = new PersonIdent(who, LocalDateTime.parse(at).atZone(ZONE).toInstant(), ZONE);
        git.add().addFilepattern(".").call();
        git.commit().setAuthor(when).setCommitter(when).setMessage(message).setSign(false).call();
    }

    private void merge(String branch, PersonIdent who, String at) throws IOException, GitAPIException {
        git.checkout().setName("main").call();
        git.merge().include(git.getRepository().resolve(branch)).setFastForward(MergeCommand.FastForwardMode.NO_FF)
                .setCommit(false).call();
        commit(who, at, "Merge branch '" + branch + "'");
    }
}
