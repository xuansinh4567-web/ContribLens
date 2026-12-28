package com.contriblens.process.rules;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamPatternsTest {

    @Test
    void ordinaryPatternsWorkOnLongMessages() {
        String message = "feat: thêm giỏ hàng\n\n" + "Mô tả rất dài. ".repeat(2_000) + "\nCloses #42";
        assertTrue(TeamPatterns.find(Pattern.compile("(?i)(closes|fixes) #\\d+"), message));
        assertFalse(TeamPatterns.find(Pattern.compile("JIRA-\\d+"), message));
        assertTrue(TeamPatterns.matches(Pattern.compile("feature/[a-z-]+"), "feature/gio-hang"));
    }

    @Test
    void aHeavyPatternStopsWithAClearMessage() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            var slow = assertThrows(IllegalStateException.class,
                    () -> TeamPatterns.find(Pattern.compile("(.*a){20}$"), "a".repeat(40) + "!"));
            assertTrue(slow.getMessage().contains("(.*a){20}$"), slow.getMessage());
            assertThrows(IllegalStateException.class,
                    () -> TeamPatterns.find(Pattern.compile("^(.|\\n)*$"), "a".repeat(200_000)));
            assertThrows(IllegalStateException.class,
                    () -> Globs.any(List.of(Globs.compile("*a*a*a*a*a*a*a*a*a*a*b")), "a".repeat(120)));
        });
    }
}
