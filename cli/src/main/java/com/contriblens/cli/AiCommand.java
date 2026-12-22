package com.contriblens.cli;

import com.contriblens.process.AiDecision;
import com.contriblens.process.AiReview;
import com.contriblens.process.Subject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lệnh {@code ai}: người duyệt xem các kết luận của AI trong {@code process.json} rồi xác nhận hoặc bác bỏ. */
final class AiCommand {

    static final String USAGE = """
            Cách dùng:
              contriblens ai list [--report <process.json>]
                                    liệt kê kết luận của AI chưa có người quyết định
              contriblens ai confirm --rule <mã> --subject <commit | số PR> --by "<tên>" [--note "<ghi chú>"]
              contriblens ai reject  --rule <mã> --subject <commit | số PR> --by "<tên>" [--note "<ghi chú>"]
                                    đồng ý hoặc không đồng ý với AI

            Tùy chọn:
              --report <file>       báo cáo process.json (mặc định: contriblens-report/process.json)
              --member <mã>         khi một pull request có nhiều người review
              --file <file>         nơi lưu quyết định (mặc định: .contriblens-ai-reviews.json trong thư mục hiện tại)

            Commit file quyết định vào repo để có hiệu lực: lần chạy sau tính các mục đó vào tỉ lệ tuân thủ.
            """;

    private AiCommand() {
    }

    static int run(List<String> args, PrintStream out, PrintStream err) {
        if (args.isEmpty() || !List.of("list", "confirm", "reject").contains(args.get(0))) {
            err.print(USAGE);
            return 2;
        }
        Map<String, String> o = new HashMap<>(Map.of("--report", "contriblens-report/process.json", "--file", AiDecision.FILE));
        try {
            for (int i = 1; i < args.size(); i++) {
                String a = args.get(i);
                if (!List.of("--report", "--file", "--rule", "--subject", "--by", "--note", "--member").contains(a)) {
                    throw new IllegalArgumentException("Tùy chọn không hợp lệ: " + a);
                }
                o.put(a, ProcessCommand.value(args, ++i, a));
            }
            Path report = Path.of(o.get("--report"));
            if (!Files.isRegularFile(report)) {
                throw new IllegalArgumentException("Không thấy " + report + ". Chạy contriblens process trước, hoặc dùng --report.");
            }
            ObjectMapper mapper = new ObjectMapper();
            List<AiReview> reviews = new ArrayList<>();
            for (JsonNode n : mapper.readTree(report.toFile()).path("aiReviews")) {
                reviews.add(mapper.treeToValue(n, AiReview.class));
            }
            Path file = Path.of(o.get("--file"));
            List<AiDecision> decisions = new ArrayList<>(Files.isRegularFile(file)
                    ? AiDecision.parse(Files.readString(file, StandardCharsets.UTF_8)) : List.of());
            return args.get(0).equals("list") ? list(reviews, decisions, out)
                    : decide(args.get(0).equals("confirm"), o, reviews, decisions, file, out);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Lỗi: " + e.getMessage());
            return 1;
        }
    }

    private static int list(List<AiReview> reviews, List<AiDecision> decisions, PrintStream out) {
        int n = 0;
        for (AiReview r : reviews) {
            if ("uncertain".equals(r.verdict()) || decisions.stream().anyMatch(d -> d.covers(r))) {
                continue;
            }
            n++;
            out.println(r.ruleId() + "  " + subject(r.subject()) + "  " + ("fail".equals(r.verdict()) ? "AI: chưa đạt" : "AI: đạt")
                    + (r.reason().isBlank() ? "" : "  " + r.reason()));
            r.quotes().forEach(q -> out.println("    “" + q + "”"));
        }
        out.println(n == 0 ? "Không còn kết luận nào của AI chờ quyết định." : n + " kết luận chờ quyết định.");
        accuracy(decisions, out);
        return 0;
    }

    private static int decide(boolean confirm, Map<String, String> o, List<AiReview> reviews, List<AiDecision> decisions, Path file,
                              PrintStream out) throws IOException {
        for (String need : List.of("--rule", "--subject", "--by")) {
            if (o.getOrDefault(need, "").isBlank()) {
                throw new IllegalArgumentException("Thiếu " + need);
            }
        }
        String subject = o.get("--subject").replaceFirst("^#", "").toLowerCase(Locale.ROOT);
        List<AiReview> found = reviews.stream().filter(r -> r.ruleId().equals(o.get("--rule")))
                .filter(r -> r.subject().kind() == Subject.Kind.COMMIT ? subject.length() >= 7 && r.subject().id().startsWith(subject)
                        : r.subject().id().equals(subject))
                .filter(r -> o.get("--member") == null || o.get("--member").equals(r.memberId())).toList();
        if (found.size() != 1) {
            throw new IllegalArgumentException(found.isEmpty() ? "Không thấy kết luận nào của AI khớp (mã commit cần ít nhất 7 ký tự)."
                    : "Có " + found.size() + " kết luận khớp, thêm --member: "
                            + String.join(", ", found.stream().map(AiReview::memberId).toList()));
        }
        AiReview r = found.get(0);
        if ("uncertain".equals(r.verdict())) {
            throw new IllegalArgumentException("AI không kết luận mục này nên không có gì để xác nhận hay bác bỏ.");
        }
        decisions.removeIf(d -> d.sameItem(r));
        AiDecision d = new AiDecision(r.ruleId(), r.subject(), r.memberId(), r.at(), r.verdict(), r.reason(), confirm,
                o.get("--by").strip(), o.get("--note"));
        decisions.add(d);
        Files.writeString(file, AiDecision.write(decisions), StandardCharsets.UTF_8);
        out.println(r.ruleId() + " " + subject(r.subject()) + ": " + (d.violation() ? "chưa đạt" : "đạt") + " (" + d.by()
                + (confirm ? " đồng ý" : " không đồng ý") + " với AI).");
        accuracy(decisions, out);
        out.println("Commit " + file + " vào repo để có hiệu lực.");
        return 0;
    }

    /** Tỉ lệ AI đúng theo người duyệt. Chỉ tính các mục đã xem nên không đại diện cho mọi kết luận. */
    private static void accuracy(List<AiDecision> decisions, PrintStream out) {
        if (!decisions.isEmpty()) {
            out.println("Tới nay người duyệt đồng ý với AI " + decisions.stream().filter(AiDecision::confirmed).count() + "/"
                    + decisions.size() + " mục đã xem.");
        }
    }

    private static String subject(Subject s) {
        return s.kind() == Subject.Kind.COMMIT ? "commit " + s.id().substring(0, 7) : "PR #" + s.id();
    }
}
