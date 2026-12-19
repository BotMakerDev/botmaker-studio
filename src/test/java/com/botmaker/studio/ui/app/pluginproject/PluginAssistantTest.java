// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.ai.AiTool;
import com.botmaker.core.server.CoreLauncher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Assistant of a plugin project (plan {@code 2026-12-19-plugin-project.md} phase 9): the tool reaches the core's
 * MCP, keeps its own edits and is told of {@code plugin_engine}; the bot's work rules are not its.
 */
class PluginAssistantTest {

    @Test
    void claudeCodeOnAPluginKeepsItsEditsAndIsToldOfPluginEngine(@TempDir Path dir) throws IOException {
        CoreLauncher.Address core = new CoreLauncher.Address(7431, "token");
        List<String> command = PluginAssistant.launch(AiTool.CLAUDE_CODE, Path.of("/opt/claude"), core, dir, false)
                .command();
        List<String> denied = command.subList(command.indexOf("--disallowedTools") + 1,
                command.indexOf("--append-system-prompt"));
        assertEquals(List.of("Bash"), denied, "Edit and Write stay: the library is the author's Java");
        String prompt = command.get(command.indexOf("--append-system-prompt") + 1);
        assertTrue(prompt.contains("plugin_engine"), prompt);
        assertFalse(prompt.contains("edit_code"), "the bot's tools are not a plugin's");
        assertFalse(command.contains("token"), "the token is in the private config, never on the command line");
    }
}
