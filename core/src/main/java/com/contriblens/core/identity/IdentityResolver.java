package com.contriblens.core.identity;

import com.contriblens.core.git.Person;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Gộp các danh tính trong commit (tên + email) thành thành viên, theo thứ tự ưu tiên:
 * <ol>
 *   <li>khai báo trong {@link Aliases};</li>
 *   <li>tài khoản GitHub lấy từ email ẩn {@code …@users.noreply.github.com};</li>
 *   <li>email (không phân biệt hoa thường);</li>
 *   <li>nếu bật {@code mergeByName}: những danh tính chưa được khai báo có cùng tên
 *       (bỏ dấu tiếng Việt, không phân biệt hoa thường) được gộp làm một.</li>
 * </ol>
 * Mọi lần gộp theo tên đều được ghi vào {@link #notes()} để người dùng kiểm tra lại.
 */
public final class IdentityResolver {

    private final Map<Person, Member> byPerson = new HashMap<>();
    private final Map<Member, Set<Person>> identities = new LinkedHashMap<>();
    private final Map<String, Member> byLogin = new HashMap<>();
    private final List<String> notes = new ArrayList<>();
    private Aliases aliases = Aliases.empty();

    private IdentityResolver() {
    }

    /**
     * @param people mọi danh tính xuất hiện, kể cả lặp lại (số lần xuất hiện quyết định tên hiển thị)
     */
    public static IdentityResolver build(Collection<Person> people, Aliases aliases, boolean mergeByName) {
        IdentityResolver r = new IdentityResolver();
        r.aliases = aliases;

        Map<Person, Integer> frequency = new LinkedHashMap<>();
        for (Person p : people) {
            frequency.merge(p, 1, Integer::sum);
        }

        // Bước 1–3: khóa ban đầu của từng danh tính.
        Map<Person, String> keyOf = new LinkedHashMap<>();
        Map<String, Boolean> declared = new HashMap<>();
        for (Person p : frequency.keySet()) {
            Optional<String> alias = aliases.memberFor(p);
            Optional<String> agent = AiAgents.agentOf(p);
            String key;
            if (agent.isPresent() && alias.isEmpty()) {
                key = "ai:" + agent.get(); // mọi phiên bản của cùng một trợ lý là một
            } else if (alias.isPresent()) {
                key = "alias:" + alias.get();
            } else {
                String email = p.email().toLowerCase(Locale.ROOT);
                key = GitHubLogin.of(email).map(l -> "@" + l)
                        .orElse(email.isEmpty() ? "name:" + normalizeName(p.name()) : email);
            }
            keyOf.put(p, key);
            declared.put(key, alias.isPresent());
        }

        // Bước 4: gộp các khóa chưa khai báo có cùng tên.
        Map<String, String> parent = new HashMap<>();
        if (mergeByName) {
            Map<String, String> firstKeyByName = new HashMap<>();
            for (Person p : frequency.keySet()) {
                String key = keyOf.get(p);
                String name = normalizeName(p.name());
                if (declared.get(key) || name.isEmpty() || key.startsWith("ai:")) {
                    continue;
                }
                String first = firstKeyByName.putIfAbsent(name, key);
                if (first != null && !find(parent, first).equals(find(parent, key))) {
                    parent.put(find(parent, key), find(parent, first));
                    r.notes.add("Gộp theo tên \"" + p.name() + "\": " + first + " và " + key);
                }
            }
        }

        // Nhóm danh tính theo khóa gốc, chọn tên hiển thị.
        Map<String, List<Person>> groups = new LinkedHashMap<>();
        for (Person p : frequency.keySet()) {
            groups.computeIfAbsent(find(parent, keyOf.get(p)), k -> new ArrayList<>()).add(p);
        }
        for (var g : groups.entrySet()) {
            String key = g.getKey();
            boolean ai = key.startsWith("ai:");
            String display = key.startsWith("alias:") ? key.substring("alias:".length())
                    : ai ? key.substring("ai:".length())
                    : g.getValue().stream()
                      .max(Comparator.<Person>comparingInt(frequency::get).thenComparing(p -> -p.name().length()))
                      .map(Person::name).filter(n -> !n.isEmpty()).orElse(key);
            boolean bot = ai || g.getValue().stream().allMatch(IdentityResolver::looksLikeBot);
            Member m = new Member(key, display, bot, ai);
            r.identities.put(m, new LinkedHashSet<>(g.getValue()));
            g.getValue().forEach(p -> r.byPerson.put(p, m));
            g.getValue().forEach(p -> GitHubLogin.of(p.email()).ifPresent(l -> r.byLogin.putIfAbsent(l, m)));
        }
        return r;
    }

    private static String find(Map<String, String> parent, String key) {
        String k = key;
        while (parent.containsKey(k)) {
            k = parent.get(k);
        }
        return k;
    }

    /** Thành viên của một danh tính; danh tính chưa gặp khi dựng được coi là thành viên riêng. */
    public Member resolve(Person p) {
        Member m = byPerson.get(p);
        if (m != null) {
            return m;
        }
        Optional<String> agent = AiAgents.agentOf(p);
        if (agent.isPresent()) {
            return new Member("ai:" + agent.get(), agent.get(), true, true);
        }
        String email = p.email().toLowerCase(Locale.ROOT);
        return new Member(email.isEmpty() ? "name:" + normalizeName(p.name()) : email, p.name(), looksLikeBot(p), false);
    }

    /**
     * Thành viên đã gặp khi dựng có danh tính này, rỗng nếu là danh tính mới (vd. tác giả commit gốc của một pull
     * request bị squash).
     */
    public Optional<Member> known(Person p) {
        return Optional.ofNullable(byPerson.get(p));
    }

    /**
     * Thành viên có tài khoản GitHub này: khai báo {@code @login} trong file alias, hoặc có commit bằng email ẩn
     * {@code …+login@users.noreply.github.com}. Rỗng nếu không biết.
     */
    public Optional<Member> byLogin(String login) {
        if (login == null || login.isBlank()) {
            return Optional.empty();
        }
        String l = login.toLowerCase(Locale.ROOT);
        Optional<String> alias = aliases.memberFor(new Person(login, l + "@users.noreply.github.com"));
        if (alias.isPresent()) {
            String key = "alias:" + alias.get();
            return Optional.of(identities.keySet().stream().filter(m -> m.id().equals(key)).findFirst()
                    .orElseGet(() -> new Member(key, alias.get(), false, false)));
        }
        return Optional.ofNullable(byLogin.get(l));
    }

    /** Thành viên và các danh tính đã được gộp vào. */
    public Map<Member, Set<Person>> identities() {
        return identities;
    }

    public List<String> notes() {
        return notes;
    }

    static String normalizeName(String name) {
        String n = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D');
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    private static boolean looksLikeBot(Person p) {
        String name = p.name().toLowerCase(Locale.ROOT);
        String email = p.email().toLowerCase(Locale.ROOT);
        return name.endsWith("[bot]") || email.contains("[bot]@");
    }
}
