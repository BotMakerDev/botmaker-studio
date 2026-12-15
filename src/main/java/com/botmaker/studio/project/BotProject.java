// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.project;

import com.botmaker.core.project.StudioProjectSettings;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.ProjectMode;
import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.FileRole;
import com.botmaker.studio.core.EditorState;
import com.botmaker.core.events.EventBus;
import com.botmaker.core.index.TypeSummaryManager;
import com.botmaker.core.migrate.ApiCache;
import com.botmaker.studio.parser.BlockConverter;
import com.botmaker.core.plugin.DevReloads;
import com.botmaker.core.plugin.HostHistory;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.HostRuns;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.core.runview.RunCapture;
import com.botmaker.core.runview.RunViews;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.core.runtime.JavacRelease;
import com.botmaker.studio.runtime.StopKey;
import com.botmaker.studio.ui.app.reports.RunEndReports;
import com.botmaker.studio.ui.app.run.RunOverlay;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.studio.services.ApiDocsService;
import com.botmaker.studio.services.CoreRuns;
import com.botmaker.studio.services.PluginsOnBus;
import com.botmaker.studio.services.LibraryService;
import com.botmaker.studio.services.BotCallsService;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.services.MavenService;
import com.botmaker.core.services.OpenStep;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.studio.services.ProjectSettingsService;
import com.botmaker.java.types.ProjectAnalyzer;
import com.botmaker.studio.ui.dnd.BlockDragAndDropManager;
import com.botmaker.studio.validation.DiagnosticsManager;

import com.botmaker.studio.services.CoreEdits;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Represents a single open project with all its services.
 * Replaces DependencyContainer with explicit, typed ownership.
 *
 * Lifecycle:
 * 1. Create via {@link #open(String, Path, boolean)}
 * 2. Use services via getters
 * 3. Call {@link #close()} when switching projects or exiting
 */
public class BotProject {

    // --- Configuration ---
    private final ProjectConfig config;

    // --- State ---
    private final EditorState state;
    private final EventBus eventBus;

    // --- Services ---
    private final DiagnosticsManager diagnosticsManager;
    private final BlockDragAndDropManager dragAndDropManager;
    private final ProjectAnalyzer projectAnalyzer;
    private final LibraryService libraryService;
    private final ProjectSettingsService projectSettingsService;

    // --- Lazy-initialized services ---
    private CodeEditorService codeEditorService;
    private CoreRuns runs;
    private StopKey stopKey;
    private RunOverlay runOverlay;
    private RunEndReports runEndReports;
    private BlockConverter blockConverter;
    private CoreEdits coreEdits;
    /** This bot's plugins, apart from another open bot's; shown while it is the one on screen. */
    private PluginSet plugins;

    private BotProject(ProjectConfig config,
                       EditorState state,
                       EventBus eventBus,
                       DiagnosticsManager diagnosticsManager,
                       BlockDragAndDropManager dragAndDropManager,
                       ProjectAnalyzer projectAnalyzer,
                       LibraryService libraryService,
                       ProjectSettingsService projectSettingsService) {
        this.config = config;
        this.state = state;
        this.eventBus = eventBus;
        this.diagnosticsManager = diagnosticsManager;
        this.dragAndDropManager = dragAndDropManager;
        this.projectAnalyzer = projectAnalyzer;
        this.libraryService = libraryService;
        this.projectSettingsService = projectSettingsService;
    }

    // =========================================================================
    // FACTORY
    // =========================================================================

    /**
     * Opens a project: resolves dependencies, builds the type index, creates all services.
     *
     * @param projectDir The project's own directory — under the default root or anywhere else
     * @param enableEventLogging Whether to log events for debugging
     * @param progress told each {@link OpenStep} as it starts (dependencies, libraries, project), and real
     *                 download percentages during dependency resolution; may be invoked from worker threads
     * @param uiThread where the project's bus delivers a UI-bound handler; {@link EventBus.UiThread#INLINE}
     *                 when nothing draws it
     * @return Fully initialized BotProject
     */
    public static BotProject open(Path projectDir,
                                  boolean enableEventLogging,
                                  ProgressReporter progress,
                                  EventBus.UiThread uiThread) {
        // 1. Create config
        ProjectConfig config = ProjectConfig.forDirectory(projectDir);

        // 2. Create state
        EditorState state = new EditorState();
        state.setSourcePath(config.sourceRoot());
        // Installed community bots open read-only until the user chooses to edit; local projects are editable.
        state.setReaderMode(ProjectMode.isReader(config.projectPath()));

        // 3. Create event bus
        EventBus eventBus = new EventBus(enableEventLogging, uiThread);

        // 3a. The core's process opens the project first (plan phase 10a1): it takes the project's lock, makes the
        //     open-time writes (the remotes' names, the contract's dependency, a plugin's editor libraries) and
        //     binds the plugins' host side. Studio edits through it, and resolves below what the core's writes left.
        progress.step(OpenStep.DEPENDENCIES);
        // 3b. This bot's own plugin set (plan 2026-11-29 phase 0c), shown before anything installs into it: what the
        //     core's link installs for the plugins, the bind and every static PluginHost call on the FX thread answer
        //     for it while it is the bot on screen.
        PluginSet plugins = new PluginSet();
        PluginHost.show(plugins);
        CoreEdits coreEdits;
        try {
            coreEdits = CoreEdits.open(config, state, eventBus, uiThread);
        } catch (IOException e) {
            unshow(plugins);
            throw new UncheckedIOException("BotMaker's core could not open " + config.projectName() + ": "
                    + e.getMessage(), e);
        } catch (RuntimeException | Error e) {
            unshow(plugins);
            throw e;
        }
        try {
            return assemble(config, state, eventBus, coreEdits, plugins, progress);
        } catch (RuntimeException | Error e) {
            // Nothing else holds it yet: left open, the core would keep the project's lock until Studio exits.
            try {
                coreEdits.close();
            } finally {
                try {
                    plugins.unbind();
                } finally {
                    unshow(plugins);
                }
            }
            throw e;
        }
    }

    /** The process's own set shown again, unless another bot's is shown by now. */
    private static void unshow(PluginSet plugins) {
        if (plugins != null && PluginHost.shown() == plugins) PluginHost.show(null);
    }

    /** The rest of an open, once the core has the project. */
    private static BotProject assemble(ProjectConfig config, EditorState state, EventBus eventBus,
                                       CoreEdits coreEdits, PluginSet plugins, ProgressReporter progress) {
        // 4. Create infrastructure services
        DiagnosticsManager diagnosticsManager = new DiagnosticsManager();
        BlockDragAndDropManager dragAndDropManager = new BlockDragAndDropManager(eventBus);

        // 5. The dependencies, as the core resolved them on open (plan phase 10c): one resolve, in the core, and the
        //    same jars bound in both processes. A pom that did not resolve still opens, with what did.
        progress.step(OpenStep.DEPENDENCIES);
        // The pom's Java is read even when its dependencies do not resolve: the parse needs it either way.
        state.setLevel(JavacRelease.level(config.projectPath()));
        MavenService.Resolution resolved = coreEdits.resolution();
        List<String> classpath = resolved.jars();
        state.setResolvedClasspath(classpath);
        logSdkBuildStamp(classpath);
        resolved.problems().forEach(problem -> System.err.println("Warning: Could not resolve " + problem));

        // 5a. The contract's dependency and a plugin's editor libraries are the core's open-time writes since
        //     phase 10a1 (OpenProject.Libraries.MAVEN), made before its resolve.

        // 5-. Bind the plugins this project's own jars declare, so the palette and the value vocabulary
        // describe the SDK it pins rather than the one Studio bundles. An empty or unresolvable classpath
        // falls back to the bundled plugins; it never leaves Studio without an answer.
        // Read from the file, not state: the settings are loaded into state later in the open.
        progress.step(OpenStep.LIBRARIES);
        plugins.bind(classpath, HostServices.forProject(config),
                StudioProjectSettings.devModeIn(config.projectPath()));
        // 5-'. A -SNAPSHOT jar's bytes are kept as they load, so a rebuild in place leaves the old API readable
        //      for the author's migration (2026-10-16).
        ApiCache.shared().loaded(config.projectPath(), classpath);

        // 5b. was PluginSourceFiles.install(config) — copying each bound plugin's shipped Java into the
        // project on every bind. Deleted 2026-09-21: a project's plugins/<id>/ file comes from the template
        // it was created from, and a plugin that wants to add one to an existing project writes it from its
        // own window. The host is not in the business of putting files in somebody's source tree.
        // Revised 2026-09-26: the host does write a plugin's managed *holder* when the project has none —
        // generated from what the plugin declares, not copied, never over a file — in the core since phase 10c,
        // before the open's answer (OpenProject.createMissing).

        // 6. Build or load the type index for external libraries
        TypeSummaryManager typeSummaryManager = TypeSummaryManager.buildOrLoad(classpath);

        // 7. Create the unified ProjectAnalyzer
        ProjectAnalyzer projectAnalyzer = new ProjectAnalyzer(typeSummaryManager, state);

        // 7-. Teach the drag layer what a dragged call gives back. It judges an expression slot during
        // drag-over, where the AST usually has no bindings — without this a void call reads as "unknown",
        // which every slot accepts.
        // Every expression shape, not just a call: a resolver that answered only MethodInvocation left a
        // comparison, a literal and a `new` reading as "unknown", which every slot accepts.
        dragAndDropManager.setReturnTypeResolver(stmt -> projectAnalyzer.valueTypeOf(stmt.getExpression()));

        // 7a. Warm the heavy derived caches off the UI thread so the first type/method menu opens without
        // lag (the static-utility scan + per-class ResolvedType build are otherwise paid lazily on the FX
        // thread at first menu open).
        Thread warmUp = new Thread(() -> {
            typeSummaryManager.warmCaches();
            projectAnalyzer.warmLibraryTypes();
        }, "type-index-warmup");
        warmUp.setDaemon(true);
        warmUp.start();

        // 7b. Library management (pom.xml is the source of truth)
        // Its resolves are the core's: Studio binds its copy of the plugins to what the core resolved.
        // What the bot calls changes through the core too, which writes the pom and reloads (spec 2026-11-29 §9).
        LibraryService libraryService = new LibraryService(config, state, typeSummaryManager, eventBus,
                coreEdits::reload, new BotCallsService.Writes() {
                    // The channel's requests carry the coordinate as JSON text: written here, read by the core.
                    @Override
                    public EditResult link(CalledBot bot, String name) {
                        return coreEdits.request(client ->
                                client.linkBot(bot.coordinate().toString(), bot.version(), name));
                    }

                    @Override
                    public EditResult unlink(String name) {
                        return coreEdits.request(client -> client.unlinkBot(name));
                    }

                    @Override
                    public EditResult apply(String name, String version) {
                        return coreEdits.request(client -> client.applyUpdate(name, version));
                    }
                });

        // 7b-. The Errors panel asks whether a call is @Deprecated the way the blocks do, off the index built
        //      at step 6, through a predicate rather than a dependency — validation/ stays free of Maven, jars
        //      and ClassGraph. (SdkSurfaceService answered it until 2026-09-28.)
        diagnosticsManager.setDeprecationProbe(projectAnalyzer::isMemberDeprecated);

        // 7c. Activities used to be loaded here, into ProjectState, by an ActivityService that owned
        //     activities.json. Both are gone (2026-09-11): that file belongs to the plugin that defines
        //     activities, and a host that parsed it at open held a copy nothing could keep in step with the
        //     plugin's own writes. Nothing takes its place at open — a window over a plugin's data reads it
        //     when it is opened.

        // 7d. Editor settings (capture targets, etc.); load existing settings into state. This also resolves
        //     the project's template, which FileRole/MethodLock read to tell scaffolding from user code.
        progress.step(OpenStep.PROJECT);
        ProjectSettingsService projectSettingsService = new ProjectSettingsService(config, state, eventBus);
        projectSettingsService.load();

        // 8. Create code editing pipeline
        BlockConverter blockConverter = new BlockConverter(config, state);

        // 9. Assemble the project
        BotProject project = new BotProject(
                config, state, eventBus,
                diagnosticsManager, dragAndDropManager,
                projectAnalyzer, libraryService,
                projectSettingsService
        );
        project.blockConverter = blockConverter;
        project.coreEdits = coreEdits;
        project.plugins = plugins;

        // 10. Create services
        project.initializeServices(config, state, eventBus, diagnosticsManager,
                dragAndDropManager, blockConverter);

        return project;
    }

    /**
     * Logs which botmaker-sdk build the resolved classpath actually points at, reading the
     * {@code Build-Time} / {@code Implementation-Version} manifest entries the SDK jar now stamps. Cheap
     * diagnostic that makes "the editor is showing an old SDK" visible at a glance — especially for the
     * reused {@code -SNAPSHOT.jar} name, where the version string alone can't distinguish rebuilds.
     */
    private static void logSdkBuildStamp(List<String> classpath) {
        for (String entry : classpath) {
            String name = java.nio.file.Path.of(entry).getFileName().toString();
            if (!name.startsWith("botmaker-sdk-") || !name.endsWith(".jar")) continue;
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(entry)) {
                java.util.jar.Manifest mf = jar.getManifest();
                String version = "?", buildTime = "?";
                if (mf != null) {
                    java.util.jar.Attributes a = mf.getMainAttributes();
                    version = a.getValue("Implementation-Version") != null ? a.getValue("Implementation-Version") : version;
                    buildTime = a.getValue("Build-Time") != null ? a.getValue("Build-Time") : buildTime;
                }
                System.out.println("SDK on classpath: " + name + " (version " + version
                        + ", built " + buildTime + ") ← " + entry);
            } catch (Exception e) {
                System.err.println("Could not read SDK build stamp from " + entry + ": " + e.getMessage());
            }
            return;
        }
    }

    private void initializeServices(ProjectConfig config,
                                    EditorState state,
                                    EventBus eventBus,
                                    DiagnosticsManager diagnosticsManager,
                                    BlockDragAndDropManager dragAndDropManager,
                                    BlockConverter blockConverter) {

        // Plugin API documentation (descriptions + param docs from each bound plugin's sources jar; loads in bg)
        ApiDocsService apiDocsService = new ApiDocsService(config, eventBus);

        // Code Editor
        this.codeEditorService = new CodeEditorService(
                config, state, eventBus, blockConverter,
                dragAndDropManager, diagnosticsManager, projectAnalyzer,
                apiDocsService, coreEdits::heardBy
        );

        // These three listen before the runs attach: attaching tells the bus at once of a run the core had before
        // Studio joined (started through the MCP), and a listener added after it would miss that run.
        // A key that stops the run from anywhere on the desktop, listening only while something runs.
        this.stopKey = StopKey.install(eventBus);
        // A small window over the desktop while the bot runs: its controls, its trace, and the plugins' parts.
        this.runOverlay = RunOverlay.install(eventBus, config);
        // A run's problems, reported to the bot's author as its consent says.
        this.runEndReports = RunEndReports.install(eventBus, config.projectPath(), projectSettingsService);

        // The bot's runs, in the core: compile, run, debug and stop asked from the bus, what it tells told on the bus.
        this.runs = CoreRuns.attach(coreEdits, diagnosticsManager, state, config, eventBus);

        // The bot, as a plugin is allowed to see it. Cleared in close(), so a plugin between projects reaches
        // Runs.NONE rather than a channel into the project the user just left.
        HostRuns pluginRuns = PluginsOnBus.runs(eventBus, runs::pid, projectSettingsService);
        // A run the core had before Studio joined (started through the MCP) was told to CoreRuns above, before
        // HostRuns listened: without this a plugin sees no run going until it ends.
        if (pluginRuns != null && runs.isRunning()) pluginRuns.ran(true);
        // The bot's live runs and a picture of each one a plugin watches (2026-12-15): every run of this bot on this
        // PC, each watched run's views built afresh with this project's services, so they follow what its run says.
        if (pluginRuns != null) {
            String bot = SeveralRuns.bot(config.projectPath());
            RunCapture capture = RunCapture.of();
            StudioServices viewServices = HostServices.forProject(config);
            pluginRuns.serveGoing(() -> HostRuns.going(RunRegistry.ofThisPc().live(), bot), run -> {
                RunViews views = RunViews.bound(viewServices, capture.asks(), () -> { });
                views.started(() -> run);
                return views;
            }, capture);
        }

        // The plugin's own values, which live in the bot's Java beside everything else here. Same lifetime
        // for the same reason, and the services handed over are this project's: a value written or a
        // constant renamed through a window left open over the project the user just left would land in the
        // wrong file.
        // Since phase 10c a write is the core's: this copy of the plugins reads the bot and forwards each write.
        HostPluginValues.installForwarding(config, state, HostServices.forProject(config), coreEdits::pluginWrite);
        // A plugin's dev reload is the core's too (2026-11-20): it restarts the run there, and this copy rebinds after.
        DevReloads.installForwarding(coreEdits::devReload);
        coreEdits.onCoreRebound(libraryService::coreRebound);
        // And the undo those writes join, the core's (HistoryOnBus): a plugin window's ↶ is the menu's.
        PluginsOnBus.history(eventBus, coreEdits);

        // Every bound plugin's managed holder the project lacks (Sdk.java, Pictures.java) the core wrote on open,
        // before this Studio heard the answer, and writes again after each reload.

        // A pom edited outside Studio — mvn, an IDE, a pull, a restore — rebinds the plugins by itself.
        libraryService.watchPom();
    }

    // =========================================================================
    // ACCESSORS
    // =========================================================================

    /**
     * This project's services as one immutable value, for the UI shell to be built against. Valid only after
     * {@link #open} has returned — the lazy services are null until {@code initializeServices} has run.
     */
    public StudioContext context() {
        return new StudioContext(config, state, eventBus, diagnosticsManager, dragAndDropManager,
                projectAnalyzer, libraryService, projectSettingsService,
                codeEditorService, runs);
    }

    public ProjectConfig getConfig() { return config; }
    public EditorState getState() { return state; }
    public EventBus getEventBus() { return eventBus; }
    public DiagnosticsManager getDiagnosticsManager() { return diagnosticsManager; }
    public BlockDragAndDropManager getDragAndDropManager() { return dragAndDropManager; }
    public ProjectAnalyzer getProjectAnalyzer() { return projectAnalyzer; }
    public LibraryService getLibraryService() { return libraryService; }
    public ProjectSettingsService getProjectSettingsService() { return projectSettingsService; }
    public CodeEditorService getCodeEditorService() { return codeEditorService; }
    public BlockConverter getBlockConverter() { return blockConverter; }

    // =========================================================================
    // LIFECYCLE
    // =========================================================================

    /** Whether the bot runs now, not a debug session: what closing Studio asks about ({@code KeepRunDialog}). */
    public boolean botRuns() {
        return runs != null && runs.isRunning() && !runs.debugging();
    }

    /**
     * The bot running now outlives this project's {@link #close} (plan phase 11): the core keeps it, and the project
     * open in it, until it ends.
     */
    public void keepRunning() {
        if (runs != null) runs.keepRunning();
        if (coreEdits != null) coreEdits.keepRunning();
    }

    /**
     * Ends everything this project started outside the JVM. Both services run the bot as a <em>separate OS
     * process</em>, which survives the Studio exiting on its own — this used to be an empty stub, so quitting
     * the Studio left the bot running with nothing left to stop it from.
     *
     * <p>Debug first: a debuggee is suspended at a breakpoint until the JDI connection is disposed, so killing
     * it without that leaves the VM wedged rather than exiting.
     */
    public void close() {
        if (stopKey != null) {
            stopKey.close();
        }
        if (runEndReports != null) runEndReports.close();
        if (runOverlay != null) {
            RunOverlay overlay = runOverlay;
            if (javafx.application.Platform.isFxApplicationThread()) overlay.close();
            else javafx.application.Platform.runLater(overlay::close);
        }
        if (runs != null) runs.close();
        // Before unbind, so a pom written while the project closes rebinds nothing after it.
        if (libraryService != null) libraryService.close();
        // Before unbind, which is what tells each plugin its project is over: a plugin releasing something
        // it started may well want to stop the bot on the way out, and a channel already cleared would
        // silently do nothing.
        // The plugin set then goes back to the bundled one, and this project's jars are released — an open
        // URLClassLoader holds every jar it read, which on Windows makes the file unreplaceable.
        try {
            try {
                if (plugins != null) plugins.unbind();
            } finally {
                // The core closes the project, its plugins and its lock once no client is on it.
                if (coreEdits != null) coreEdits.close();
            }
            // This bot's own: another open bot keeps what it installed.
            PluginHost.in(plugins == null ? PluginHost.current() : plugins, () -> {
                HostRuns.clear();
                HostPluginValues.clear();
                HostHistory.clear();
            });
            DevReloads.installForwarding(null);
        } finally {
            unshow(plugins);
        }
    }

    /**
     * This bot is brought on screen, or left for another bot or Home (plan 2026-11-29 phase 4): its plugin set shown or
     * let go, and the core told, off the FX thread, so a tool call naming no project goes to the bot shown.
     */
    public void shown(boolean shown) {
        if (shown) PluginHost.show(plugins);
        else unshow(plugins);
        CoreEdits edits = coreEdits;
        if (edits == null) return;
        // One after another, in the order asked: a switch's "left" for one bot never lands after the next one's
        // "shown", which would leave the core showing none.
        SHOWN_TELLER.execute(() -> {
            try {
                if (edits.request(client -> client.shown(shown)) instanceof EditResult.Refused refused) {
                    System.err.println("The core was not told which bot is shown: " + refused.reason());
                }
            } catch (RuntimeException e) {
                System.err.println("The core was not told which bot is shown: " + e.getMessage());
            }
        });
    }

    /** Tells the core which bot is shown, one ask at a time, off the FX thread. */
    private static final ExecutorService SHOWN_TELLER =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("studio-shown").daemon().factory());

    /** This bot's plugin set (phase 0c): what a caller holding the bot asks rather than the shown one. */
    public PluginSet plugins() {
        return plugins;
    }
}
