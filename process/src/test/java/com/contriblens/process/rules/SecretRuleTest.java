package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessJson;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretRuleTest {

    @TempDir
    Path tmp;

    static final String GH = "ghp_" + "a1B2c3D4e5F6g7H8i9J0".repeat(2).substring(0, 36);
    static final String STRIPE = "sk_live_" + "Z9y8X7w6V5u4T3s2R1q0P9o8";

    @Test
    void findsSecretsAndNeverPrintsThem() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "README.md", "password=changeme\n");
            g.commit("An <an@x.vn>", "feat: db config", "src/main/resources/application.properties", """
                    spring.datasource.url=jdbc:mysql://localhost/app
                    spring.datasource.username=root
                    spring.datasource.password=Sup3rS3cret!
                    jwt.expiration=86400
                    jwt.secret=${JWT_SECRET}
                    """);
            g.commit("Binh <binh@x.vn>", "feat: payments", ".env", "STRIPE_KEY=" + STRIPE + "\nDB_PASSWORD=\n",
                    "src/Client.java", "class Client { String token = \"" + GH + "\"; }\n");
            g.commit("Binh <binh@x.vn>", "chore: deploy key", "deploy/id_rsa", "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n");
            g.commit("Cuong <cuong@x.vn>", "chore: local db", "src/main/resources/application-dev.yml",
                    "spring:\n  datasource:\n    password: 123456\n");
        }
        ProcessReport p = Harness.run(tmp.resolve("r"), "main", """
                policy: {name: t, version: 1}
                rules: [{id: SECRET, type: secret-in-diff, severity: critical}]
                """);
        assertEquals(3, p.findings().size(), p.findings().toString());
        assertEquals(List.of("giá trị bí mật trong file cấu hình (spring.datasource.password)",
                "khóa bí mật Stripe, token GitHub", "khóa riêng PEM"), Harness.evidence(p, "SECRET", "types").stream().sorted().toList());
        String json = ProcessJson.write(p);
        assertFalse(json.contains(GH) || json.contains(STRIPE) || json.contains("Sup3rS3cret"), "không in nguyên văn");
        assertTrue(json.contains("Sup3…") && json.contains("ghp_…") && json.contains("sk_l…"), json);
        assertTrue(json.contains("application.properties:3"), "có số dòng");
        assertEquals("critical", p.findings().get(0).severity().id());
    }

    @Test
    void knowsConfigFilesFromTranslations() {
        for (String p : List.of("src/main/resources/application-dev.yml", "db.properties", "src/conf/mail.properties", ".env.local",
                "docker-compose.yml", "deploy/compose.prod.yaml", "config/config.json")) {
            assertTrue(SecretRule.isConfig(p), p);
        }
        for (String p : List.of("src/main/resources/messages.properties", "messages_vi.properties", "ValidationMessages.properties",
                "i18n/login.properties", "text_en_US.properties", "src/Login.java", "docs/composer.md")) {
            assertFalse(SecretRule.isConfig(p), p);
        }
    }

    @Test
    void readsJsonAndYamlButNotVariableReferences() {
        for (String line : List.of("  \"Password\": \"Mk@Rieng2026\",", "MYSQL_ROOT_PASSWORD: Mk@Rieng2026", "db.password = Mk@Rieng2026",
                "{\"apiKey\":\"Mk@Rieng2026\"}")) {
            assertEquals("Mk@R…", SecretRule.scan(line, true, SecretRule.TOKENS, java.util.Set.of()).get(0)[1], line);
            assertFalse(SecretRule.redact("config.json", line).contains("Rieng"), line);
        }
        for (String line : List.of("DB_PASS_X: ${DB_PASSWORD:-root}", "password: ${DB_PASSWORD}", "\"password\": \"\"", "url: ${API_KEY:abc}")) {
            assertEquals(0, SecretRule.scan(line, true, SecretRule.TOKENS, java.util.Set.of()).size(), line);
        }
    }

    @Test
    void masksShortValues() {
        assertEquals("abcd…", SecretRule.mask("abcdefgh"));
        assertEquals("a…", SecretRule.mask("abc"));
    }
}
