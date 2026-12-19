// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.cli.NewPlugin;
import com.botmaker.core.project.ProjectManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * My plugins beside My bots (plan {@code 2026-12-19-plugin-project.md} phase 5): <i>New plugin</i>'s copy in the
 * projects root is listed by its repository, a remembered one elsewhere by its repository however it was remembered,
 * and neither is a card of My bots.
 */
class MyPluginsTest {

    @Test
    void pluginRepositoriesAreListedOnceAndNotAsBots(@TempDir Path dir) throws IOException {
        Path root = Files.createDirectories(dir.resolve("projects"));
        Path elsewhere = Files.createDirectories(dir.resolve("umbrella"));
        Path made = NewPlugin.write(root, "demo", "acme").dir();
        Path sdk = NewPlugin.write(elsewhere, "kit", "acme").dir();
        Path bot = dir.resolve("bot");
        Files.createDirectories(bot.resolve("src/main/java"));
        Files.writeString(bot.resolve("pom.xml"), "<project/>");
        ProjectManager manager = new ProjectManager(root, dir.resolve("archive"));
        // The plugin module remembered, its repository, a gone folder and a bot.
        List<Path> remembered = List.of(sdk.resolve("kit-plugin"), sdk, dir.resolve("gone"), bot);

        assertEquals(List.of(new MyPlugins.MyPlugin(made, "demo"), new MyPlugins.MyPlugin(sdk, "kit")),
                MyPlugins.of(manager, remembered));
        assertEquals(List.of(dir.resolve("gone"), bot),
                MyBots.folders(manager, remembered, dir.resolve("run-copies"), List.of()));
    }
}
