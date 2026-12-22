package com.contriblens.process.rules;

import com.contriblens.core.git.FileChange;
import com.contriblens.process.RepoFacts;
import com.contriblens.process.RepoFacts.Commit;
import com.contriblens.process.Rule;
import com.contriblens.process.RuleContext;
import com.contriblens.process.Subject;
import com.contriblens.process.policy.RuleSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code secret-in-diff}: dòng được thêm có khóa riêng, token, khóa truy cập, hay mật khẩu ghi thẳng trong file cấu
 * hình. Bằng chứng chỉ giữ 4 ký tự đầu của giá trị, không bao giờ in nguyên văn.
 */
public final class SecretRule implements Rule {

    /** Một mẫu khóa: tên loại và regex; nhóm {@code v} là giá trị bí mật. */
    record Kind(String label, Pattern pattern) {
    }

    static final List<Kind> TOKENS = List.of(
            new Kind("khóa riêng PEM", Pattern.compile("(?<v>-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP |ENCRYPTED )?PRIVATE KEY(?: BLOCK)?-----)")),
            new Kind("token GitHub", Pattern.compile("(?<v>\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36}\\b|\\bgithub_pat_[A-Za-z0-9_]{60,})")),
            new Kind("khóa truy cập AWS", Pattern.compile("(?<v>\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b)")),
            new Kind("khóa API Google", Pattern.compile("(?<v>\\bAIza[0-9A-Za-z_\\-]{35})")),
            new Kind("token Slack", Pattern.compile("(?<v>\\bxox[baprs]-[0-9A-Za-z-]{10,})")),
            new Kind("khóa bí mật Stripe", Pattern.compile("(?<v>\\b[sr]k_live_[0-9A-Za-z]{20,})")),
            new Kind("khóa API dạng sk-", Pattern.compile("(?<v>\\bsk-(?:ant-|proj-)?[A-Za-z0-9_\\-]{20,})")));

    /** File cấu hình nơi mật khẩu hay bị ghi thẳng. */
    static final Pattern CONFIG_FILE = Pattern.compile(
            "(?i)(^|.*/)(application[^/]*\\.(properties|ya?ml)|\\.env(\\.[^/]*)?|[^/]*\\.env|appsettings[^/]*\\.json|config[^/]*\\.(json|ya?ml)"
                    + "|(docker-)?compose[^/]*\\.ya?ml|[^/]*\\.properties)$");

    /** File dịch cũng có đuôi {@code .properties} và có dòng như {@code login.password=Mật khẩu}. */
    static final Pattern MESSAGE_BUNDLE = Pattern.compile(
            "(?i)(^|.*/)((i18n|locales?|lang|languages?)/.*|[^/]*(messages?|labels?|i18n)[^/]*\\.properties|[^/]*_[a-z]{2}(_[a-z]{2})?\\.properties)$");

    /** {@code password=...}, {@code jwt.secret: ...}, {@code API_KEY="..."}, {@code "password": "..."}; không khớp bên trong {@code ${DB_PASSWORD:-x}}. */
    static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)(?<![\\w.\\-]|\\$\\{)(?<k>[\\w.\\-]*(?:password|passwd|pwd|secret|api[_.\\-]?key|access[_.\\-]?key|token|private[_.\\-]?key)[\\w.\\-]*)"
                    + "[\"']?\\s*[:=]\\s*[\"']?(?<v>[^\\s\"'#,;]+)");

    /** Khóa mô tả thuộc tính của token chứ không phải giá trị bí mật, vd. {@code jwt.expiration}, {@code csrf.token.header}. */
    static final Pattern METADATA_KEY = Pattern.compile(
            "(?i)(expir|ttl|timeout|validity|length|size|header|name|url|uri|enabled|type|prefix|endpoint|path|duration|max|min|count|algorithm)");

    public String type() {
        return "secret-in-diff";
    }

    public void check(RuleContext ctx, RuleSpec spec, Sink sink) {
        List<Kind> kinds = new ArrayList<>(TOKENS);
        int n = 0;
        for (String extra : spec.strings("extra_patterns")) {
            kinds.add(new Kind("mẫu riêng " + (++n), Pattern.compile("(?<v>" + extra + ")")));
        }
        Set<String> allowed = new LinkedHashSet<>();
        spec.strings("allow_values").forEach(v -> allowed.add(v.toLowerCase(Locale.ROOT)));
        for (Commit c : ctx.commits()) {
            String m = ctx.memberOf(c.author());
            if (m == null || c.merge()) {
                continue;
            }
            Subject s = Subject.commit(c.sha());
            sink.opportunity(m, s);
            List<String> hits = new ArrayList<>();
            Set<String> types = new LinkedHashSet<>();
            for (FileChange f : c.changes()) {
                if (f.binary() || f.newBlob() == null || ctx.facts().size(f.newBlob()) > 1_000_000) {
                    continue;
                }
                boolean config = isConfig(f.newPath());
                for (RepoFacts.Line line : ctx.facts().addedLines(f)) {
                    for (String[] hit : scan(line.text(), config, kinds, allowed)) {
                        types.add(hit[0]);
                        hits.add(f.newPath() + ":" + line.number() + " " + hit[0] + " " + hit[1]);
                    }
                }
            }
            if (!hits.isEmpty()) {
                Map<String, String> evidence = new LinkedHashMap<>();
                evidence.put("types", String.join(", ", types));
                evidence.put("locations", String.join("; ", hits));
                sink.finding(m, s, c.authoredAt(), "Lộ " + String.join(", ", types) + " trong "
                        + hits.size() + " dòng", evidence);
            }
        }
    }

    static boolean isConfig(String path) {
        return CONFIG_FILE.matcher(path).matches() && !MESSAGE_BUNDLE.matcher(path).matches();
    }

    /** Các bí mật trên một dòng: cặp loại và giá trị đã che. */
    static List<String[]> scan(String line, boolean configFile, List<Kind> kinds, Set<String> allowed) {
        List<String[]> out = new ArrayList<>();
        for (Kind k : kinds) {
            Matcher m = k.pattern().matcher(line);
            while (m.find()) {
                out.add(new String[]{k.label(), mask(m.group("v"))});
            }
        }
        if (configFile && out.isEmpty()) {
            Matcher m = ASSIGNMENT.matcher(line);
            while (m.find()) {
                String v = m.group("v");
                if (!METADATA_KEY.matcher(m.group("k")).find() && !placeholder(v, allowed)) {
                    out.add(new String[]{"giá trị bí mật trong file cấu hình (" + m.group("k") + ")", mask(v)});
                }
            }
        }
        return out;
    }

    /** Dòng code với mọi giá trị bí mật nhận ra được bị che, để gửi ra ngoài (vd. cho AI đánh giá). */
    public static String redact(String path, String line) {
        String out = line;
        for (Kind k : TOKENS) {
            out = replace(k.pattern().matcher(out), v -> true, out);
        }
        return isConfig(path) ? replace(ASSIGNMENT.matcher(out), v -> !placeholder(v, Set.of()), out) : out;
    }

    private static String replace(Matcher m, java.util.function.Predicate<String> secret, String line) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            if (secret.test(m.group("v"))) {
                sb.append(line, last, m.start("v")).append("[đã che]");
                last = m.end("v");
            }
        }
        return sb.append(line.substring(last)).toString();
    }

    /** Giá trị mẫu hiển nhiên: biến môi trường, chuỗi trong danh sách cho phép, toàn một ký tự lặp. */
    static boolean placeholder(String v, Set<String> allowed) {
        String lower = v.toLowerCase(Locale.ROOT);
        return v.isEmpty() || v.startsWith("${") || v.startsWith("$") || v.startsWith("%") || v.startsWith("<")
                || v.startsWith("{{") || allowed.contains(lower) || lower.chars().distinct().count() == 1
                || lower.matches("(your|example|sample|dummy|placeholder|changeme)[_\\-]?.*") || lower.equals("null")
                || lower.equals("true") || lower.equals("false");
    }

    /** 4 ký tự đầu rồi dấu ba chấm. */
    static String mask(String v) {
        return (v.length() <= 4 ? v.substring(0, Math.min(1, v.length())) : v.substring(0, 4)) + "…";
    }
}
