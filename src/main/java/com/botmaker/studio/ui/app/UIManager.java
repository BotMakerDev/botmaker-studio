// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.studio.blocks.func.MethodDeclarationBlock;
import com.botmaker.core.config.VersionInfo;
import com.botmaker.studio.core.BlockWithChildren;
import com.botmaker.studio.core.CodeBlock;
import com.botmaker.studio.core.EditorState;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.events.EventBus;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.studio.services.ProjectWaits;
import com.botmaker.core.sharing.UnpackedBots;
import com.botmaker.studio.services.CoreEdits;
import com.botmaker.studio.ui.app.home.MyBots;
import com.botmaker.studio.ui.app.home.RunHome;
import com.botmaker.studio.ui.app.runs.RunsWindow;
import com.botmaker.core.migrate.ApiCache;
import com.botmaker.core.migrate.PluginRules;
import com.botmaker.java.index.nav.Refactor;
import com.botmaker.java.index.nav.Usages;
import com.botmaker.core.project.managed.HolderMove;
import com.botmaker.java.index.BotIndex;
import com.botmaker.core.services.BotSources;
import com.botmaker.studio.services.ClassFiles;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginOwners;
import com.botmaker.studio.services.LibraryService;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectMode;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.StudioProjectSettings;
import com.botmaker.studio.project.StudioContext;
import com.botmaker.core.project.vcs.Checkpoints;
import com.botmaker.core.project.vcs.VersionOrigin;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.studio.services.EditPort;
import com.botmaker.studio.services.ProjectSettingsService;
import com.botmaker.java.edit.palette.FunctionDraft;
import com.botmaker.java.edit.refactor.ReviewMarks;
import com.botmaker.studio.services.ReviewService;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import com.botmaker.studio.services.ScreenCaptureService;
import com.botmaker.studio.ui.app.reports.ReportsPanel;
import com.botmaker.studio.ui.app.terminal.TerminalPane;
import com.botmaker.studio.ui.app.versions.VersionsPane;
import com.botmaker.studio.ui.render.theme.BlockTheme;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import com.botmaker.studio.util.BrowserLauncher;
import com.botmaker.studio.validation.DiagnosticsManager;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The application shell: it assembles the main window out of the panel managers, and releases what that window
 * acquired when the project it belongs to goes away.
 *
 * <p>It is a coordinator, not a container of features. Each area of the window is a collaborator built here and
 * handed callbacks — {@link EditorCanvas}, {@link DiagnosticsPanel}, {@link IdentityCluster},
 * {@link VersionsPane} — and none of them holds a reference back. The actions behind the menus and the toolbar
 * live in {@link StudioActions}.
 */
public class UIManager implements ProjectWindow {

    /** Narrowest the file explorer may be dragged. */
    private static final double EXPLORER_MIN_WIDTH = 150;
    /** Widest the file explorer may be dragged — without this the divider has no upper bound at all. */
    private static final double EXPLORER_MAX_WIDTH = 460;

    /** Share of the toolbar's width the run cluster may occupy before it wraps — see {@code createScene()}. */
    private static final double EXEC_WIDTH_SHARE = 0.42;
    /** Floor under that share, so a very narrow window wraps the cluster rather than stacking it one per row. */
    private static final double EXEC_MIN_WRAP_PX = 170;
    /** Hard floor: the width of the overflow button alone. Below this the cluster has nothing left to give. */
    private static final double EXEC_FLOOR_PX = 44;
    /** Room the centre group is owed before the run cluster starts giving width back — see {@code createScene()}. */
    private static final double CENTRE_RESERVE_PX = 96;

    private final EventBus eventBus;
    private final CodeEditorService codeEditorService;
    private final DiagnosticsManager diagnosticsManager;
    private final Stage primaryStage;
    private final ProjectConfig config;
    private final EditorState state;

    private final ProjectSettingsService projectSettingsService;
    // The SDK surface was held here and handed to the canvas, for a version-floor banner deleted on
    // 2026-08-25; the canvas took it for three weeks without reading it. The banner above the canvas now is
    // about a missing plugin rather than an old version, and it asks PluginOwners.
    private final ToolbarManager toolbarManager;
    /** The Run tab: the bot's output and its Stop button. Subscribes in its constructor, closed in {@link #dispose()}. */
    private final RunConsole runConsole;
    /** The Terminal tab's shells; {@link #dispose()} ends them. */
    private final TerminalPane terminalPane;
    private final MenuBarManager menuBarManager;
    private final FileExplorerManager fileExplorerManager;
    /** Every menu/toolbar action, and the GitHub services that back the sharing ones. */
    private final StudioActions actions;
    /** Asked by the canvas's did-not-load banner for what the last re-resolve could not download. */
    private final LibraryService libraryService;
    private final ClassFiles classFiles;

    // Theme management
    private Scene scene;
    private Parent root;
    /** Kept so {@link #dispose()} can drop it from {@link BlockTheme}'s <b>static</b> listener list — otherwise
     *  every project switch leaves a lambda holding the previous window's whole scene graph alive. */
    private final Consumer<BlockTheme.ThemeType> themeListener;
    /** Built with the scene; holds the second of this window's two theme listeners. */
    private IdentityCluster identityCluster;

    private final VersionsPane versionsPane;
    /** The Versions window, ⟲ Versions and Project ▸ History; it shows {@link #versionsPane}. */
    private final ToolWindow versionsWindow;
    /** The Reports window, ▤ Reports; it shows each scene's {@link #reportsPanel}. */
    private final ToolWindow reportsWindow;
    /** ▶ Run's Run several…, this bot's runs; and Show all runs on this PC, every bot's. */
    private final RunsWindow runsWindow;
    private final RunsWindow allRunsWindow;
    /** The bot's runs' statuses and open asks (2026-11-29), which every surface below reads and answers once. */
    private final ProjectWaits waits;
    /** The open bots' switcher, shown at the ribbon's left; null for none. */
    private Node switcher;
    /** The amber bar under the ribbon while a run waits on the user (S2). */
    private final WaitBar waitBar;

    /**
     * The toolbar, kept so its centre group can be rebuilt when the project's plugins change.
     *
     * <p>Everything else a plugin contributes is already live: {@code StatementMenu}, {@code ExpressionMenu},
     * {@code BotType} and {@code PickerRegistry} all ask {@code PluginHost} at the moment they are opened, so
     * they answer with whatever is bound by then. The bar is the one surface built <em>once</em>, from
     * {@code PluginHost.toolbarItems()} in {@link #createScene()} — which is why installing a plugin used to
     * need a restart before its buttons appeared, and only its buttons.
     */
    private BorderPane topBar;
    /**
     * Set by {@link #dispose()}, so a rebuild queued behind an event cannot touch a window that is going away.
     *
     * <p>The {@code EventBus} is per project and has no unsubscribe, and a new {@code UIManager} is built on
     * every project open and every reload — the same hazard {@code themeListener} exists to answer.
     */
    private boolean disposed;

    /** The centre column — block canvas, Reader banner, scrolling. Built by {@link #createScene()}. */
    private EditorCanvas editorCanvas;
    /** The status bar's Problems. Built by {@link #createScene()}. */
    private DiagnosticsPanel diagnosticsPanel;
    /** The status bar's To review — the marks every refactor leaves. Built by {@link #createScene()}. */
    private ReviewPanel reviewPanel;
    /** The window's last row: name, SDK, status line, and the problems and review badge. Built by {@link #createScene()}. */
    private ProjectStatusBar statusBar;
    /** The review list's re-scan, once compiles have stopped for a while — not one scan per keystroke. */
    private final PauseTransition reviewRescan = new PauseTransition(Duration.seconds(2));
    private UsagesPanel usagesPanel;
    /** Lands on a use in this bot's code, once the editor is built; nothing before. */
    private Consumer<Usages.Usage> revealer = use -> { };
    private DebugPanel debugPanel;
    /** The Run tab's Trace view: the running bot's debug lines. Built by {@link #createScene()}. */
    private TracePanel tracePanel;
    private ReportsPanel reportsPanel;
    /** The Assistant window's Chat pane. Built with the window, so its conversation lasts as long as the window does. */
    private final AssistantPane assistantPane;
    /** The Assistant window, the toolbar's 🤖; it shows {@link #assistantPane} and every MCP call. */
    private final AssistantWindow assistantWindow;
    private final PilotWindow pilotWindow;
    /** The bottom tool window's tabs, keyed by the closed set so nothing selects one by index. Built by {@link #createScene()}. */
    private BottomTabs bottomTabs;
    /** Restores the dividers and the open tab at open, and writes them back from {@link #dispose()}. */
    private WorkspaceLayoutStore workspaceLayout;
    private CenterTabs centerTabs;

    private Label statusLabel;
    /**
     * What the open-time migrations and the restore pass did, waiting for a status bar to say it in.
     *
     * <p>They run in the constructor — before the file explorer, since a step can delete a file the tree would
     * otherwise list — and {@code statusLabel} does not exist until {@link #createScene()}. Publishing a
     * {@code StatusMessageEvent} from there would be published into nothing: the subscription is made in
     * {@code setupEventHandlers()}, later in this same constructor. So the report is carried, not sent.
     */
    private final List<String> openReport;
    private Consumer<Void> onSelectProject;
    /** View ▸ Preview as user — hands the project to the Runner window for this session only. */
    private Runnable onPreviewAsUser;
    /** <i>Runs (n) ↗</i>: this bot's run page on Home (plan 2026-11-29 phase 5), and its live runs, read every 3 s. */
    private Runnable onRunsPage;
    private volatile int liveRuns;
    private final AtomicBoolean countingRuns = new AtomicBoolean();
    private final Timeline runsCounting = new Timeline(new KeyFrame(Duration.seconds(3), e -> countRuns()));
    private Runnable onGetMoreBots;
    private Consumer<Path> onOpenBot;

    /**
     * Builds the window for {@code ctx}'s project on {@code primaryStage}.
     *
     * <p>Two parameters, because there are exactly two things here: the project, and the window it is shown
     * in. This took eleven — the project's services listed one by one, four of them (the analyzer, the
     * library/activity services, the execution service) never becoming fields at all, present only to be
     * handed to {@link StudioActions} and {@link FileExplorerManager} one layer down.
     */
    public UIManager(StudioContext ctx, Stage primaryStage) {
        this.eventBus = ctx.eventBus();
        this.codeEditorService = ctx.codeEditorService();
        this.diagnosticsManager = ctx.diagnosticsManager();
        this.primaryStage = primaryStage;
        this.config = ctx.config();
        this.state = ctx.state();
        this.libraryService = ctx.libraryService();
        this.classFiles = new ClassFiles(ctx);

        // Editor settings — the project's own, not a second one over the same (config, state, eventBus). The
        // capture service takes none of them: it holds no capture target, so a pick over several monitors
        // asks which one. What the bot looks at is the owning plugin's capture.json, which Studio does not
        // read; see docs/refactor/28-overlay-items.md.
        this.projectSettingsService = ctx.projectSettingsService();
        ScreenCaptureService screenCaptureService = new ScreenCaptureService();

        this.toolbarManager = new ToolbarManager(eventBus, projectSettingsService);
        this.runConsole = new RunConsole(eventBus, () -> selectBottomTab(BottomTab.RUN));
        this.terminalPane = new TerminalPane(config.projectPath());
        this.menuBarManager = new MenuBarManager(primaryStage);

        // Startup banner: which local builds are actually running (distinct from the GitHub update check).
        System.out.println(VersionInfo.banner(config.projectPath()));

        // The core ran the open-time passes before it read the sources (plan phase 10d); this is what it said.
        this.openReport = state.openReport();

        this.fileExplorerManager = new FileExplorerManager(ctx);
        // ▶ Try a statement and ▶ Run a method on its own, from the canvas, the overlay editor and the assistant.
        // It keeps itself subscribed.
        this.assistantPane = new AssistantPane(ctx,
                new com.botmaker.studio.ui.app.trial.Trials(eventBus, ctx.state(), config), primaryStage);
        this.assistantWindow = new AssistantWindow(assistantPane, config.projectName(), this::revealMethod);
        this.pilotWindow = new PilotWindow(config.projectName(), toolbarManager::pilotChanged);

        this.actions = new StudioActions(ctx, primaryStage, screenCaptureService,
                menuBarManager, toolbarManager,
                () -> ProjectRecoveryAction.recover(ctx, fileExplorerManager::refreshTree));
        this.actions.wire();
        // Read at call time: BotMakerStudio sets onOpenBot after this constructor.
        this.actions.setOnOpenBot(dir -> {
            if (onOpenBot != null) onOpenBot.accept(dir);
        });
        // Versions and Reports were bottom tabs until 2026-11-13: a window each now. The versions are read from the
        // project rather than held, so each show reads them again, and so does the window coming back into focus
        // (a version the assistant saved meanwhile); Reports reads what it shows again, runs or issues.
        this.versionsWindow = new ToolWindow("Versions", config.projectName(), 1000, 700);
        // Its dialogs and sheets are over its own window, which may be on another screen.
        this.versionsPane = new VersionsPane(versionsWindow.stage(), ctx, actions.gitHubAuth(), actions.gitHubClient());
        versionsWindow.content(versionsPane.node());
        versionsWindow.onShow(versionsPane::refresh);
        versionsWindow.stage().focusedProperty().addListener((o, was, now) -> {
            if (now) versionsPane.refresh();
        });
        this.reportsWindow = new ToolWindow("Reports", config.projectName(), 1100, 720);
        reportsWindow.onShow(() -> {
            if (reportsPanel != null) reportsPanel.refresh();
        });
        // ▶ Run's Run several… and Show all runs on this PC (run-claims phase 14, the user's picks P-A and H-A).
        // How the bot's runs go and which wait on the user (2026-11-29): the bar, the chip and both Runs windows.
        this.waits = new ProjectWaits(() -> RunRegistry.ofThisPc().live(), SeveralRuns.bot(config.projectPath()),
                (id, value) -> eventBus.publish(new CoreApplicationEvents.InputAnsweredEvent(id, value)));
        this.allRunsWindow = RunsWindow.home(dir -> {
            if (SeveralRuns.bot(dir).equals(SeveralRuns.bot(config.projectPath()))) showRunsOfThisBot();
            else if (UnpackedBots.isUnpacked(dir)) {
                // A run copy never opens in the editor: its runs start from home's Runs window.
                if (onSelectProject != null) onSelectProject.accept(null);
            } else {
                RunsWindow.showSeveralWhenOpened(dir);
                if (onOpenBot != null) onOpenBot.accept(dir);
            }
        }, () -> RunHome.myBots().stream().map(MyBots.MyBot::dir).toList(), waits, config);
        this.runsWindow = RunsWindow.of(new RunsWindow.Project(config, state, this::runSeveral,
                actions::openParameters, () -> allRunsWindow.show(primaryStage), waits));
        this.waitBar = new WaitBar(waits, RunRegistry.ofThisPc().folder(),
                runId -> runsWindow.showRun(primaryStage, runId));
        waits.onChange(() -> Platform.runLater(this::showWaits));
        menuBarManager.setOnShowHistory(() -> versionsWindow.show(primaryStage));
        // Dev's Open in terminal is the Terminal tab, whose first shell starts in the project directory.
        versionsPane.setOnOpenTerminal(() -> {
            selectBottomTab(BottomTab.TERMINAL);
            primaryStage.toFront();
        });
        // Project ▸ Publish… is the Versions window's publish sheet (39 §8).
        actions.setOnPublish(() -> {
            versionsWindow.show(primaryStage);
            versionsPane.openPublish();
        });

        // Initialize theme system and set up theme change listener
        BlockTheme.initialize();
        this.themeListener = themeType -> applyThemeToScene();
        BlockTheme.addThemeChangeListener(themeListener);

        setupEventHandlers();
    }

    /**
     * Releases everything this window acquired from the OS and from static state, so the project it was built
     * for can be closed. Called by {@code BotMakerStudio} on project open (for the outgoing window), on the
     * switch back to the project selector, and on shutdown.
     *
     * <p>A new {@code UIManager} is built for every open <em>and every reload</em>, so without this each VCS
     * rollback or Reader→Editor switch left two theme listeners pinning the dead scene graph. Idempotent.
     *
     * <p>What a plugin acquired for the project is <em>not</em> released here: the host tells every plugin
     * the project is closing ({@code PluginHost.unbind} → {@code StudioPlugin.projectClosing}), and each
     * releases its own. The Remote Pilot's bound port and nested display used to be freed on this line, when
     * the pilot was Studio's; it is the SDK plugin's feature now, and it frees them there.
     */
    @Override
    public void dispose() {
        disposed = true;
        reviewRescan.stop();
        topBar = null;
        if (workspaceLayout != null) {
            workspaceLayout.save();
            workspaceLayout = null;
        }
        BlockTheme.removeThemeChangeListener(themeListener);
        // The AI tools are child processes, and the MCP endpoint holds a port and serves this window's project;
        // the next window starts its own.
        assistantWindow.dispose();
        pilotWindow.dispose();
        assistantPane.dispose();
        versionsWindow.dispose();
        reportsWindow.dispose();
        runsWindow.dispose();
        allRunsWindow.dispose();
        runsCounting.stop();
        waits.close();
        if (identityCluster != null) {
            identityCluster.dispose();
            identityCluster = null;
        }
        runConsole.dispose();
        if (tracePanel != null) tracePanel.dispose();
        if (reportsPanel != null) reportsPanel.dispose();
        if (editorCanvas != null) editorCanvas.dispose();
        // Each shell is a child process of Studio; left running, every reload would add a few.
        terminalPane.dispose();
    }

    /**
     * Bounds how far the explorer/canvas divider can be dragged, in pixels.
     *
     * <p>A {@code SplitPane} divider is otherwise unbounded: because the explorer intentionally has no
     * {@code maxWidth} (a cap there leaves dead space beside the tree), it could be dragged across the entire
     * window and squash the code canvas to nothing. Clamping the divider keeps the drag range sane while the
     * explorer still fills whatever column width it is given.
     *
     * <p>Re-clamped on width changes too, so shrinking the window can't leave the divider out of range.
     */
    private static void clampExplorerWidth(SplitPane mainSplit) {
        if (mainSplit.getDividers().isEmpty()) return;
        SplitPane.Divider divider = mainSplit.getDividers().get(0);

        Runnable clamp = () -> {
            double width = mainSplit.getWidth();
            if (width <= 0) return;                       // not laid out yet; the width listener re-runs this
            double min = EXPLORER_MIN_WIDTH / width;
            double max = EXPLORER_MAX_WIDTH / width;
            if (min > max) return;                        // window narrower than the explorer's own minimum
            double pos = divider.getPosition();
            if (pos > max) divider.setPosition(max);
            else if (pos < min) divider.setPosition(min);
        };

        divider.positionProperty().addListener((obs, ov, nv) -> clamp.run());
        mainSplit.widthProperty().addListener((obs, ov, nv) -> clamp.run());
    }

    private void setupEventHandlers() {
        // OpenResourceManagerEvent had its one subscriber here until 2026-09-01, and the event type itself
        // is deleted as of 2026-09-05 — nothing ever published it again. The manager is the SDK plugin's
        // 🖼 Manage Pictures.

        // The plugins have been re-bound (LibraryService.rebind), so the bar has to be rebuilt: it is the one
        // plugin-facing surface composed once rather than on each open. On the FX thread because it swaps a
        // live node into the scene graph, and behind both guards because the event can arrive while a project
        // is still opening (no bar yet) or after it has closed (no window to put one in).
        eventBus.subscribe(CoreApplicationEvents.LibrariesChangedEvent.class, event -> {
            if (disposed || topBar == null) return;
            topBar.setCenter(toolbarManager.createCentre());
        }, true);

        // Picking a plugin tab changes what is *on* the bar, so it rebuilds it the same way installing a
        // plugin does — same call, same guards. Not an event: the tabs are this bar's own, so there is nobody
        // else to tell, and a SettingsChangedEvent would rebuild the bar on every unrelated settings write.
        toolbarManager.setOnRebuildBar(() -> {
            if (disposed || topBar == null) return;
            topBar.setCenter(toolbarManager.createCentre());
        });

        eventBus.subscribe(CoreApplicationEvents.UIBlocksUpdatedEvent.class, event -> {
            if (editorCanvas != null) editorCanvas.handleBlocksUpdate(event);
        }, true);
        eventBus.subscribe(CoreApplicationEvents.StatusMessageEvent.class, event -> statusLabel.setText(event.message()), true);
        eventBus.subscribe(CoreApplicationEvents.DiagnosticsUpdatedEvent.class, event -> {
            diagnosticsManager.processDiagnostics(event.diagnostics());
            if (diagnosticsPanel != null) diagnosticsPanel.update(diagnosticsManager.getDiagnostics());
            statusLabel.setText(diagnosticsManager.getErrorSummary());
        }, true);
        // A run's question is answered in place (2026-11-29): the bar, the Runs window or the plugin's view, once;
        // the modal dialog went.
        eventBus.subscribe(CoreApplicationEvents.InputRequestedEvent.class, e -> waits.asked(e.ask()), false);
        eventBus.subscribe(CoreApplicationEvents.RunStatusEvent.class, e -> waits.told(e.status()), false);
        eventBus.subscribe(CoreApplicationEvents.InputClosedEvent.class, e -> waits.closed(e.id()), false);
        eventBus.subscribe(CoreApplicationEvents.ProgramStoppedEvent.class, e -> waits.ended(), false);
    }

    /** {@code node} at the ribbon's left, before {@link #createScene}: the open bots' switcher. */
    public void setSwitcher(Node node) {
        this.switcher = node;
    }

    /** Whether a run of this bot waits on its user now. */
    public boolean waiting() {
        return !waits.waits().isEmpty();
    }

    /** The bar and the status bar's chip, from what waits now; FX thread. */
    private void showWaits() {
        if (disposed) return;
        waitBar.refresh();
        if (statusBar != null) {
            List<ProjectWaits.Wait> now = waits.waits();
            statusBar.waits(WaitBar.chip(now), () -> runsWindow.show(primaryStage));
        }
    }

    @Override
    public Scene createScene() {
        menuBarManager.setOnSelectProject(v -> { if (onSelectProject != null) onSelectProject.accept(null); });
        menuBarManager.setOnGetMoreBots(() -> { if (onGetMoreBots != null) onGetMoreBots.run(); });
        // Wired here rather than in StudioActions: what it opens is a tab of this window, and the actions
        // object knows nothing about the shell's tool window.
        menuBarManager.setOnReviewChanges(this::openReview);
        menuBarManager.setOnCoreDashboard(this::openCoreDashboard,
                () -> codeEditorService.edits() instanceof CoreEdits);
        menuBarManager.setOnPreviewAsUser(() -> { if (onPreviewAsUser != null) onPreviewAsUser.run(); });
        toolbarManager.setOnRunsPage(() -> { if (onRunsPage != null) onRunsPage.run(); },
                () -> liveRuns > 0 ? " (" + liveRuns + ")" : "");
        runsCounting.setCycleCount(Timeline.INDEFINITE);
        countRuns();
        runsCounting.play();
        toolbarManager.setOnReports(() -> reportsWindow.show(primaryStage));
        toolbarManager.setOnRunSeveral(() -> runsWindow.show(primaryStage));
        toolbarManager.setOnAllRuns(() -> allRunsWindow.show(primaryStage));
        if (RunsWindow.takeSeveralAsked(config.projectPath())) Platform.runLater(() -> runsWindow.show(primaryStage));
        toolbarManager.setOnVersions(() -> versionsWindow.show(primaryStage));
        toolbarManager.setOnAssistant(() -> assistantWindow.show(primaryStage));
        // The pilot is the core's; the window hears it from the start so the bar's mark is true before it opens.
        toolbarManager.setPilot(() -> pilotWindow.show(primaryStage),
                () -> pilotWindow.running() ? " ●" : pilotWindow.starting() ? " …" : "");
        pilotWindow.watch();

        // --- 1. Top Bar Construction (edit controls left, project actions centered, run controls right) ---
        // A BorderPane, not a FlowPane. Only the *center* group wraps; left and right are pinned to their
        // edges and never move when it does. A FlowPane cannot centre its middle child — it packs all three
        // units from the leading edge — which is why the project buttons used to sit left-aligned and why the
        // run cluster drifted with them. Each group is still an indivisible unit (its own HBox/FlowPane).
        HBox editControls = toolbarManager.createEditGroup();
        editControls.setAlignment(Pos.CENTER_LEFT);
        // The open bots' switcher, the ribbon's leftmost (plan 2026-11-29 phase 4).
        if (switcher != null) editControls.getChildren().addFirst(switcher);

        OverflowBar executionControls = toolbarManager.createExecutionGroup();
        this.identityCluster = new IdentityCluster();
        HBox rightContainer = new HBox(10, executionControls, identityCluster.node());
        rightContainer.setAlignment(Pos.CENTER_RIGHT);
        rightContainer.setMinWidth(0);
        // Breathing room against the window edge, mirroring the padding createEditGroup() applies on its side.
        rightContainer.setPadding(new Insets(0, 10, 0, 0));

        Node captureControls = toolbarManager.createCentre();

        BorderPane topBar = new BorderPane();
        this.topBar = topBar;
        topBar.setLeft(editControls);
        topBar.setCenter(captureControls);
        topBar.setRight(rightContainer);
        BorderPane.setAlignment(editControls, Pos.CENTER_LEFT);
        BorderPane.setAlignment(rightContainer, Pos.CENTER_RIGHT);
        // Padding lives in .main-toolbar (blocks.css), not here: a setPadding call marks the property as
        // set by the author, which CSS may no longer override — so styling the bar's chrome in one place
        // requires *not* also setting it inline.
        topBar.getStyleClass().add("main-toolbar");
        // Width is free to shrink; height is *not*, and the asymmetry is the whole point. JavaFX reads the
        // **scene root's** minimum to decide the Stage's, so root.setMinHeight(0) below is what keeps a label
        // growing on click (or a new wrap row) from pushing the window outwards — clamping this bar as well
        // buys nothing there and costs everything here: the root VBox's shrink pass treats every child as a
        // candidate regardless of Vgrow, splitting the deficit evenly and clamping each at its own min. The
        // canvas ScrollPane's preferred height tracks the block list, so on any real bot the root is
        // permanently over-subscribed — a bar with min height 0 then takes its share down to nothing, and
        // since JavaFX doesn't clip a Region, its buttons paint upward over the menu bar. Pinning min to pref
        // makes the bar refuse the shrink; mainSplit (min 0, Vgrow.ALWAYS) absorbs it instead, as it should.
        topBar.setMinWidth(0);
        // Why the run cluster needs telling how wide it may be: BorderPane lays its right child out at that
        // child's *preferred* width, and a wrapping group's preferred width is "whatever fits on one row".
        // Left alone it would therefore behave exactly like the HBox it replaced — pinned to one line, with
        // the centre group absorbing every pixel the window loses. Tying it to a share of the bar means it
        // stays one row while there is room for one (the share exceeds the cluster's natural width on any
        // normal window) and starts wrapping only once the bar is genuinely tight — which is the point at
        // which the centre group would otherwise have been wrapping alone.
        // ...and why the share alone was not enough: a *floor* under a BorderPane's right child is a floor
        // under the whole bar. BorderPane lays its edge children out at their preferred width and gives the
        // centre the remainder — it does not shrink an edge child when there is no remainder, and a Region
        // does not clip, so past the point where left + floor exceeds the bar the run cluster simply painted
        // over the capture group. The share is therefore capped by what is actually free: the bar less the
        // edit group, less the identity cluster, less the room the centre is owed. Once that cap bites the
        // cluster wraps and then folds into its `»` menu, which is the behaviour the overflow bar exists for.
        Node identityNode = identityCluster.node();
        executionControls.prefWidthProperty().bind(Bindings.createDoubleBinding(() -> {
            double share = Math.max(EXEC_MIN_WRAP_PX, topBar.getWidth() * EXEC_WIDTH_SHARE);
            double free = topBar.getWidth() - editControls.prefWidth(-1) - identityNode.prefWidth(-1)
                    - rightContainer.getSpacing() - rightContainer.getPadding().getRight() - CENTRE_RESERVE_PX;
            return Math.max(EXEC_FLOOR_PX, Math.min(share, free));
        }, topBar.widthProperty(), editControls.widthProperty(), identityNode.layoutBoundsProperty()));
        // The centre group gets whatever the two edges leave, which BorderPane hands it without being asked.
        // It needs no width binding of its own: an OverflowBar answers a width-less height query against the
        // width it is currently laid out at, and — unlike the FlowPane it replaced — the answer is bounded by
        // its row cap, so the height this bar reserves can no longer be the height of four rows of buttons.
        topBar.setPrefHeight(Region.USE_COMPUTED_SIZE);
        topBar.setMinHeight(Region.USE_PREF_SIZE);
        // And the belt to that brace: a Region does not clip, so any future disagreement about the bar's
        // height paints over the menu bar rather than being cut off at it. This is the cut.
        Rectangle topBarClip = new Rectangle();
        topBarClip.widthProperty().bind(topBar.widthProperty());
        topBarClip.heightProperty().bind(topBar.heightProperty());
        topBar.setClip(topBarClip);

        VBox toolbarColumn = new VBox(topBar, waitBar.node());
        toolbarColumn.setMinWidth(0);
        toolbarColumn.setMinHeight(Region.USE_PREF_SIZE);

        // --- 2. Left Panel: File Explorer ---
        // Fill the column (no maxWidth cap) so the tree occupies the full width the divider gives it —
        // otherwise a capped explorer leaves dead space to its right when the divider is dragged out.
        // The *drag range* is bounded separately, by clampExplorerWidth() on the split's divider: capping
        // the node here (as this used to) is what reintroduces the dead space.
        VBox fileExplorer = fileExplorerManager.createView();
        fileExplorer.setMinWidth(EXPLORER_MIN_WIDTH);
        fileExplorer.setMaxWidth(Double.MAX_VALUE);
        // Keep the left column's size on window resize (don't let it swallow the canvas).
        SplitPane.setResizableWithParent(fileExplorer, false);

        // --- 3. Center: Code Canvas ---
        editorCanvas = new EditorCanvas(codeEditorService, eventBus, state.isReaderMode(),
                config.projectName(), this::switchToEditorMode,
                () -> PluginOwners.absent(config), () -> actions.openPlugins(PluginsWindow.Section.BROWSE),
                () -> EditorCanvas.loadProblemLines(PluginHost.failures(), libraryService.unresolved()),
                () -> actions.openPlugins(PluginsWindow.Section.INSTALLED), PluginHost::devBuilds);
        editorCanvas.setIdleFill(true);
        // What the last plugin change broke, under its own banner: read at open and after each change.
        checkBroken();
        eventBus.subscribe(CoreApplicationEvents.LibrariesChangedEvent.class, e -> checkBroken(), true);
        // A plugin's files in a folder it was written in before 2026-10-27, with the move one button away.
        checkHolders();
        eventBus.subscribe(CoreApplicationEvents.LibrariesChangedEvent.class, e -> checkHolders(), true);
        eventBus.subscribe(CoreApplicationEvents.MigrateRequestedEvent.class, e -> openMigrate(), true);
        eventBus.subscribe(CoreApplicationEvents.MigratedEvent.class, e -> {
            if (reviewPanel != null) reviewPanel.refresh();
            checkBroken();
        }, true);

        // Its tab, beside which a picture, a data file or a library class opens to be read. Landing on a block
        // (an error row, a Structure row, a paused debugger) brings the canvas back in front of them.
        // Since 2026-10-13 one tab per open Java file, the canvas shown below the strip for the selected one:
        // selecting a tab switches the file, and a switch made anywhere else brings its tab forward.
        centerTabs = new CenterTabs(editorCanvas.node());
        centerTabs.setEditor(codeEditorService::switchToFile,
                () -> state.getActiveFile() == null ? null : state.getActiveFile().getPath());
        fileExplorerManager.setOnOpen(centerTabs::showCanvas, centerTabs::openResource);
        eventBus.subscribe(CoreApplicationEvents.BlockHighlightEvent.class, e -> {
            if (e.block() != null) centerTabs.showCanvas();
        }, true);
        eventBus.subscribe(CoreApplicationEvents.UIBlocksUpdatedEvent.class, e -> centerTabs.follow(), true);
        eventBus.subscribe(CoreApplicationEvents.ProjectFilesChangedEvent.class, e -> centerTabs.closeMissing(),
                true);

        // Navigate ▸ — the popups land on blocks through this canvas, so they are wired once it exists. Find
        // Usages and a debug frame land the same way, from their tabs.
        NavigationPopups navigation = new NavigationPopups(primaryStage, config, state, codeEditorService,
                editorCanvas, centerTabs);
        fileExplorerManager.setOnReveal(editorCanvas::scrollToBlock);
        usagesPanel = new UsagesPanel(config, state, u -> navigation.revealOffset(u.file(), u.start()));
        actions.setOnReveal(u -> navigation.revealOffset(u.file(), u.start()));
        revealer = u -> navigation.revealOffset(u.file(), u.start());
        eventBus.subscribe(CoreApplicationEvents.RevealRequestedEvent.class,
                event -> navigation.revealOffset(event.file(), event.offset()), true);
        debugPanel = new DebugPanel(eventBus, f -> navigation.revealLine(f.file(), f.line()));
        // A trace line lands the way a debug frame does: by its class's file and its line.
        if (tracePanel != null) tracePanel.dispose();
        tracePanel = new TracePanel(eventBus, config.projectPath(), config.sourceRoot(), projectSettingsService, navigation::revealLine);
        runConsole.trace(tracePanel);
        if (reportsPanel != null) reportsPanel.dispose();
        // A problem's line is revealed in the project's window, brought in front of the Reports window.
        reportsPanel = new ReportsPanel(eventBus, config.projectPath(), config.sourceRoot(), (file, line) -> {
            primaryStage.toFront();
            navigation.revealLine(file, line);
        });
        reportsWindow.content(reportsPanel.node());
        // The same pause, on the canvas: a value chip beside each live variable. It keeps itself subscribed.
        new LiveValues(eventBus, state);
        navigation.wire(menuBarManager, binding -> {
            selectBottomTab(BottomTab.USAGES);
            usagesPanel.search(binding);
        });
        menuBarManager.setOnNavigate(Shortcuts.FIND_ACTION, () -> toolbarManager.findAction(primaryStage));
        // A block's right-click Go to Definition highlights the block first, so it is Navigate ▸'s own action.
        eventBus.subscribe(CoreApplicationEvents.GoToDefinitionRequestedEvent.class,
                e -> navigation.goToDeclaration(), true);
        // A pause brings the Debug tab forward, as an IDE's debugger window does; resuming leaves it where it is.
        // Only while the tab is there: a snapshot landing after the session ended must not bring it back.
        eventBus.subscribe(CoreApplicationEvents.DebugSnapshotEvent.class, e -> {
            if (bottomTabs != null && bottomTabs.isShown(BottomTab.DEBUG)) bottomTabs.select(BottomTab.DEBUG);
        }, true);

        // --- 4. The status bar's list: Problems and To review ---
        // A compile with errors no longer raises anything: the blocks are marked and the badge counts them.
        diagnosticsPanel = new DiagnosticsPanel(diagnosticsManager, editorCanvas::scrollToBlock,
                count -> { if (statusBar != null) statusBar.problems(count); });

        // What the last refactor changed and could not finish. Scanned from the sources, never cached.
        reviewPanel = new ReviewPanel(config, state, new ReviewPanel.Actions() {
            @Override
            public void reveal(ReviewService.Item item) {
                revealMarkedFunction(item);
            }

            @Override
            public void rename(ReviewService.Item item, String newName) {
                withMarkedFunction(item, (method, owner) -> SignatureEdits.edit(codeEditorService, owner, method,
                        draft -> new FunctionDraft(newName, draft.returnType(), draft.parameters())));
            }

            @Override
            public void delete(ReviewService.Item item) {
                withMarkedFunction(item, (method, owner) -> SignatureEdits.delete(codeEditorService, owner, method));
            }

            @Override
            public void redraw(Path file) {
                redrawIfActive(file);
            }

            @Override
            public void migrate(Class<?> from, Class<?> to) {
                openMigration(from, to);
            }

            @Override
            public void removeMigrationMethods() {
                migrationActions().removeMethods(toldInADialog());
            }

            @Override
            public void openMigrate() {
                UIManager.this.openMigrate();
            }

            @Override
            public EditPort edits() {
                return codeEditorService.edits();
            }

            @Override
            public Stage owner() {
                return primaryStage;
            }

            @Override
            public void found(List<ReviewService.Item> marks, int rows) {
                if (statusBar != null) statusBar.toReview(rows);
                fileExplorerManager.toReview(marks.stream().map(ReviewService.Item::file).toList());
            }
        });
        // A managed value's right-click Migrate type…: the same window, the plugin's replacement preselected.
        eventBus.subscribe(CoreApplicationEvents.MigrateTypeRequestedEvent.class,
                e -> openMigration(e.from(), null), true);
        // …and Switch uses to its copy, for that one value: what happened is said in a dialog, the canvas's own
        // status having no room for the uses left.
        eventBus.subscribe(CoreApplicationEvents.SwitchUsesRequestedEvent.class,
                e -> migrationActions().switchUses(e.from(), null, java.util.Set.of(e.name()), toldInADialog()),
                true);

        Map<BottomTab, Node> tabContents = new EnumMap<>(BottomTab.class);
        tabContents.put(BottomTab.RUN, runConsole.node());
        tabContents.put(BottomTab.TERMINAL, terminalPane.node());
        tabContents.put(BottomTab.USAGES, usagesPanel.node());
        tabContents.put(BottomTab.DEBUG, debugPanel.node());
        BottomTabs tabs = new BottomTabs(tabContents);
        bottomTabs = tabs;
        TabPane bottomTabPane = tabs.node();
        // The first shell starts when the Terminal tab is first shown, never at open.
        Tab terminalTab = tabs.tabs().get(BottomTab.TERMINAL);
        bottomTabPane.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (now == terminalTab) terminalPane.activate();
        });
        // Terminal: View ▸ Terminal, and always in dev mode, which a settings change may turn on or off.
        StudioProjectSettings openSettings = projectSettingsService.current();
        tabs.keepTerminal(openSettings != null && openSettings.devMode());
        menuBarManager.bindTerminal(tabs.terminalProperty(), tabs.terminalKeptProperty());
        // Each scene's handlers act on its own tabs only: a rebuilt scene's old ones stay subscribed, doing nothing.
        eventBus.subscribe(CoreApplicationEvents.SettingsChangedEvent.class,
                e -> { if (bottomTabs == tabs) tabs.keepTerminal(e.settings().devMode()); }, true);
        // Debug: there while a debug session lasts; a pause brings it forward (above).
        eventBus.subscribe(CoreApplicationEvents.DebugSessionStartedEvent.class,
                e -> { if (bottomTabs == tabs) tabs.show(BottomTab.DEBUG); }, true);
        eventBus.subscribe(CoreApplicationEvents.DebugSessionFinishedEvent.class,
                e -> { if (bottomTabs == tabs) tabs.hide(BottomTab.DEBUG); }, true);

        // --- 5. Layout Assembly ---
        SplitPane verticalSplit = new SplitPane();
        verticalSplit.setOrientation(Orientation.VERTICAL);
        verticalSplit.getItems().addAll(centerTabs.node(), bottomTabPane);
        verticalSplit.setDividerPositions(0.82);

        SplitPane mainSplit = new SplitPane();
        mainSplit.setOrientation(Orientation.HORIZONTAL);
        mainSplit.getItems().addAll(fileExplorer, verticalSplit);
        mainSplit.setDividerPositions(0.25);
        clampExplorerWidth(mainSplit);
        // Same reason as the toolbar's clamps: a SplitPane's computed minimum is the sum of its items', and
        // the file explorer carries a real EXPLORER_MIN_WIDTH floor. Left unclamped that floor reaches the
        // Stage and becomes a minimum window size the user can't drag below.
        mainSplit.setMinWidth(0);
        mainSplit.setMinHeight(0);

        // Both splits and every tab exist by now, so the remembered arrangement can go straight over the
        // defaults set above — before the scene is shown, so nothing is seen to jump into place.
        workspaceLayout = new WorkspaceLayoutStore(
                projectSettingsService, mainSplit, verticalSplit, tabs, centerTabs,
                config.projectPath());
        workspaceLayout.restore();
        // The project opens on the file its tabs were left showing, so it is parsed once, not after the entry point.
        codeEditorService.openFirst(centerTabs.restoredFront());

        // "Ready" unless the open had something to report — the migrations and the restore pass changed the
        // project on disk, and a change made on the user's behalf that nobody is told about is indistinguishable
        // from corruption. The tooltip carries the rest when there was more than one line.
        statusLabel = new Label(openReport.isEmpty() ? "Ready" : openReport.getFirst());
        if (openReport.size() > 1) statusLabel.setTooltip(new Tooltip(String.join("\n", openReport)));
        statusLabel.setId("status-label");
        // The status line sits in the status bar (2026-11-13), between the bot's name and the badge whose list
        // holds what the Errors and Review tabs held. The bar carries the band's fill, hairline and padding.
        statusBar = new ProjectStatusBar(config.projectName(), statusLabel, diagnosticsPanel.node(),
                reviewPanel.node(), reviewPanel::refresh);
        statusBar.sdk(libraryService.currentSdkVersion());
        statusBar.problems(DiagnosticsPanel.counts(diagnosticsManager.getDiagnostics()).problems());
        // Read now that the bar and chip exist, so a run that waits already shows at once.
        waits.polling();
        eventBus.subscribe(CoreApplicationEvents.LibrariesChangedEvent.class, e -> {
            if (statusBar != null) statusBar.sdk(libraryService.currentSdkVersion());
            if (reviewPanel != null) reviewPanel.refresh();
        }, true);
        // The badge counts what there is to review from the start, not from the first open of its list, and again
        // a moment after each compile settles: a refactor through the core (a signature edit, a rename) writes its
        // marks into files the user may not be looking at, and each such edit is followed by a compile.
        reviewPanel.refresh();
        reviewRescan.setOnFinished(e -> { if (reviewPanel != null && !disposed) reviewPanel.refresh(); });
        eventBus.subscribe(CoreApplicationEvents.DiagnosticsUpdatedEvent.class, e -> reviewRescan.playFromStart(), true);

        VBox root = new VBox(menuBarManager.getMenuBar(), toolbarColumn, mainSplit, statusBar.node());
        VBox.setVgrow(mainSplit, Priority.ALWAYS);
        // Initialize with the current theme - add the appropriate theme class
        ThemedWindows.applyThemeClass(root);

        // Store references for theme switching
        this.root = root;

        // The only clamp the Stage actually reads: JavaFX derives a window's minimum size from the scene
        // root's computed minimum. Clamping here is therefore both necessary and sufficient — the children's
        // own honest minimums never reach the Stage through it, which is why the toolbar above keeps its.
        root.setMinWidth(0);
        root.setMinHeight(0);

        // The window going away is one more way this project ends (e.g. the window manager closes it without
        // routing through shutdown()) — release the same things dispose() does, idempotently.
        primaryStage.setOnHidden(e -> dispose());

        // Unsized, like the loading screen and the Runner. A Scene built with a width and height carries that
        // size onto the Stage it is set on — and when the Stage is maximized the window manager refuses the
        // resize while the Scene keeps its 1000×700 anyway, so the editor laid itself out at 1000×700 inside a
        // full-screen window and the rest was the black nothing behind it. That was the black border.
        Scene scene = new Scene(root);
        this.scene = scene;

        // Block "state" styling (highlight / error / breakpoint / read-only) via pseudo-classes.
        ThemedWindows.addStylesheet(scene);

        // Global Key Handlers
        KeyCombination copyCombo = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);
        KeyCombination pasteCombo = new KeyCodeCombination(KeyCode.V, KeyCombination.SHORTCUT_DOWN);

        // On the root, not the scene: the shell keeps one scene and swaps roots into it (BotMakerStudio), so a
        // filter on this scene would never see a key.
        root.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getTarget() instanceof javafx.scene.control.TextInputControl) {
                return;
            }
            if (copyCombo.match(event)) {
                eventBus.publish(new CoreApplicationEvents.CopyRequestedEvent());
                event.consume();
            } else if (pasteCombo.match(event)) {
                eventBus.publish(new CoreApplicationEvents.PasteRequestedEvent());
                event.consume();
            }
        });

        return scene;
    }

    /**
     * "Improve this bot" — flips the installed bot from Reader to Editor mode. Requires no GitHub account (the
     * fork/branch only materializes at PR time): it drops the local opt-in marker, commits the current state
     * locally so there's a restore point, then reloads so every block re-renders with its controls.
     */
    private void switchToEditorMode() {
        try {
            ProjectMode.switchToEditor(config.projectPath());
        } catch (IOException ex) {
            ThemedWindows.alert(Alert.AlertType.ERROR, "Couldn't switch to Editor mode: " + ex.getMessage(),
                    ButtonType.OK).showAndWait();
            return;
        }
        state.setReaderMode(false);
        // Commit the as-installed state locally (best-effort) so "Editor mode" has a clean starting point.
        // Daemon: a git commit that hangs must not keep the JVM alive after the user closes the window.
        Thread commit = new Thread(() -> {
            Checkpoints.take(config.projectPath(), VersionOrigin.SAFETY,
                    "Start editing (switched from Reader mode)");
            Platform.runLater(() ->
                    eventBus.publish(new CoreApplicationEvents.ProjectReloadRequestedEvent()));
        }, "reader-to-editor");
        commit.setDaemon(true);
        commit.start();
    }

    /** Applies the current theme CSS class to the stored scene root. */
    private void applyThemeToScene() {
        ThemedWindows.applyThemeClass(root);
    }

    /**
     * Project ▸ Review Changes: opens the status bar's list, which re-reads the marks. The only way in besides the
     * badge itself, and the one a user who has just closed a migration dialog will look for.
     */
    private void openReview() {
        if (statusBar != null) statusBar.open();
    }

    /** The migration window on {@code from}'s values; once applied, the Review list re-read. */
    private void openMigration(Class<?> from, Class<?> to) {
        if (from == null || reviewPanel == null) return;
        // The window, never the review list's: that is the status bar's popup now, gone at the first click away.
        MigrationWindow.open(primaryStage, config, state, from, to, this::redrawIfActive, reviewPanel::refresh);
    }

    /** Migrate, over what the last plugin change broke; once it writes, the Review list and the banner re-read. */
    private void openMigrate() {
        if (reviewPanel == null) return;
        MigrateWindow.open(primaryStage, config, state, eventBus, this::redrawIfActive, () -> {
            reviewPanel.refresh();
            checkBroken();
        }, from -> openMigration(from, null));
    }

    /** Which read of {@link #checkHolders} is the newest: an older answer is dropped. */
    private long holdersAsked;

    /** While a move is planned or written, so a second press of the banner's button starts no second one. */
    private boolean movingHolders;

    /**
     * Puts up or takes down the banner offering to move a plugin's files into the folder Studio writes them in
     * ({@link HolderMove}). A move that would not compile offers nothing: the files are the plugin's where they are.
     */
    private void checkHolders() {
        if (editorCanvas == null || state.isReaderMode() || PluginHost.pluginFiles().isEmpty()) {
            if (editorCanvas != null) editorCanvas.showHolderMove("", () -> {});
            return;
        }
        long asked = ++holdersAsked;
        Supplier<BotIndex> index = BotSources.prepareIndex(config, state);
        Thread worker = new Thread(() -> {
            String text;
            try {
                // Read without bindings first: the bound parse and the compile only when a file is outside.
                Map<Path, String> sources = new LinkedHashMap<>();
                BotSources.scan(config, state, sources::put);
                text = !HolderMove.anyOutside(sources, PluginHost.pluginFiles()) ? ""
                        : HolderMove.plan(index.get(), config, PluginHost.pluginFiles())
                        .filter(Refactor.Planned.class::isInstance)
                        .map(plan -> HolderMove.offer(config, (Refactor.Planned) plan)).orElse("");
            } catch (RuntimeException | LinkageError e) {
                text = "";
            }
            String found = text;
            Platform.runLater(() -> {
                if (asked == holdersAsked && editorCanvas != null) editorCanvas.showHolderMove(found, this::moveHolders);
            });
        }, "holder-check");
        worker.setDaemon(true);
        worker.start();
    }

    /** The banner's button: the move planned again over the buffers as they are now, a safety version first. */
    private void moveHolders() {
        if (movingHolders) return;
        movingHolders = true;
        Supplier<BotIndex> index = BotSources.prepareIndex(config, state);
        ProjectState.Snapshot before = state.snapshot();
        Thread worker = new Thread(() -> {
            Optional<Refactor.Outcome> outcome;
            try {
                outcome = classFiles.planHolderMove(index.get(), before);
            } catch (RuntimeException | LinkageError e) {
                outcome = Optional.of(new Refactor.Refused("The move could not be planned: " + e.getMessage()));
            }
            Optional<Refactor.Outcome> planned = outcome;
            Platform.runLater(() -> {
                movingHolders = false;
                switch (planned.orElse(null)) {
                    case null -> { }
                    case Refactor.Refused refused -> RefusalDialog.show(primaryStage, "The plugin files weren't moved",
                            refused, Refactors.reveal(codeEditorService), fix -> { });
                    case Refactor.Planned plan -> {
                        try {
                            ThemedWindows.alert(Alert.AlertType.INFORMATION, classFiles.applyHolderMove(plan)).show();
                        } catch (IOException failed) {
                            ThemedWindows.alert(Alert.AlertType.ERROR, "The move stopped "
                                    + "part-way (" + failed.getMessage() + "). Versions has the project as it was "
                                    + "before.").show();
                        }
                    }
                }
                checkHolders();
            });
        }, "holder-move");
        worker.setDaemon(true);
        worker.start();
    }

    /** Which read of {@link #checkBroken} is the newest: an older answer is dropped. */
    private long brokenAsked;

    /**
     * Puts up or takes down the canvas's migrate banner: how many old elements the bot uses that the last plugin
     * change broke, or the deprecated ones a plugin ships a rule for. Nothing is parsed when nothing changed and no
     * plugin ships a rule; otherwise the bot is compiled twice, on a worker.
     */
    private void checkBroken() {
        if (editorCanvas == null || state.isReaderMode()) return;
        long asked = ++brokenAsked;
        List<String> classpath = state.getResolvedClasspath();
        if (ApiCache.shared().previous(config.projectPath(), classpath).equals(classpath)
                && !PluginRules.shared().mayShip(classpath)) {
            editorCanvas.showBroken(MigrateWindow.Pending.NONE, this::openMigrate);
            return;
        }
        Supplier<BotIndex> index = BotSources.prepareIndex(config, state);
        Thread worker = new Thread(() -> {
            MigrateWindow.Pending count;
            try {
                count = MigrateWindow.pendingSince(index.get(), config.projectPath());
            } catch (RuntimeException | LinkageError e) {
                count = MigrateWindow.Pending.NONE;
            }
            MigrateWindow.Pending found = count;
            Platform.runLater(() -> {
                if (asked == brokenAsked && editorCanvas != null) editorCanvas.showBroken(found, this::openMigrate);
            });
        }, "migrate-check");
        worker.setDaemon(true);
        worker.start();
    }

    /** The steps after a migration, owned by the main window, the Review list re-read after each. */
    private MigrationActions migrationActions() {
        return new MigrationActions(config, state, () -> primaryStage, this::redrawIfActive, reviewPanel::refresh);
    }

    /** What a step after a migration did, in a dialog once it is done. */
    private static MigrationActions.Told toldInADialog() {
        return MigrationActions.Told.atTheEnd(told -> ThemedWindows.alert(
                javafx.scene.control.Alert.AlertType.INFORMATION, told).show());
    }

    /** Draws {@code file} again from its buffer when it is the one on screen, after a rewrite underneath it. */
    private void redrawIfActive(Path file) {
        Path active = state.getActiveFile() == null ? null : state.getActiveFile().getPath();
        if (file.equals(active)) codeEditorService.switchToFile(file);
    }

    /**
     * Takes the user to the function a review row names: opens its file if it isn't the active one, then
     * scrolls its block into view and highlights it.
     *
     * <p>The block is found on the next pulse, not now: switching files re-parses and re-renders the canvas,
     * and the block this row is about does not exist until that has happened.
     */
    private void revealMarkedFunction(ReviewService.Item item) {
        if (item != null) reveal(item.file(), item.function());
    }

    /** {@code function} of {@code file} scrolled into view, the file opened first unless it is the active one. */
    private void reveal(Path file, String function) {
        if (editorCanvas == null) return;
        Path active = state.getActiveFile() == null ? null : state.getActiveFile().getPath();
        // Compared as switchToFile keeps them: the core names a file absolute, the editor as it opened it.
        if (active == null || !active.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) {
            codeEditorService.switchToFile(file);
        }
        Platform.runLater(() -> codeEditorService.getRootBlock()
                .map(root -> functionBlock(root, function))
                .ifPresent(editorCanvas::scrollToBlock));
    }

    /**
     * Opens {@code item}'s function and hands its declaration — the canvas's own tree, which the header's
     * gestures edit — to {@code then}, once the file is drawn, then re-reads the Review list. The function is
     * the one carrying the row's mark, not the first of its name: a rename or delete must not land on an
     * overload.
     */
    private void withMarkedFunction(ReviewService.Item item,
                                    java.util.function.BiConsumer<MethodDeclaration, javafx.stage.Window> then) {
        revealMarkedFunction(item);
        Platform.runLater(() -> {
            List<MethodDeclarationBlock> named = new ArrayList<>();
            codeEditorService.getRootBlock().ifPresent(root -> functionBlocks(root, item.function(), named));
            named.stream()
                    .map(block -> block.getAstNode() instanceof MethodDeclaration md ? md : null)
                    .filter(md -> md != null && ReviewMarks.openEntriesOf(md).equals(item.entries()))
                    .findFirst()
                    .ifPresent(md -> then.accept(md, primaryStage));
            reviewPanel.refresh();
        });
    }

    /**
     * Takes the user to {@code method} of {@code file}, the Assistant window's link to a method an edit changed: the
     * project's window in front, the file opened if it is not the active one, its block scrolled to on the next pulse.
     * By name, as a review row's: an overload lands on the first. The class only names the link.
     */
    private void revealMethod(Path file, String className, String method) {
        if (editorCanvas == null) return;
        primaryStage.toFront();
        reveal(file, method);
    }

    private static void functionBlocks(CodeBlock block, String name, List<MethodDeclarationBlock> out) {
        if (block instanceof MethodDeclarationBlock method && name.equals(method.getMethodName())) out.add(method);
        if (!(block instanceof BlockWithChildren parent)) return;
        for (CodeBlock child : parent.getChildren()) functionBlocks(child, name, out);
    }

    /**
     * The {@code MethodDeclarationBlock} for {@code name} anywhere under {@code block}, or null. By name
     * because that is what a mark records — an overload pair resolves to the first, which is the same function
     * on screen to within a scroll.
     */
    private static CodeBlock functionBlock(CodeBlock block, String name) {
        if (block instanceof MethodDeclarationBlock method && name.equals(method.getMethodName())) {
            return method;
        }
        if (!(block instanceof BlockWithChildren parent)) return null;
        for (CodeBlock child : parent.getChildren()) {
            CodeBlock found = functionBlock(child, name);
            if (found != null) return found;
        }
        return null;
    }

    /** Raises a bottom tab, adding it when it is not there. A no-op before {@code createScene()} has built them. */
    private void selectBottomTab(BottomTab which) {
        if (bottomTabs != null) bottomTabs.select(which);
    }

    /**
     * Puts the canvas in its "Loading project…" state, for the gap between the window appearing and the entry
     * point being parsed. A no-op before {@code createScene()} has built the canvas.
     */
    public void showEditorLoading() {
        if (editorCanvas != null) editorCanvas.showLoading();
    }

    public void setOnSelectProject(Consumer<Void> callback) { this.onSelectProject = callback; }

    /** Sets what opens another bot in this window: the Runs window's <i>Start more</i> of another bot. */
    public void setOnOpenBot(Consumer<Path> callback) { this.onOpenBot = callback; }

    private void showRunsOfThisBot() {
        runsWindow.show(primaryStage);
    }

    /**
     * Asks the core what the runs asked for would be dealt, or starts them: the Runs window's ask, made off the FX
     * thread. The window's edits are read on the FX thread, as the assistant's {@code runSeveral} reads them; a
     * toolkit that no longer answers (the window closing) refuses the ask rather than holding it.
     */
    private CoreEvent.RunsStarted runSeveral(SeveralAsk ask) {
        CompletableFuture<EditPort> edits = new CompletableFuture<>();
        Platform.runLater(() -> edits.complete(codeEditorService.edits()));
        EditPort port;
        try {
            port = edits.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The window closed before the runs were asked for.");
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("The window did not answer; the runs were not asked for.");
        }
        if (!(port instanceof CoreEdits core)) {
            throw new IllegalStateException("Several runs at once need BotMaker's core, which this window has not.");
        }
        return core.runSeveral(ask);
    }

    /**
     * Help ▸ Core dashboard: asks the core for a fresh one-time link, off the FX thread, and opens it in the browser.
     * A link is good once, so each click asks again.
     */
    private void openCoreDashboard() {
        if (!(codeEditorService.edits() instanceof CoreEdits core)) return;
        Thread.ofVirtual().name("core-dashboard").start(() -> core.dashboardLink().ifPresentOrElse(
                link -> BrowserLauncher.open(link.toString()),
                () -> Platform.runLater(() -> ThemedWindows.alert(Alert.AlertType.ERROR,
                        "BotMaker's core gave no dashboard link: it may have stopped.").show())));
    }

    /** Sets what Project ▸ Get More Bots does: the shell's home, at its Get more bots section. */
    public void setOnGetMoreBots(Runnable callback) { this.onGetMoreBots = callback; }

    /**
     * Sets what View ▸ Preview as user does. The shell owns it rather than this window, because the answer is
     * to build a <em>different</em> window — see {@link ProjectWindow}.
     */
    public void setOnPreviewAsUser(Runnable callback) { this.onPreviewAsUser = callback; }

    /** Sets what <i>Runs (n) ↗</i> does: Home on this bot's run page. The shell owns Home. */
    public void setOnRunsPage(Runnable callback) { this.onRunsPage = callback; }

    /** The folder of the bot this window edits. */
    public Path projectDir() {
        return config.projectPath();
    }

    /** Opens this bot's Parameters window: Home's run page's <i>▸ Settings</i>. */
    public void openParameters() {
        actions.openParameters();
    }

    /** Lands on {@code use} in this bot's code: a run page's <i>Open in code</i> (plan phase 5b). */
    public void revealUse(Usages.Usage use) {
        revealer.accept(use);
    }

    /** Counts this bot's live runs off the FX thread, for <i>Runs (n) ↗</i>. */
    private void countRuns() {
        if (!countingRuns.compareAndSet(false, true)) return;
        Path dir = config.projectPath();
        Thread.ofVirtual().name("editor-runs-count").start(() -> {
            try {
                int live = LiveRunsView.of(RunRegistry.ofThisPc()).groupOf(dir).map(g -> g.runs().size()).orElse(0);
                if (live != liveRuns) {
                    liveRuns = live;
                    Platform.runLater(toolbarManager::runsChanged);
                }
            } catch (RuntimeException unreadable) {
                // The registry unreadable for now; the next count says.
            } finally {
                countingRuns.set(false);
            }
        });
    }
}
