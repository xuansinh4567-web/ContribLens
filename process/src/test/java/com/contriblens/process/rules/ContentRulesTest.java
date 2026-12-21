package com.contriblens.process.rules;

import com.contriblens.process.Harness;
import com.contriblens.process.ProcessReport;
import com.contriblens.process.TestGit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ContentRulesTest {

    @TempDir
    Path tmp;

    static String lines(String prefix, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(prefix).append(i).append('\n');
        }
        return b.toString();
    }

    Path repo() throws Exception {
        try (TestGit g = TestGit.init(tmp.resolve("r"))) {
            g.commit("An <an@x.vn>", "chore: init", "README.md", "x");
            g.commit("An <an@x.vn>", "feat: big service", "Backend/src/Service.java", lines("int x", 60));
            g.commit("An <an@x.vn>", "chore: lock file", "Frontend/package-lock.json", lines("\"a\": ", 200));
            g.commit("An <an@x.vn>", "feat: sample data", "Frontend/src/data/rooms.json", lines("{\"id\": ", 100));
            g.commit("An <an@x.vn>", "style: format all", "Backend/src/Other.java", lines("int y", 100));
            g.commit("Binh <binh@x.vn>", "feat: login end to end", "Backend/src/Login.java", "class Login {}\n",
                    "Frontend/src/Login.jsx", "export default 1;\n");
            g.commit("Binh <binh@x.vn>", "chore: env", ".env", "DB_PASSWORD=abc\n", "Frontend/node_modules/x/index.js", "1\n");
            g.commit("Cuong <cuong@x.vn>", "feat: images", "logo.png", "\u0000".repeat(20_000),
                    "Frontend/public/hero.png", "\u0000".repeat(20_000));
        }
        return tmp.resolve("r");
    }

    @Test
    void contentRules() throws Exception {
        ProcessReport p = Harness.run(repo(), "main", """
                policy: {name: t, version: 1}
                rules:
                  - id: SIZE
                    type: commit-size
                    params: {max_meaningful_lines: 50, exempt_message_pattern: "^style: format"}
                  - id: MIX
                    type: commit-mixed-concerns
                    params: {areas: {backend: "Backend/**", frontend: "Frontend/**", db: "database/**"}, max_areas: 2}
                  - {id: FORBID, type: forbidden-path, params: {patterns: ["**/.env", "**/node_modules/**"]}}
                  - {id: BIN, type: large-binary, params: {max_mb: 0.01, asset_max_mb: 1}}
                """);
        assertEquals(List.of("feat: big service"), Harness.evidence(p, "SIZE", "subject"), "lock file và dữ liệu mẫu không tính");
        assertEquals(3, Harness.tally(p, "SIZE", "an@x.vn").opportunities(), "commit đầu và commit format được miễn");
        assertEquals(List.of("backend, frontend"), Harness.evidence(p, "MIX", "areas"));
        assertEquals(List.of(".env, Frontend/node_modules/x/index.js"), Harness.evidence(p, "FORBID", "paths"));
        assertEquals(List.of("logo.png (20 KB)"), Harness.evidence(p, "BIN", "files"));
    }
}
