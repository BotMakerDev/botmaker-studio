// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.core.events.EventBus;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.project.ProjectFile;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.studio.project.BotProject;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.studio.ui.FxThread;

import java.nio.file.Path;
import java.util.List;

/**
 * A plugin's showcase bot opened in Studio with no window, as a bot's plugins load ({@code BotProject.open}), so the
 * <i>Looks like</i> tab draws its {@code com.showcase.Looks} and opens the plugin's editors with its services. The
 * core made and bound it ({@code Request.PluginShowcase}) and binds it again after each accepted edit; Studio is one
 * more client of it, and closes it with the plugin's window.
 */
final class ShowcaseBot implements LooksPage.Showcase {

    private final BotProject project;
    private final List<ProjectFile> sources;
    private EventBus.Subscription drawn;

    private ShowcaseBot(BotProject project, List<ProjectFile> sources) {
        this.project = project;
        this.sources = sources;
    }

    /**
     * Opens the showcase in {@code folder} and reads its sources, off the FX thread. The bot on screen keeps its
     * plugins: the open shows the showcase's set while it binds, then shows the one shown before again.
     */
    static ShowcaseBot open(Path folder) {
        PluginSet before = PluginHost.shown();
        BotProject project;
        try {
            project = BotProject.open(folder, false, ProgressReporter.NONE, FxThread.INSTANCE);
        } finally {
            PluginHost.show(before);
        }
        try {
            return new ShowcaseBot(project, project.getCodeEditorService().readProjectSources());
        } catch (RuntimeException e) {
            project.close();
            throw e;
        }
    }

    /** Draws {@code Looks} in the showcase's editor service, then calls {@code redraw} after each of its redraws. FX. */
    void show(Runnable redraw) {
        CodeEditorService context = context();
        Path looks = project.getConfig().sourceRoot().resolve("com/showcase/Looks.java");
        context.openFirst(looks);
        PluginHost.in(plugins(), () -> context.openInitialFile(sources));
        drawn = project.getEventBus().subscribe(CoreApplicationEvents.UIBlocksUpdatedEvent.class,
                e -> FxThread.INSTANCE.later(redraw));
    }

    @Override
    public CodeEditorService context() {
        return project.getCodeEditorService();
    }

    @Override
    public PluginSet plugins() {
        return project.plugins();
    }

    /** The folder the core made the showcase in. */
    Path folder() {
        return project.getConfig().projectPath();
    }

    /** Lets the showcase go: the core closes it once no client is on it, as it closes it with its plugin. */
    void close() {
        if (drawn != null) drawn.close();
        project.close();
    }
}
