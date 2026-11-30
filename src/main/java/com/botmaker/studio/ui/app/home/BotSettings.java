// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.plugin.HostHistory;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.HostRuns;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.StudioProjectSettings;
import com.botmaker.core.services.ContractDependency;
import com.botmaker.core.services.MavenService;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.java.index.nav.Usages;
import com.botmaker.studio.core.EditorState;
import com.botmaker.studio.services.BotCallsService;
import com.botmaker.studio.services.LibraryService;
import com.botmaker.studio.ui.app.params.ParametersDialog;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * A bot's settings unfolded on its run page (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 5b, the user's
 * choice 2): the Parameters window's own cards, every value with its own editor, a plugin's included.
 *
 * <p>A bot open in Studio lends its project: its buffers, libraries and plugin set, so the editor and the page never
 * disagree. A bot not open is not opened: only its plugins are bound, in a set of its own, from its pom as resolved
 * here, with no editor and no core open, and let go when the page folds or is left. Its <i>Open in code</i> and a first
 * parameter on a bot without the contract open it ({@link Links}).
 */
public final class BotSettings implements RunPage.Settings {

    /** What a card asks of the shell, which the page cannot do. */
    public interface Links {
        /** A called bot's <i>Edit its code ↗</i>: that bot in the editor. */
        void edit(Path dir);

        /** <i>Open in code</i>: the bot in the editor, then {@code use} in it. */
        void reveal(Path dir, Usages.Usage use);

        /** A first parameter on a bot that is not open and names no contract: added in its Parameters window. */
        void addInEditor(Path dir);
    }

    private final ParametersDialog cards;
    private final PluginSet plugins;
    private final Runnable release;
    private Node node;

    private BotSettings(ParametersDialog cards, PluginSet plugins, Runnable release) {
        this.cards = cards;
        this.plugins = plugins;
        this.release = release;
    }

    /** The settings of a bot open in Studio, over its project. */
    public static BotSettings ofOpen(Path dir, ProjectConfig config, ProjectState state, LibraryService libraries,
                                     PluginSet plugins, Window owner, Links links) {
        ParametersDialog cards = new ParametersDialog(owner, config, state, libraries, use -> links.reveal(dir, use))
                .opensBots(links::edit);
        return new BotSettings(cards, plugins, () -> { });
    }

    /**
     * Binds the plugins of the bot in {@code dir}, which is not open, off the FX thread, and hands its settings to
     * {@code unfold} on it; what went wrong is handed as a line instead.
     */
    public static void load(Path dir, Window owner, Links links, Consumer<RunPage.Settings> unfold) {
        Thread.ofVirtual().name("run-page-settings").start(() -> {
            // The resolve and the bind off the FX thread; the cards, JavaFX controls, built on it.
            ProjectConfig config;
            List<String> classpath;
            PluginSet plugins = new PluginSet();
            try {
                config = ProjectConfig.forDirectory(dir);
                classpath = MavenService.resolve(dir, ProgressReporter.NONE).jars();
                plugins.bind(classpath, PluginHost.in(plugins, () -> HostServices.forProject(config)),
                        StudioProjectSettings.devModeIn(config.projectPath()));
            } catch (Throwable e) {
                // A bind that failed partway may hold its loader open: let go of whatever it got.
                release(plugins);
                Platform.runLater(() -> unfold.accept(failed(e)));
                return;
            }
            Platform.runLater(() -> {
                RunPage.Settings settings;
                try {
                    settings = PluginHost.in(plugins, () -> loaded(dir, config, classpath, plugins, owner, links));
                } catch (Throwable e) {
                    release(plugins);
                    settings = failed(e);
                }
                unfold.accept(settings);
            });
        });
    }

    private static BotSettings loaded(Path dir, ProjectConfig config, List<String> classpath, PluginSet plugins,
                                      Window owner, Links links) {
        EditorState state = new EditorState();
        state.setSourcePath(config.sourceRoot());
        state.setResolvedClasspath(classpath);
        // The bot's values as its plugins read them: a conditional parameter (the SDK's place() and account(), shown
        // while the bot plays somewhere) is listed only when its condition reads the bot, which needs them installed.
        HostPluginValues.install(config, state, HostServices.forProject(config), null);
        ParametersDialog cards = new ParametersDialog(owner, config, state, null, use -> links.reveal(dir, use))
                .opensBots(links::edit)
                .notOpen(BotCallsService.inProcess(dir, () -> StudioProjectSettings.devModeIn(dir)),
                        () -> ContractDependency.onClasspath(classpath), () -> links.addInEditor(dir));
        return new BotSettings(cards, plugins, () -> release(plugins));
    }

    /** Unbinds a set bound for settings only: its jars released, what it installed cleared. */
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

    private static RunPage.Settings failed(Throwable e) {
        return line("The settings could not be read: "
                + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
    }

    @Override
    public Node node() {
        // Built inside its set: the scan, the grammar and each value's editor answer for this bot.
        if (node == null) node = PluginHost.in(plugins, cards::embedded);
        return node;
    }

    /**
     * Its set is the one shown while it is on screen, as an open bot's is while that bot is: a click on a card runs on
     * the FX thread, outside any {@link PluginHost#in}.
     */
    @Override
    public void showing(boolean shown) {
        if (shown) {
            PluginHost.show(plugins);
            cards.showing(true);
        } else {
            cards.showing(false);
            if (PluginHost.shown() == plugins) PluginHost.show(null);
        }
    }

    @Override
    public void close() {
        if (PluginHost.shown() == plugins) PluginHost.show(null);
        release.run();
    }

    /** A line in the fold, for settings that could not be had. */
    static RunPage.Settings line(String words) {
        Label label = new Label(words);
        label.setWrapText(true);
        label.getStyleClass().add("gallery-card-note");
        return new RunPage.Settings() {
            @Override
            public Node node() {
                return label;
            }

            @Override
            public void showing(boolean shown) {
            }

            @Override
            public void close() {
            }
        };
    }
}
