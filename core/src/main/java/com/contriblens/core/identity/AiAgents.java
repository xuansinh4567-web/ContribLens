package com.contriblens.core.identity;

import com.contriblens.core.git.Person;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Nhận ra trợ lý AI qua dấu vết chúng tự ghi vào repo: tác giả hoặc đồng tác giả là AI, dòng "Generated with …" trong
 * commit message, file cấu hình của trợ lý. Không có dấu vết thì không biết được: code AI viết mà người commit đã xóa
 * dấu vết trông y như code viết tay.
 * <p>
 * Danh sách trợ lý và mẫu nhận diện nằm trong file tài nguyên {@code ai-agents.txt} cùng thư mục với lớp này, để thêm
 * trợ lý mới không phải sửa code.
 */
public final class AiAgents {

    /** File cấu hình AI tìm thấy: gốc của nó (file, hay thư mục kết thúc bằng {@code /}) và trợ lý dùng nó. */
    public record ConfigRoot(String path, String agent) {
    }

    enum Kind { IDENTITY, AUTHOR_NAME, MESSAGE, CONFIG_FILE, CONFIG_DIR }

    /** Một dòng của {@code ai-agents.txt}. */
    record Rule(Kind kind, String agent, Pattern pattern) {
    }

    private static final List<Rule> RULES = parse(resource());

    private AiAgents() {
    }

    /** Tên trợ lý AI nếu danh tính này là một trợ lý AI (vd. "Claude Opus 4.7 &lt;noreply@anthropic.com&gt;"). */
    public static Optional<String> agentOf(Person p) {
        String name = p.name().strip();
        String email = p.email().strip();
        for (Rule r : RULES) {
            if (r.kind() == Kind.IDENTITY && (r.pattern().matcher(name).find() || r.pattern().matcher(email).find())) {
                return Optional.of(r.agent());
            }
        }
        return Optional.empty();
    }

    /**
     * Mọi trợ lý AI có dấu vết trong một commit: tác giả, đồng tác giả, dòng "Generated with …",
     * hay tên tác giả có hậu tố "(aider)".
     */
    public static Set<String> inCommit(Person author, List<Person> coAuthors, String message) {
        Set<String> agents = new LinkedHashSet<>();
        agentOf(author).ifPresent(agents::add);
        coAuthors.forEach(c -> agentOf(c).ifPresent(agents::add));
        String text = message == null ? "" : message;
        for (Rule r : RULES) {
            if (r.kind() == Kind.AUTHOR_NAME && r.pattern().matcher(author.name()).find()
                    || r.kind() == Kind.MESSAGE && r.pattern().matcher(text).find()) {
                agents.add(r.agent());
            }
        }
        return agents;
    }

    /** Phần gốc của đường dẫn cấu hình AI (vd. {@code .agents/} hay {@code CLAUDE.md}), hoặc rỗng. */
    public static Optional<String> configRoot(String path) {
        return config(path).map(ConfigRoot::path);
    }

    /**
     * File cấu hình AI chứa đường dẫn {@code path}: thư mục cấu hình gần gốc repo nhất trên đường dẫn, hoặc chính file
     * nếu tên file là tên file cấu hình.
     */
    public static Optional<ConfigRoot> config(String path) {
        String[] parts = path.split("/");
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            prefix.append(parts[i]).append('/');
            Optional<String> agent = match(Kind.CONFIG_DIR, parts[i]);
            if (agent.isPresent()) {
                return Optional.of(new ConfigRoot(prefix.toString(), agent.get()));
            }
        }
        return match(Kind.CONFIG_FILE, parts[parts.length - 1]).map(agent -> new ConfigRoot(path, agent));
    }

    private static Optional<String> match(Kind kind, String name) {
        for (Rule r : RULES) {
            if (r.kind() == kind && r.pattern().matcher(name).matches()) {
                return Optional.of(r.agent());
            }
        }
        return Optional.empty();
    }

    private static String resource() {
        try (InputStream in = AiAgents.class.getResourceAsStream("ai-agents.txt")) {
            if (in == null) {
                throw new IllegalStateException("Thiếu file tài nguyên ai-agents.txt");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Đọc danh sách quy tắc; dòng sai làm hỏng cả file, kèm số dòng, để không âm thầm mất một mẫu. */
    static List<Rule> parse(String text) {
        List<Rule> rules = new ArrayList<>();
        String[] lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\\s*\\|\\s*", 3);
            if (f.length < 3 || f[1].isEmpty() || f[2].isEmpty()) {
                throw new IllegalArgumentException("ai-agents.txt dòng " + (i + 1) + ": cần \"loại | tên trợ lý | mẫu\"");
            }
            Kind kind;
            try {
                kind = Kind.valueOf(f[0].toUpperCase(Locale.ROOT).replace('-', '_'));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("ai-agents.txt dòng " + (i + 1) + ": loại không hợp lệ: " + f[0]);
            }
            String pattern = kind == Kind.CONFIG_FILE || kind == Kind.CONFIG_DIR ? glob(f[2]) : f[2];
            try {
                rules.add(new Rule(kind, f[1], Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)));
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("ai-agents.txt dòng " + (i + 1) + ": mẫu sai: " + e.getDescription());
            }
        }
        return List.copyOf(rules);
    }

    /** Tên có {@code *} thành biểu thức chính quy khớp cả tên. */
    private static String glob(String name) {
        return String.join(".*", Arrays.stream(name.split("\\*", -1)).map(Pattern::quote).toList());
    }
}
