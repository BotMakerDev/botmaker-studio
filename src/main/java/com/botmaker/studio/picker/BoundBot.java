// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.plugin.HostHistory;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.HostRuns;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.StudioProjectSettings;
import com.botmaker.core.services.MavenService;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.studio.core.EditorState;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * A bot that is not open, with its plugins bound in a set of their own: what its parameters are drawn from. No editor
 * and no core open it; {@link #close} lets its plugins' jars go.
 */
public final class BoundBot implements AutoCloseable {

    private final ProjectConfig config;
    private final List<String> classpath;
    private final EditorState state;
    private final HostServices services;
    private final PluginSet plugins;

    private BoundBot(ProjectConfig config, List<String> classpath, HostServices services, PluginSet plugins) {
        this.config = config;
        this.classpath = List.copyOf(classpath);
        this.services = services;
        this.plugins = plugins;
        this.state = new EditorState();
        state.setSourcePath(config.sourceRoot());
        state.setResolvedClasspath(this.classpath);
    }

    /**
     * Binds the plugins of the bot in {@code dir}, from its pom as resolved now. Slow, so never on the FX thread; one
     * that fails holds nothing.
     */
    public static BoundBot bind(Path dir) {
        return bind(dir, MavenService.resolve(dir, ProgressReporter.NONE).jars());
    }

    /** The same, over jars already resolved. */
    static BoundBot bind(Path dir, List<String> classpath) {
        ProjectConfig config = ProjectConfig.forDirectory(dir);
        PluginSet plugins = new PluginSet();
        try {
            HostServices services = PluginHost.in(plugins, () -> HostServices.forProject(config));
            plugins.bind(classpath, services, StudioProjectSettings.devModeIn(config.projectPath()));
            return new BoundBot(config, classpath, services, plugins);
        } catch (Throwable e) {
            // A bind that failed partway may hold its loader open: let go of whatever it got.
            release(plugins);
            throw e;
        }
    }

    public ProjectConfig config() {
        return config;
    }

    public List<String> classpath() {
        return classpath;
    }

    /** What the bot's readers ask, once handed over: the FX thread's. */
    public EditorState state() {
        return state;
    }

    public HostServices services() {
        return services;
    }

    public PluginSet plugins() {
        return plugins;
    }

    /** Runs {@code work} with this bot's plugins answering. */
    public <T> T in(Supplier<T> work) {
        return PluginHost.in(plugins, work);
    }

    /** Unbinds: the jars released, what was installed for this bot cleared. */
    @Override
    public void close() {
        if (PluginHost.shown() == plugins) PluginHost.show(null);
        release(plugins);
    }

    private static void release(PluginSet plugins) {
        try {
            plugins.unbind();
        } catch (Throwable e) {
            System.err.println("A bot's settings did not let go of their plugins: " + e.getMessage());
        }
        PluginHost.in(plugins, () -> {
            HostRuns.clear();
            HostPluginValues.clear();
            HostHistory.clear();
        });
    }
}
