// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.project.ProjectInfo;
import com.botmaker.core.project.ProjectKind;
import com.botmaker.core.project.ProjectManager;
import com.botmaker.core.project.ProjectPreferences;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The plugin projects the home lists beside My bots (plan {@code 2026-12-19-plugin-project.md} phase 5): the plugin
 * repositories under the projects root, then the remembered ones elsewhere (the SDK in the umbrella's checkout).
 */
public final class MyPlugins {

    /** One plugin project: its repository's folder, which it opens at, and the name its card shows. */
    public record MyPlugin(Path dir, String name) {
    }

    private MyPlugins() {
    }

    /** The plugin projects on this PC. Off the FX thread: it reads each folder's poms. */
    public static List<MyPlugin> mine() {
        return of(new ProjectManager(), ProjectPreferences.recentDirectories());
    }

    /**
     * The root's plugin repositories, then each remembered folder that is one or a module of one, as its repository;
     * each once, gone folders left out.
     */
    static List<MyPlugin> of(ProjectManager projects, List<Path> remembered) {
        Set<Path> dirs = new LinkedHashSet<>();
        projects.listPluginProjects().stream().map(ProjectInfo::projectPath)
                .forEach(dir -> dirs.add(dir.toAbsolutePath().normalize()));
        for (Path dir : remembered) {
            if (Files.isDirectory(dir)) ProjectKind.pluginRepository(dir).ifPresent(repository -> dirs.add(repository));
        }
        return dirs.stream().map(dir -> new MyPlugin(dir, dir.getFileName().toString())).toList();
    }
}
