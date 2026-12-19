package com.contriblens.core.identity;

import com.contriblens.core.git.Person;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận ra trợ lý AI qua dấu vết chúng tự ghi vào commit: tác giả hoặc đồng tác giả là AI,
 * hay dòng "Generated with …" trong commit message. Không có dấu vết thì không biết được:
 * code AI viết mà người commit đã xóa dấu vết trông y như code viết tay.
 */
public final class AiAgents {

    /** Một mẫu nhận ra trợ lý AI từ tên hoặc email. */
    private record Rule(String agent, Pattern pattern) {
    }

    private static final List<Rule> IDENTITIES = List.of(
            new Rule("Claude", Pattern.compile("\\bclaude\\b|@anthropic\\.com$")),
            new Rule("GitHub Copilot", Pattern.compile("copilot")),
            new Rule("Cursor", Pattern.compile("cursoragent@cursor\\.com|^cursor agent$")),
            new Rule("Devin", Pattern.compile("devin-ai-integration")),
            new Rule("OpenAI Codex", Pattern.compile("\\bcodex\\b|@openai\\.com$|chatgpt")),
            new Rule("Gemini", Pattern.compile("\\bgemini\\b|gemini-code-assist")),
            new Rule("Amazon Q", Pattern.compile("amazon-q-developer|\\bamazon q\\b")),
            new Rule("Jules", Pattern.compile("google-labs-jules")));

    private static final Pattern GENERATED = Pattern.compile(
            "(?i)generated (?:with|by|using) \\[?(claude(?: code)?|copilot|cursor|codex|gemini|chatgpt|aider|devin|windsurf|jules)");

    private static final Pattern AIDER_AUTHOR = Pattern.compile("(?i)\\(aider\\)\\s*$");

    private AiAgents() {
    }

    /** Tên trợ lý AI nếu danh tính này là một trợ lý AI (vd. "Claude Opus 4.7 &lt;noreply@anthropic.com&gt;"). */
    public static Optional<String> agentOf(Person p) {
        String name = p.name().toLowerCase(Locale.ROOT).strip();
        String email = p.email().toLowerCase(Locale.ROOT).strip();
        for (Rule r : IDENTITIES) {
            if (r.pattern().matcher(name).find() || r.pattern().matcher(email).find()) {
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
        if (AIDER_AUTHOR.matcher(author.name()).find()) {
            agents.add("Aider");
        }
        Matcher m = GENERATED.matcher(message == null ? "" : message);
        while (m.find()) {
            agents.add(canonical(m.group(1)));
        }
        return agents;
    }

    private static String canonical(String tool) {
        String t = tool.toLowerCase(Locale.ROOT);
        if (t.startsWith("claude")) return "Claude";
        if (t.equals("copilot")) return "GitHub Copilot";
        if (t.equals("codex") || t.equals("chatgpt")) return "OpenAI Codex";
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    /** File cấu hình cho trợ lý AI: dấu hiệu gián tiếp rằng nhóm có dùng AI khi viết code. */
    private static final Pattern CONFIG = Pattern.compile(
            "(?i)(^|/)(claude\\.md|agents\\.md|gemini\\.md|\\.cursorrules|\\.windsurfrules|copilot-instructions\\.md)$"
                    + "|(^|/)(\\.claude|\\.agents|\\.cursor|\\.windsurf|\\.codex|\\.aider[^/]*)/");

    /** Phần gốc của đường dẫn cấu hình AI (vd. {@code .agents/} hay {@code CLAUDE.md}), hoặc rỗng. */
    public static Optional<String> configRoot(String path) {
        Matcher m = CONFIG.matcher(path);
        if (!m.find()) {
            return Optional.empty();
        }
        String hit = m.group(2) != null ? m.group(2) : m.group(4) + "/";
        return Optional.of(path.substring(0, m.start()) + (m.start() > 0 ? "/" : "") + hit);
    }
}
