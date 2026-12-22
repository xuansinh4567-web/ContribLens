package com.contriblens.process.policy;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyLoaderTest {

    static final String FULL = """
            policy:
              name: "Quy ước nhóm 3"
              version: 3
              effective_from: 2026-09-15
              approved_by: ["Giảng viên", "Trưởng nhóm"]
            defaults:
              protected_branches: [main, develop]
            rules:
              - id: BR-NAME
                type: branch-name
                params:
                  pattern: "^(feature|fix)/[a-z0-9-]+$"
              - id: CM-FORMAT
                type: commit-message-format
                severity: minor
                params:
                  max_subject_length: 60
              - id: NO-DIRECT-PUSH
                type: no-direct-commit
                severity: major
              - id: AREAS
                type: commit-mixed-concerns
                params:
                  areas:
                    backend: "Backend/**"
                    frontend: ["Frontend/**", "web/**"]
            waivers:
              - rule: NO-DIRECT-PUSH
                commit: 6B2AD32
                reason: "Sửa gấp trước buổi demo"
                approved_by: "Giảng viên"
            """;

    @Test
    void readsAFullPolicyWithDefaults() {
        PolicyLoader.Result r = PolicyLoader.load(FULL);
        assertTrue(r.ok(), r.problems().toString());
        Policy p = r.policy();
        assertEquals("Quy ước nhóm 3", p.name());
        assertEquals(3, p.version());
        assertEquals(Instant.parse("2026-09-14T17:00:00Z"), p.effectiveFrom(), "ngày tính theo giờ Việt Nam");
        assertEquals(List.of("main", "develop"), p.protectedBranches());
        RuleSpec fmt = p.rules().get(1);
        assertEquals(60, fmt.integer("max_subject_length"));
        assertTrue(fmt.strings("types").contains("feat"), "giá trị mặc định được điền");
        assertEquals(Severity.MINOR, p.rules().get(0).severity(), "mức mặc định là minor");
        assertEquals(List.of("Frontend/**", "web/**"), p.rules().get(3).groups("areas").get("frontend"));
        assertEquals(List.of("Backend/**"), p.rules().get(3).groups("areas").get("backend"));
        assertEquals("6b2ad32", p.waivers().get(0).commit());
        assertEquals(64, p.sha256().length());
    }

    @Test
    void collectsEveryProblemWithItsLocation() {
        PolicyLoader.Result r = PolicyLoader.load("""
                policy:
                  name: x
                  version: 0
                  colour: red
                rules:
                  - id: A
                    type: branch-name
                    params:
                      pattern: "(unclosed"
                  - id: A
                    type: commit-size
                    params:
                      max_meaningful_lines: 20
                      extra: 1
                  - id: C
                    type: no-such-rule
                  - id: D
                    type: commit-message-format
                    severity: blocker
                waivers:
                  - rule: Z
                    reason: r
                    approved_by: me
                """);
        assertFalse(r.ok());
        assertNull(r.policy());
        String all = String.join("\n", r.problems());
        assertTrue(all.contains("policy.version"), all);
        assertTrue(all.contains("policy.colour: khóa không được hỗ trợ"), all);
        assertTrue(all.contains("rules[0].params.pattern: regex không biên dịch được"), all);
        assertTrue(all.contains("rules[1].id: trùng id A"), all);
        assertTrue(all.contains("rules[1].params.max_meaningful_lines: phải từ 50 đến 10000"), all);
        assertTrue(all.contains("rules[1].params.extra: loại commit-size không có tham số này"), all);
        assertTrue(all.contains("rules[2].type: không có loại quy tắc \"no-such-rule\""), all);
        assertTrue(all.contains("rules[3].severity"), all);
        assertTrue(all.contains("waivers[0].rule: không có quy tắc id Z"), all);
        assertTrue(all.contains("waivers[0]: cần ít nhất một trong commit, branch, pull_request, member"), all);
    }

    @Test
    void reportsBrokenYaml() {
        PolicyLoader.Result r = PolicyLoader.load("policy: [unclosed");
        assertFalse(r.ok());
        assertTrue(r.problems().get(0).startsWith("Không đọc được YAML"), r.problems().toString());
    }

    @Test
    void requiredParamsAndDatetimes() {
        PolicyLoader.Result r = PolicyLoader.load("""
                policy: {name: x, version: 1, timezone: UTC}
                rules:
                  - {id: A, type: forbidden-path}
                  - {id: B, type: deadline-cramming, params: {deadlines: ["2026-12-20T23:59", "hôm qua"]}}
                """);
        String all = String.join("\n", r.problems());
        assertTrue(all.contains("rules[0].params.patterns: bắt buộc"), all);
        assertTrue(all.contains("rules[1].params.deadlines: thời điểm không hợp lệ \"hôm qua\""), all);
    }

    @Test
    void everyPresetIsValid() {
        for (String name : Presets.NAMES) {
            String text = Presets.text(name).orElseThrow();
            PolicyLoader.Result r = PolicyLoader.load(text);
            assertTrue(r.ok(), name + ": " + r.problems());
            assertTrue(r.policy().rules().stream().anyMatch(s -> RuleTypes.find(s.type()).orElseThrow().github()),
                    name + ": chạy với --github mà không có quy tắc GitHub nào thì vô ích");
        }
        assertTrue(Presets.text("nope").isEmpty());
        assertTrue(Presets.NAMES.contains(Presets.DEFAULT));
    }

    @Test
    void catalogHas24GitOnly12GitHubAndOneAiRuleType() {
        assertEquals(24, RuleTypes.all().stream().filter(t -> !t.github() && !t.ai()).count());
        assertEquals(1, RuleTypes.all().stream().filter(RuleType::ai).count());
        assertEquals(12, RuleTypes.all().stream().filter(RuleType::github).count());
    }

    @Test
    void waiversCanNameAPullRequest() {
        PolicyLoader.Result r = PolicyLoader.load("""
                policy: {name: t, version: 1}
                rules:
                  - {id: AP, type: pr-approval}
                waivers:
                  - {rule: AP, pull_request: 12, reason: "Sửa gấp trước buổi demo", approved_by: "GV"}
                  - {rule: AP, pull_request: "abc", reason: x, approved_by: y}
                """);
        assertEquals(List.of("waivers[1].pull_request: phải là số pull request (hoặc issue) dương."), r.problems());
    }
}
