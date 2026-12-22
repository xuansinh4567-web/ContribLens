package com.contriblens.process.policy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Đọc và kiểm tra file policy. Lỗi được gom hết thay vì dừng ở lỗi đầu, mỗi lỗi kèm vị trí, vd.
 * {@code rules[2].params.pattern}.
 */
public final class PolicyLoader {

    /** Tên file policy trong repo. */
    public static final String FILE = ".contriblens.yml";

    /** Múi giờ mặc định cho ngày giờ không ghi múi giờ. */
    public static final String DEFAULT_TIMEZONE = "Asia/Ho_Chi_Minh";

    private static final Set<String> TOP = Set.of("policy", "defaults", "rules", "waivers", "manual_checks", "llm");
    private static final Set<String> POLICY = Set.of("name", "version", "effective_from", "approved_by", "source",
            "source_sha256", "timezone");
    private static final Set<String> DEFAULTS = Set.of("protected_branches", "ignore_authors");
    private static final Set<String> LLM = Set.of("enabled", "model");
    private static final Set<String> RULE = Set.of("id", "type", "severity", "params");
    private static final Set<String> WAIVER = Set.of("rule", "commit", "branch", "pull_request", "member", "reason", "approved_by");

    /**
     * Kết quả đọc file.
     *
     * @param policy {@code null} nếu có lỗi
     */
    public record Result(Policy policy, List<String> problems) {
        public boolean ok() {
            return problems.isEmpty();
        }
    }

    private final List<String> problems = new ArrayList<>();
    private ZoneId zone = ZoneId.of(DEFAULT_TIMEZONE);

    private PolicyLoader() {
    }

    public static Result load(String text) {
        return new PolicyLoader().read(text);
    }

    private Result read(String text) {
        JsonNode root;
        try {
            root = new ObjectMapper(new YAMLFactory()).readTree(text);
        } catch (JsonProcessingException e) {
            return new Result(null, List.of("Không đọc được YAML: " + e.getOriginalMessage()
                    + (e.getLocation() == null ? "" : " (dòng " + e.getLocation().getLineNr() + ")")));
        }
        if (root == null || !root.isObject()) {
            return new Result(null, List.of("File policy phải là một object YAML có các khóa policy, rules."));
        }
        unknownKeys(root, TOP, "");
        JsonNode p = root.path("policy");
        if (!p.isObject()) {
            problems.add("Thiếu khối policy.");
        }
        unknownKeys(p, POLICY, "policy.");
        if (p.has("timezone")) {
            try {
                zone = ZoneId.of(p.get("timezone").asText());
            } catch (DateTimeException e) {
                problems.add("policy.timezone: múi giờ không hợp lệ: " + p.get("timezone").asText());
            }
        }
        String name = text(p, "name", "policy.name", true);
        int version = p.path("version").isInt() && p.get("version").asInt() >= 1 ? p.get("version").asInt() : -1;
        if (version < 0) {
            problems.add("policy.version: phải là số nguyên từ 1.");
        }
        Instant effective = p.has("effective_from") ? instant(p.get("effective_from").asText(), "policy.effective_from") : null;
        List<String> approvedBy = stringsOrOne(p.path("approved_by"), "policy.approved_by");
        String source = text(p, "source", "policy.source", false);
        String sourceSha = text(p, "source_sha256", "policy.source_sha256", false);
        if (sourceSha != null && !sourceSha.matches("[0-9a-fA-F]{64}")) {
            problems.add("policy.source_sha256: phải là 64 ký tự hex.");
        }

        JsonNode d = root.path("defaults");
        unknownKeys(d, DEFAULTS, "defaults.");
        List<String> protectedBranches = d.has("protected_branches")
                ? stringsOrOne(d.get("protected_branches"), "defaults.protected_branches") : List.of("main", "master");
        List<String> ignore = d.has("ignore_authors") ? stringsOrOne(d.get("ignore_authors"), "defaults.ignore_authors") : List.of();

        List<RuleSpec> rules = new ArrayList<>();
        JsonNode rs = root.path("rules");
        if (!rs.isArray() || rs.isEmpty()) {
            problems.add("rules: cần một danh sách có ít nhất một quy tắc.");
        } else {
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < rs.size(); i++) {
                RuleSpec r = rule(rs.get(i), "rules[" + i + "]");
                if (r != null && !ids.add(r.id())) {
                    problems.add("rules[" + i + "].id: trùng id " + r.id() + ".");
                }
                if (r != null) {
                    rules.add(r);
                }
            }
        }

        List<Waiver> waivers = new ArrayList<>();
        JsonNode ws = root.path("waivers");
        if (!ws.isMissingNode() && !ws.isNull() && !ws.isArray()) {
            problems.add("waivers: phải là danh sách.");
        } else if (ws.isArray()) {
            Set<String> ruleIds = new HashSet<>();
            rules.forEach(r -> ruleIds.add(r.id()));
            for (int i = 0; i < ws.size(); i++) {
                Waiver w = waiver(ws.get(i), "waivers[" + i + "]", ruleIds);
                if (w != null) {
                    waivers.add(w);
                }
            }
        }
        List<String> manual = stringsOrOne(root.path("manual_checks"), "manual_checks");
        Policy.Llm llm = llm(root.path("llm"));
        if (!problems.isEmpty()) {
            return new Result(null, List.copyOf(problems));
        }
        return new Result(new Policy(name, version, effective, approvedBy, source, sourceSha, protectedBranches, ignore,
                rules, waivers, manual, llm, sha256(text)), List.of());
    }

    private Policy.Llm llm(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) {
            return Policy.Llm.OFF;
        }
        if (!n.isObject()) {
            problems.add("llm: phải là object có enabled, model.");
            return Policy.Llm.OFF;
        }
        unknownKeys(n, LLM, "llm.");
        JsonNode enabled = n.path("enabled");
        if (!enabled.isBoolean()) {
            problems.add("llm.enabled: phải là true hoặc false.");
        }
        String model = text(n, "model", "llm.model", false);
        if (model != null && !model.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{1,99}")) {
            problems.add("llm.model: tên model không hợp lệ.");
        }
        return new Policy.Llm(enabled.asBoolean(false), model == null ? Policy.DEFAULT_MODEL : model);
    }

    private RuleSpec rule(JsonNode n, String at) {
        if (!n.isObject()) {
            problems.add(at + ": mỗi quy tắc phải là một object có id, type.");
            return null;
        }
        unknownKeys(n, RULE, at + ".");
        String id = text(n, "id", at + ".id", true);
        String type = text(n, "type", at + ".type", true);
        if (id == null || type == null) {
            return null;
        }
        var rt = RuleTypes.find(type);
        if (rt.isEmpty()) {
            problems.add(at + ".type: không có loại quy tắc \"" + type + "\" trong danh mục.");
            return null;
        }
        Severity severity = Severity.MINOR;
        if (n.has("severity")) {
            var s = Severity.parse(n.get("severity").asText());
            if (s.isEmpty()) {
                problems.add(at + ".severity: chỉ nhận info, minor, major, critical.");
            } else {
                severity = s.get();
            }
        }
        JsonNode params = n.path("params");
        if (!params.isMissingNode() && !params.isNull() && !params.isObject()) {
            problems.add(at + ".params: phải là object.");
            return null;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        Set<String> known = new HashSet<>();
        for (ParamSpec ps : rt.get().params()) {
            known.add(ps.name());
            String where = at + ".params." + ps.name();
            JsonNode v = params.path(ps.name());
            if (v.isMissingNode() || v.isNull()) {
                if (ps.required()) {
                    problems.add(where + ": bắt buộc.");
                } else if (ps.fallback() != null) {
                    values.put(ps.name(), ps.fallback());
                }
                continue;
            }
            Object value = param(ps, v, where);
            if (value != null) {
                values.put(ps.name(), value);
            }
        }
        if (params.isObject()) {
            for (Iterator<String> it = params.fieldNames(); it.hasNext(); ) {
                String f = it.next();
                if (!known.contains(f)) {
                    problems.add(at + ".params." + f + ": loại " + type + " không có tham số này.");
                }
            }
        }
        return new RuleSpec(id, type, severity, values);
    }

    private Object param(ParamSpec ps, JsonNode v, String where) {
        switch (ps.kind()) {
            case STRING -> {
                if (!v.isTextual()) {
                    problems.add(where + ": phải là chuỗi.");
                    return null;
                }
                return choice(ps, v.asText(), where) ? v.asText() : null;
            }
            case REGEX -> {
                if (!v.isTextual()) {
                    problems.add(where + ": phải là chuỗi regex.");
                    return null;
                }
                return regex(v.asText(), where) ? v.asText() : null;
            }
            case INT -> {
                if (!v.isIntegralNumber()) {
                    problems.add(where + ": phải là số nguyên.");
                    return null;
                }
                return inRange(ps, v.asDouble(), where) ? v.asInt() : null;
            }
            case NUMBER -> {
                if (!v.isNumber()) {
                    problems.add(where + ": phải là số.");
                    return null;
                }
                return inRange(ps, v.asDouble(), where) ? v.asDouble() : null;
            }
            case BOOL -> {
                if (!v.isBoolean()) {
                    problems.add(where + ": phải là true hoặc false.");
                    return null;
                }
                return v.asBoolean();
            }
            case STRINGS, GLOBS -> {
                List<String> list = stringsOrOne(v, where);
                for (String s : list) {
                    if (!choice(ps, s, where)) {
                        return null;
                    }
                }
                return list;
            }
            case GROUPS -> {
                if (!v.isObject() || v.isEmpty()) {
                    problems.add(where + ": phải là object, mỗi khóa là tên vùng, giá trị là glob hoặc danh sách glob.");
                    return null;
                }
                Map<String, List<String>> groups = new LinkedHashMap<>();
                v.fields().forEachRemaining(e -> groups.put(e.getKey(), stringsOrOne(e.getValue(), where + "." + e.getKey())));
                return groups;
            }
            case DATETIMES -> {
                List<String> list = stringsOrOne(v, where);
                if (list.isEmpty()) {
                    problems.add(where + ": cần ít nhất một mốc thời gian.");
                }
                List<String> out = new ArrayList<>();
                for (String s : list) {
                    Instant t = instant(s, where);
                    if (t != null) {
                        out.add(t.toString());
                    }
                }
                return out;
            }
            default -> throw new IllegalStateException(ps.kind().name());
        }
    }

    private boolean choice(ParamSpec ps, String s, String where) {
        if (!ps.choices().isEmpty() && !ps.choices().contains(s)) {
            problems.add(where + ": \"" + s + "\" không hợp lệ, chỉ nhận " + String.join(", ", ps.choices()) + ".");
            return false;
        }
        return true;
    }

    private boolean inRange(ParamSpec ps, double v, String where) {
        if (v < ps.min() || v > ps.max()) {
            problems.add(where + ": phải từ " + fmt(ps.min()) + " đến " + fmt(ps.max()) + ".");
            return false;
        }
        return true;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private boolean regex(String s, String where) {
        try {
            Pattern.compile(s);
            return true;
        } catch (PatternSyntaxException e) {
            problems.add(where + ": regex không biên dịch được: " + e.getDescription() + ".");
            return false;
        }
    }

    private Waiver waiver(JsonNode n, String at, Set<String> ruleIds) {
        if (!n.isObject()) {
            problems.add(at + ": phải là object.");
            return null;
        }
        unknownKeys(n, WAIVER, at + ".");
        String rule = text(n, "rule", at + ".rule", true);
        String commit = text(n, "commit", at + ".commit", false);
        String branch = text(n, "branch", at + ".branch", false);
        String member = text(n, "member", at + ".member", false);
        Integer pr = null;
        JsonNode prNode = n.path("pull_request");
        if (!prNode.isMissingNode() && !prNode.isNull()) {
            if (prNode.canConvertToInt() && prNode.isIntegralNumber() && prNode.asInt() > 0) {
                pr = prNode.asInt();
            } else {
                problems.add(at + ".pull_request: phải là số pull request (hoặc issue) dương.");
            }
        }
        String reason = text(n, "reason", at + ".reason", true);
        String approvedBy = text(n, "approved_by", at + ".approved_by", true);
        if (rule != null && !ruleIds.contains(rule)) {
            problems.add(at + ".rule: không có quy tắc id " + rule + ".");
        }
        if (commit != null && !commit.matches("[0-9a-fA-F]{7,40}")) {
            problems.add(at + ".commit: phải là mã commit từ 7 ký tự hex.");
        }
        if (commit == null && branch == null && member == null && prNode.isMissingNode()) {
            problems.add(at + ": cần ít nhất một trong commit, branch, pull_request, member.");
        }
        return rule == null || reason == null || approvedBy == null ? null
                : new Waiver(rule, commit == null ? null : commit.toLowerCase(java.util.Locale.ROOT), branch, pr, member,
                reason, approvedBy);
    }

    private String text(JsonNode n, String field, String where, boolean required) {
        JsonNode v = n.path(field);
        if (v.isMissingNode() || v.isNull()) {
            if (required) {
                problems.add(where + ": bắt buộc.");
            }
            return null;
        }
        if (!v.isValueNode() || v.asText().isBlank()) {
            problems.add(where + ": phải là chuỗi không rỗng.");
            return null;
        }
        return v.asText();
    }

    private List<String> stringsOrOne(JsonNode v, String where) {
        if (v.isMissingNode() || v.isNull()) {
            return List.of();
        }
        if (v.isValueNode()) {
            return List.of(v.asText());
        }
        if (!v.isArray()) {
            problems.add(where + ": phải là chuỗi hoặc danh sách chuỗi.");
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode e : v) {
            if (!e.isValueNode()) {
                problems.add(where + ": mỗi phần tử phải là chuỗi.");
                return List.of();
            }
            out.add(e.asText());
        }
        return out;
    }

    private void unknownKeys(JsonNode n, Set<String> allowed, String prefix) {
        if (!n.isObject()) {
            return;
        }
        n.fieldNames().forEachRemaining(f -> {
            if (!allowed.contains(f)) {
                problems.add(prefix + f + ": khóa không được hỗ trợ.");
            }
        });
    }

    /** Ngày ({@code 2026-09-15}), ngày giờ không múi giờ (theo múi giờ của policy) hoặc có múi giờ. */
    private Instant instant(String s, String where) {
        try {
            if (s.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return LocalDate.parse(s).atStartOfDay(zone).toInstant();
            }
            if (s.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?")) {
                return LocalDateTime.parse(s).atZone(zone).toInstant();
            }
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeException e) {
            problems.add(where + ": thời điểm không hợp lệ \"" + s + "\" (dùng 2026-09-15 hoặc 2026-09-15T23:59).");
            return null;
        }
    }

    /** SHA-256 của một văn bản, dạng hex chữ thường. */
    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
