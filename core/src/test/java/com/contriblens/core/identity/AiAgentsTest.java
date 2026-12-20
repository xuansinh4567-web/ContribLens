package com.contriblens.core.identity;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAgentsTest {

    @Test
    void configRulesComeFromTheResourceFile() {
        assertEquals(Optional.of(new AiAgents.ConfigRoot("Backend/.junie/", "Junie")), AiAgents.config("Backend/.junie/guidelines.md"));
        assertEquals(Optional.of(new AiAgents.ConfigRoot(".aider.conf.yml", "Aider")), AiAgents.config(".aider.conf.yml"));
        assertEquals(Optional.of(new AiAgents.ConfigRoot(".github/instructions/java.instructions.md", "GitHub Copilot")),
                AiAgents.config(".github/instructions/java.instructions.md"));
        assertEquals(Optional.of(new AiAgents.ConfigRoot(".claude/", "Claude")), AiAgents.config(".claude/CLAUDE.md"),
                "thư mục gần gốc nhất thắng");
        assertEquals(Optional.of("claude.md"), AiAgents.configRoot("claude.md"), "không phân biệt hoa thường");
        assertTrue(AiAgents.config("docs/instructions.md").isEmpty());
        assertTrue(AiAgents.config("src/agents/AgentService.java").isEmpty());
    }

    @Test
    void aBrokenRuleNamesItsLine() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> AiAgents.parse("# x\nidentity | Claude"))
                .getMessage().contains("dòng 2"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> AiAgents.parse("robot | X | y"))
                .getMessage().contains("loại không hợp lệ"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> AiAgents.parse("identity | X | (unclosed"))
                .getMessage().contains("mẫu sai"));
        assertEquals(1, AiAgents.parse("\n# chú thích\nmessage | X | made by x|built by x\n").size(),
                "mẫu được có dấu |");
    }
}
