// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.plugin.api.Runs;
import com.botmaker.plugin.api.toolbar.ActionContext;
import com.botmaker.plugin.api.toolbar.EnabledWhen;
import com.botmaker.plugin.api.toolbar.ToolbarItem;
import com.botmaker.plugin.host.PluginCoordinate;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.studio.util.BrowserLauncher;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.events.EventBus;
import com.botmaker.core.plugin.HostActionContext;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginHost.PluginBar;
import com.botmaker.core.project.StudioProjectSettings;
import com.botmaker.studio.services.ProjectSettingsService;
import com.botmaker.core.run.RunEntries;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitMenuButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class ToolbarManager {

    /**
     * How many rows either toolbar group may wrap onto before the rest goes into its {@code »} menu. Two,
     * because the bar sits between the menu bar and the canvas: a third row is already more toolbar than most
     * windows have room for above the code.
     */
    private static final int TOOLBAR_MAX_ROWS = 2;

    private final EventBus eventBus;
    private final ProjectSettingsService settings;
    // Controls
    private Button undoButton, redoButton;
    private SplitMenuButton runButton;
    private Button unifiedStopButton;
    private SplitMenuButton recordButton;
    private CoreEvent.Recording recording = new CoreEvent.Recording(CoreEvent.Recording.State.OFF, "", "");
    /** The absolute path of the last video saved, empty before one. */
    private String lastVideo = "";
    private Button stepOverButton, continueButton;
    /** The Run split button's choice while no project keeps it. */
    private RunChoice lastRunChoice = RunChoice.RUN;
    /** The plugin tabs, most recent first, while no project is open to keep them. */
    private List<String> sessionTabs = List.of();

    /** Opens the Parameters dialog; the same action the Project menu fires. */
    private Runnable onParameters;
    private Runnable onPlugins;
    /** Shows the Reports window, read again; wired by {@link UIManager}. */
    private Runnable onReports;
    /** ▶ Run's <i>Run several…</i> and <i>Show all runs on this PC</i>; wired by {@link UIManager}. */
    private Runnable onRunSeveral;
    private Runnable onAllRuns;
    /** Shows the Versions window, read again; wired by {@link UIManager}. */
    private Runnable onVersions;
    /** Shows the Assistant window; wired by {@link UIManager}. */
    private Runnable onAssistant;
    private Runnable onPilot;
    private Supplier<String> pilotMark = () -> "";

    /** <i>Runs (n) ↗</i>: this bot's run page on Home, and its live runs' count. */
    private Runnable onRunsPage;
    private Supplier<String> runsMark = () -> "";
    /** Opens the program-shape overlay authoring editor; wired by {@link UIManager}. */
    private Runnable onOverlayEditor;
    /** Rebuilds the bar in place after a plugin tab is picked; wired by {@link UIManager}. */
    private Runnable onRebuildBar;

    private enum AppState { IDLE, RUNNING, DEBUGGING }
    private AppState currentAppState = AppState.IDLE;
    /** Whether the debug session is paused, so Step and Continue can be pressed; kept across a rebuild. */
    private boolean debugPaused;
    /** Whether a refresh of the bar is queued after the plugin writes being made now. */
    private boolean refreshQueued;

    public ToolbarManager(EventBus eventBus, ProjectSettingsService settings) {
        this.eventBus = eventBus;
        this.settings = settings;
        setupEventHandlers();
    }

    private void setupEventHandlers() {
        // Every item re-reads itself on a settings change: a supplier is a field read by contract, so
        // refreshing the bar costs less than knowing which button a settings change touched.
        eventBus.subscribe(CoreApplicationEvents.SettingsChangedEvent.class, e -> {
            refreshItems();
            showRunChoice();
        }, true);
        // A plugin's write to the bot's Java — its game or capture source is a @Param now — relabels the bar too.
        eventBus.subscribe(CoreApplicationEvents.PluginWroteEvent.class, e -> refreshSoon(), true);
        eventBus.subscribe(CoreApplicationEvents.ProgramStartedEvent.class, e -> setAppState(AppState.RUNNING), true);
        eventBus.subscribe(CoreApplicationEvents.ProgramStoppedEvent.class, e -> setAppState(AppState.IDLE), true);
        eventBus.subscribe(CoreApplicationEvents.RecordingEvent.class, e -> {
            recording = e.recording();
            if (!recording.file().isEmpty()) lastVideo = recording.file();
            showRecording();
        }, true);
        eventBus.subscribe(CoreApplicationEvents.DebugSessionEvent.class, e -> {
            switch (e) {
                case CoreApplicationEvents.DebugSessionStartedEvent ignored -> setAppState(AppState.DEBUGGING);
                case CoreApplicationEvents.DebugSessionFinishedEvent ignored -> setAppState(AppState.IDLE);
                case CoreApplicationEvents.DebugSessionPausedEvent ignored -> updateDebugControls(true);
                case CoreApplicationEvents.DebugSessionResumedEvent ignored -> updateDebugControls(false);
            }
        }, true);
        eventBus.subscribe(CoreApplicationEvents.HistoryStateChangedEvent.class, event -> {
            if (undoButton != null) {
                undoButton.setDisable(!event.canUndo());
                undoButton.setTooltip(new Tooltip(tip("Undo", event.canUndo() ? event.undoLabel() : "", "Ctrl+Z")));
            }
            if (redoButton != null) {
                redoButton.setDisable(!event.canRedo());
                redoButton.setTooltip(new Tooltip(tip("Redo", event.canRedo() ? event.redoLabel() : "", "Ctrl+Y")));
            }
        }, true);
    }

    /** "Undo the change to loadTargets, in 4 files (Ctrl+Z)" — or just the verb, when there is nothing to say. */
    private static String tip(String verb, String what, String accelerator) {
        String head = what == null || what.isBlank() ? verb : verb + " " + what;
        return head + " (" + accelerator + ")";
    }

    /**
     * Creates the left-side group: Undo and Redo, and nothing else. Compile used to live here and now sits in
     * Run's menu in {@link #createExecutionGroup()} — it is the first step of the same "make this bot go" sequence, and
     * keeping it here made the left group wide enough to matter when the window narrows. Undo/Redo stay because
     * they're two glyph-sized buttons that edit code rather than run it.
     */
    public HBox createEditGroup() {
        undoButton = new Button("↶");
        undoButton.setTooltip(new Tooltip("Undo (Ctrl+Z)"));
        undoButton.setDisable(true);
        undoButton.setOnAction(e -> eventBus.publish(new CoreApplicationEvents.UndoRequestedEvent()));

        redoButton = new Button("↷");
        redoButton.setTooltip(new Tooltip("Redo (Ctrl+Y)"));
        redoButton.setDisable(true);
        redoButton.setOnAction(e -> eventBus.publish(new CoreApplicationEvents.RedoRequestedEvent()));

        HBox group = new HBox(5, undoButton, redoButton);
        group.setAlignment(Pos.CENTER_LEFT);
        group.setPadding(new Insets(0, 10, 0, 0));
        return group;
    }

    /** Sets the callback invoked when the toolbar's Overlay Editor button is clicked. */
    public void setOnOverlayEditor(Runnable callback) {
        this.onOverlayEditor = callback;
    }

    /**
     * Wires the in-place rebuild a tab pick needs ({@link #selectTab}). Read at click time, so it may be wired
     * at any point before a tab can be clicked.
     */
    public void setOnRebuildBar(Runnable callback) {
        this.onRebuildBar = callback;
    }

    /** Sets the callback invoked when the toolbar's Plugins button is clicked: Plugins &amp; Libraries. */
    public void setOnPlugins(Runnable callback) {
        this.onPlugins = callback;
    }

    /** Sets the callback invoked when the toolbar's Parameters button is clicked. */
    public void setOnParameters(Runnable callback) {
        this.onParameters = callback;
    }

    /** Sets the callback invoked when the toolbar's Reports button is clicked. */
    public void setOnReports(Runnable callback) {
        this.onReports = callback;
    }

    /** Sets what ▶ Run's <i>Run several…</i> opens: this bot's run page on Home. */
    public void setOnRunSeveral(Runnable callback) {
        this.onRunSeveral = callback;
    }

    /** Sets what ▶ Run's <i>Show all runs on this PC</i> opens. */
    public void setOnAllRuns(Runnable callback) {
        this.onAllRuns = callback;
    }

    /** Sets the callback invoked when the toolbar's Versions button is clicked. */
    public void setOnVersions(Runnable callback) {
        this.onVersions = callback;
    }

    /** Sets the callback invoked when the toolbar's Assistant button is clicked. */
    public void setOnAssistant(Runnable callback) {
        this.onAssistant = callback;
    }

    /** Sets the Remote Pilot button's press and the mark it wears (the core's pilot, shown by {@link PilotWindow}). */
    public void setPilot(Runnable callback, Supplier<String> mark) {
        this.onPilot = callback;
        this.pilotMark = mark;
        refreshSoon();
    }

    /** The pilot's state changed: the bar reads its mark again. */
    public void pilotChanged() {
        refreshSoon();
    }

    /** Sets <i>Runs (n) ↗</i>'s press, this bot's run page on Home, and its count of live runs ({@code " (2)"}). */
    public void setOnRunsPage(Runnable callback, Supplier<String> mark) {
        this.onRunsPage = callback;
        this.runsMark = mark;
        refreshSoon();
    }

    /** The bot's live runs changed: <i>Runs (n) ↗</i> reads its count again. */
    public void runsChanged() {
        refreshSoon();
    }

    /**
     * Creates the center: Studio's own row, and under it the plugin row — a tab per plugin that has bar
     * buttons, then the selected plugin's buttons (2026-10-28, {@link PluginTabs}). Each row is an
     * {@link OverflowBar}, so what does not fit goes into a {@code »} menu rather than onto more rows.
     *
     * <p>Until 2026-10-28 this was one bar of every button, Studio's and each plugin's, in sections sorted by
     * shared toolbar groups. With the SDK alone it overflowed, the groups said nothing on the bar, and nothing
     * separated the project's buttons from the plugins'.
     */
    public Node createCentre() {
        // CALLED MORE THAN ONCE. Since 2026-09-05 UIManager rebuilds the centre on LibrariesChangedEvent,
        // because it is the only plugin-facing surface composed once rather than on each open — the menus
        // and the pickers ask PluginHost when they are opened, so they were always live, and this bar was
        // why installing a plugin needed a restart before its buttons appeared. Picking a tab rebuilds it too.
        // So nothing here may consume state that only exists the first time: every callback is a field set by
        // StudioActions on this same instance.
        List<Placed> placed = new ArrayList<>();
        ActionContext ctx = actionContext();

        List<Node> own = new ArrayList<>();
        for (ToolbarItem item : studioItems()) own.add(place(placed, ctx, item));
        OverflowBar studioRow = new OverflowBar(5, 5, 1, HPos.CENTER, own.toArray(Node[]::new));

        List<PluginBar> bars = PluginTabs.ordered(withRuns(PluginHost.barItemsByPlugin()), tabs());
        Node centre = studioRow;
        if (!bars.isEmpty()) {
            List<Node> buttons = new ArrayList<>();
            for (ToolbarItem item : bars.getFirst().items()) buttons.add(place(placed, ctx, item));
            OverflowBar pluginButtons = new OverflowBar(5, 5, TOOLBAR_MAX_ROWS, HPos.LEFT,
                    buttons.toArray(Node[]::new));
            PluginTabs pluginRow = new PluginTabs(bars, pluginButtons, plugin -> selectTab(bars, plugin));
            VBox rows = new VBox(6, studioRow, pluginRow);
            rows.setMinWidth(0);
            centre = rows;
        }
        this.items = List.copyOf(placed);
        return centre;
    }

    /**
     * Studio's own buttons, spelled the way a plugin would have to spell them. Going through the same record
     * and the same builder is the point rather than a tidiness: an item built by a second path is an item that
     * drifts, and the first thing anybody would notice is that the host's buttons are the ones that line up.
     */
    List<ToolbarItem> studioItems() {
        List<ToolbarItem> own = new ArrayList<>();

        // 🧭 Setup stood first in this group until 2026-08-31 and is the SDK plugin's 📋 Project Setup item
        // now, placed by the same merge as the pilot's and the capture items'. Every row of that checklist
        // reads a file the plugin owns, so there is nothing left for the shell to wire.

        // ⚙ Settings stood here at 10 until 2026-11-13, opening Project Settings. The bot's name, description
        // and icon are Project ▸ Bot Info… now; the favourites it listed serve only the overlay's palette, hidden
        // with the overlay.

        // 🎯 Capture Targets stood here at PROJECT/30 until 2026-08-31 and is the SDK plugin's item now,
        // placed by the same merge as any other plugin's. The list it manages is capture.json, which is the
        // plugin's file — so the shell no longer reads it and can no longer put the current default's name on
        // the button. That label is what the move cost: toolbarItems() is called with no StudioServices, so a
        // plugin's item has no project to name.

        // 🔀 Flow stood here at AUTHORING/10 until 2026-09-11, then moved to the SDK plugin, which deleted
        // flows on 2026-11-09. It went because a flow was the one thing on this bar that did not reduce to
        // data the contract already carries: a parameter is a ParameterRow, and the window over those stayed.

        // Plugins & Libraries, reached only from the Project menu until 2026-11-29 (the user's call): first on the row.
        own.add(ToolbarItem.id("plugins").label("🧩 Plugins")
                .tooltip("Plugins & Libraries: the bot's plugins, its libraries and the bots it calls")
                .onBar(15)
                .enabledWhen(EnabledWhen.PROJECT_OPEN)
                .onPress(() -> c -> run(onPlugins)));

        own.add(ToolbarItem.id("parameters").label("🎚 Parameters")
                .tooltip("The project's variables: every value the bot reads, with its tag and its editor")
                .onBar(20)
                .onPress(() -> c -> run(onParameters)));

        // The Reports window, read again: a run's problems were one bottom tab among six, found only by looking,
        // and a window of their own since 2026-11-13.
        own.add(ToolbarItem.id("reports").label("▤ Reports")
                .tooltip("The bot's runs: logs, problems and charts")
                .onBar(25)
                .enabledWhen(EnabledWhen.PROJECT_OPEN)
                .onPress(() -> c -> run(onReports)));

        // The Versions window, a bottom tab until 2026-11-13: the bot's history, sync and publishing.
        own.add(ToolbarItem.id("versions").label("⟲ Versions")
                .tooltip("The bot's versions: save one, go back to one, sync and publish")
                .onBar(26)
                .enabledWhen(EnabledWhen.PROJECT_OPEN)
                .onPress(() -> c -> run(onVersions)));

        // 🎮 Pilot stood here until 2026-08-30 and is the SDK plugin's item now, placed by the same merge as
        // any other plugin's. It is the case this surface was added for: a whole feature behind one button,
        // where the host owns the bar and the plugin owns everything the press opens.

        // 🐞 Debug output stood here at RUN/20 until 2026-09-27, toggling the `debug` key of
        // botmaker-project.properties, and came back on 2026-09-29 as the run property Runs.DEBUG. What
        // a bot does by default is still its own @SdkValue(SdkValue.Id.SETTINGS) value; whether this machine's runs
        // print and trace is a fact about running here, so it is a run property, and the host's to toggle
        // (docs/refactor/40-run-trace.md).
        own.add(ToolbarItem.id("debug-output").label(() -> debugOutput().label())
                .tooltip("Whether runs on this computer print and trace their debug lines: the bot's own "
                        + "setting, always on, or always off. Takes effect on the next run.")
                .onBar(30)
                .onPress(() -> c -> cycleDebugOutput()));

        // 👁 Preview stood here until 2026-11-30 (View ▸ Preview as user stays): the bot's runs are its run page on
        // Home now (plan 2026-11-29-run-page-and-open-bots phase 5), where a run starts without opening anything.
        own.add(ToolbarItem.id("runs-page").label(() -> "Runs" + runsMark.get() + " ↗")
                .tooltip("This bot's run page on Home: start runs, watch them, answer what they ask")
                .onBar(40)
                .onPress(() -> c -> run(onRunsPage)));

        // The Assistant was a bottom tab until 2026-11-11: a window now, its chat beside every MCP call it made.
        own.add(ToolbarItem.id("assistant").label("🤖 Assistant")
                .tooltip("An AI tool's terminal working on this bot, and every MCP call it makes: the tool, "
                        + "its arguments, its reply and what it did to the device")
                .onBar(45)
                .onPress(() -> c -> run(onAssistant)));

        // 🎮 Pilot came back on 2026-11-27, as Studio's own item: the pilot is the core's now, and its window shows
        // the core's state. The label wears a dot while the phones can reach it.
        own.add(ToolbarItem.id("pilot").label(() -> "🎮 Pilot" + pilotMark.get())
                .tooltip("Remote Pilot: drive this computer from a phone. Pair it, see who is connected, stop it")
                .onBar(46)
                .onPress(() -> c -> run(onPilot)));

        // 🖱 Input stood here at TOOLS/10 until 2026-09-27, opening Studio's Input & Clicks window over
        // botmaker-project.properties. The action moved and the sentence moved with it, as this comment said
        // it would: the settings are the SDK's @SdkValue(SdkValue.Id.SETTINGS) value, and ⚙ Bot Settings is that
        // plugin's.

        // ✂ Templates stood here at TOOLS/20 until 2026-08-31 and is the SDK plugin's ✂ Capture Templates
        // now, merged into this same slot. It is the second whole feature to leave through this surface, and
        // the clearest case for it: the host owns the bar, the plugin owns the capture target it reads, the
        // pixels it grabs and the picture folder it writes.

        // Hidden outside dev mode since 2026-11-13, the user's call: nobody used it. The code stays.
        if (devMode()) {
            own.add(ToolbarItem.id("overlay").label("⧉ Overlay")
                    .tooltip("Build the bot over the running game: a compact block tree on top of the target window")
                    .onBar(50)
                    .onPress(() -> c -> run(onOverlayEditor)));
        }

        // ⏺ Record stood here at order 40 and opened the overlay straight into recording. It is the SDK
        // plugin's ⏺ Record Macro since 2026-09-02 and arrives as a ToolbarItem like any other plugin's:
        // deciding that a recorded click is a Mouse.click is that plugin's vocabulary, not the shell's.

        // 🗂 Resources stood here at TOOLS/50 until 2026-09-05 and is DELETED. The window it opened is the
        // SDK plugin's 🖼 Manage Pictures (TOOLS/30) since 2026-09-01, when the last thing here that knew
        // what a picture is called went with it — and setOnAccessResources lost its caller on the same day,
        // so for four days the button ran a null Runnable and did nothing at all. That is worse than an
        // absent button: it teaches the user the feature is broken rather than that it moved. The slot is
        // deliberately left empty rather than backfilled — the shell has no handle on another plugin's
        // toolbar item, the same reason the Capture Templates and Capture Targets steps lost their buttons.

        // 📐 The resolution read-out stood at the end of this bar until 2026-10-28, the primary screen's size.
        // It is gone, not moved: the user's call, a screen size is the capture plugin's concern, not Studio's.
        return List.copyOf(own);
    }

    /**
     * {@code bars} with each plugin's declared runs ({@link RunEntries}) last on its tab, one "▶ title" button
     * each, pressable while nothing runs; a plugin with runs and no buttons gets a tab for them (2026-11-03). An entry
     * declared off the bar gets no button: its plugin's own window starts it (2026-11-09).
     */
    private List<PluginBar> withRuns(List<PluginBar> bars) {
        Map<PluginCoordinate, PluginBar> byPlugin = new LinkedHashMap<>();
        bars.forEach(bar -> byPlugin.put(bar.plugin(), bar));
        for (RunEntries.Declared run : RunEntries.all()) {
            if (!run.onBar()) continue;
            PluginBar bar = byPlugin.get(run.plugin());
            List<ToolbarItem> items = new ArrayList<>(bar == null ? List.of() : bar.items());
            items.add(ToolbarItem.id("run:" + run.plugin() + ":" + run.title()).label("▶ " + run.title())
                    .tooltip("Run " + run.title() + " instead of the bot's main")
                    .onBar(Integer.MAX_VALUE)
                    .enabledWhen(EnabledWhen.BOT_STOPPED)
                    .onPress(() -> c -> eventBus.publish(
                            new CoreApplicationEvents.EntryRunRequestedEvent(run.title(), run.mainClass()))));
            byPlugin.put(run.plugin(), new PluginBar(run.plugin(), run.pluginName(), run.jar(), items));
        }
        return List.copyOf(byPlugin.values());
    }

    /**
     * The plugin tabs, most recent first: the project's, or this window's own while no project is open.
     */
    private List<String> tabs() {
        return settings == null || settings.current() == null ? sessionTabs : settings.current().toolbarTabs();
    }

    /**
     * Moves {@code plugin}'s tab to the front, which selects it, saves that, and rebuilds the bar.
     *
     * <p>The rebuild is asked for rather than done here: this class builds the bar and does not own where it
     * hangs. {@link UIManager} wires {@link #setOnRebuildBar} to the same {@code setCenter} it uses when a
     * project's plugins change, which is the one path that swaps a live node into the scene graph.
     */
    private void selectTab(List<PluginBar> ordered, PluginCoordinate plugin) {
        List<String> next = PluginTabs.picked(ordered, plugin);
        if (settings == null || settings.current() == null) sessionTabs = next;
        else settings.update(settings.current().withToolbarTabs(next));
        run(onRebuildBar);
    }

    /**
     * Opens Navigate ▸ Find Action over {@code owner}: Studio's buttons and every plugin's, each pressed as its
     * button would be, a plugin's selecting its tab first ({@link ActionFinder}).
     */
    public void findAction(Stage owner) {
        List<PluginBar> bars = PluginTabs.ordered(withRuns(PluginHost.barItemsByPlugin()), tabs());
        ActionFinder.show(owner, ActionFinder.entries(studioItems(), bars), actionContext(), projectOpen(),
                botRunning(), plugin -> {
                    // The tab already in front stays there; a rebuild would only redraw the same bar.
                    if (!bars.getFirst().plugin().equals(plugin)) selectTab(bars, plugin);
                });
    }

    /** One button on the bar and the item it was built from, so {@link #refreshItems()} can re-read it. */
    private record Placed(ToolbarItem item, Button button) {}

    /** What is currently on the bar, in draw order, so {@link #refreshItems()} can re-read the suppliers. */
    private List<Placed> items = List.of();

    /** Builds {@code item}'s button and records it for {@link #refreshItems()}. */
    private Button place(List<Placed> into, ActionContext ctx, ToolbarItem item) {
        Button button = ToolbarItems.button(item, ctx);
        ToolbarItems.applyState(button, item, projectOpen(), botRunning());
        into.add(new Placed(item, button));
        return button;
    }

    /** Whether the open project is in dev mode, which alone shows the overlay editor's button. */
    private boolean devMode() {
        return settings != null && settings.current() != null && settings.current().devMode();
    }

    /** Whether a project is open, for an item's {@code EnabledWhen}. */
    private boolean projectOpen() {
        return settings != null && settings.current() != null;
    }

    /** Whether a bot is running or being debugged, for an item's {@code EnabledWhen}. */
    private boolean botRunning() {
        return currentAppState != AppState.IDLE;
    }

    /** This checkout's debug output choice, read from its run properties at every refresh. */
    private DebugOutput debugOutput() {
        if (settings == null || settings.current() == null) return DebugOutput.BOT;
        return DebugOutput.fromProperty(settings.current().runProperties().get(Runs.DEBUG.name()));
    }

    /** Moves to the next choice; the settings write publishes the change that relabels the button. */
    private void cycleDebugOutput() {
        if (settings == null || settings.current() == null) return;
        settings.update(settings.current()
                .withRunProperty(Runs.DEBUG.name(), debugOutput().next().propertyValue()));
    }

    /** Runs a wired callback, or does nothing when the bar was built before that callback was set. */
    private static void run(Runnable callback) {
        if (callback != null) callback.run();
    }

    /**
     * The bar refreshed once after the writes being made now, however many (2026-11-21). A plugin's batch makes them
     * one after another on this thread, and a refresh after each one re-read the game button's value, which parsed
     * the whole bot. That was half of the Screens map's ⋯ ▸ <i>Tidy</i>, 63 writes.
     */
    private void refreshSoon() {
        if (refreshQueued) return;
        refreshQueued = true;
        eventBus.uiThread().later(() -> {
            refreshQueued = false;
            refreshItems();
        });
    }

    /**
     * Re-reads every item's label and icon, and whether it can be pressed now.
     *
     * <p>Cheap by contract — a supplier is a field read and a format — so this runs on the events that
     * already redraw parts of the bar rather than on a timer.
     */
    private void refreshItems() {
        for (Placed p : items) {
            ToolbarItems.refresh(p.button(), p.item());
            ToolbarItems.applyState(p.button(), p.item(), projectOpen(), botRunning());
        }
    }

    /**
     * The facts a toolbar click is handed.
     *
     * <p>Built once and reused: {@link HostActionContext} reads everything at call time, so one context is
     * correct for every project opened after it — which a captured one would not be, and a button outlives
     * the project it was built under.
     */
    private ActionContext actionContext() {
        return new HostActionContext(() -> settings == null ? null : settings.projectConfig());
    }

    /**
     * Creates the right-side group: the Run split button, Stop, and Step and Continue while debugging.
     *
     * <p>One split button since 2026-11-13 (spec {@code 2026-11-13-studio-window-cleanup}): Compile, Run, Debug
     * and Follow were four buttons, and its menu holds them now; its face repeats the last {@link RunChoice},
     * which the project's workspace layout keeps. Step and Continue are not laid out outside a debug session.
     *
     * <p>An {@link OverflowBar}, like the rows of {@link #createCentre()}, and for the same reason turned inside out:
     * as an {@code HBox} this cluster held one line at any width, so a narrow window took the space out of the
     * <em>centre</em> group instead, which then wrapped onto three or four rows and pushed the bar's height up.
     * Wrapping here lets the two groups share the shortfall a row at a time.
     *
     * <p>What makes the wrap actually happen is the preferred width bound to a share of the toolbar in
     * {@code UIManager.createScene()} — a {@code BorderPane} hands its right child that child's <em>preferred</em>
     * width, so a group left to compute its own would report one row's worth and never be squeezed.
     */
    public OverflowBar createExecutionGroup() {
        runButton = new SplitMenuButton();
        runButton.getStyleClass().addAll("toolbar-btn", "btn-run");
        runButton.setOnAction(e -> eventBus.publish(runChoice().request()));
        for (RunChoice choice : RunChoice.values()) {
            MenuItem item = new MenuItem(choice.displayName());
            item.setOnAction(e -> {
                chooseRun(choice);
                eventBus.publish(choice.request());
            });
            runButton.getItems().add(item);
        }
        // Several runs at once (run-claims phase 14): the Runs window, filtered to this bot or showing every bot's.
        MenuItem several = new MenuItem("Run several…");
        several.setOnAction(e -> run(onRunSeveral));
        MenuItem allRuns = new MenuItem("Show all runs on this PC");
        allRuns.setOnAction(e -> run(onAllRuns));
        runButton.getItems().addAll(new SeparatorMenuItem(), several, allRuns);
        showRunChoice();

        unifiedStopButton = new Button("⏹ Stop");
        unifiedStopButton.getStyleClass().addAll("toolbar-btn", "btn-stop");
        unifiedStopButton.setDisable(true);
        unifiedStopButton.setOnAction(e -> {
            if (currentAppState == AppState.RUNNING) eventBus.publish(new CoreApplicationEvents.StopRunRequestedEvent());
            else if (currentAppState == AppState.DEBUGGING) eventBus.publish(new CoreApplicationEvents.DebugStopRequestedEvent());
        });

        // These two carry .toolbar-btn like the other five. Without it they fell back to Modena's own button,
        // which in a dark theme is a shape with no fill — the "Compile/Follow group renders as a bare line".
        stepOverButton = new Button("⤵ Step");
        stepOverButton.getStyleClass().add("toolbar-btn");
        stepOverButton.setDisable(true);
        stepOverButton.setOnAction(e -> eventBus.publish(new CoreApplicationEvents.DebugStepOverRequestedEvent()));

        continueButton = new Button("⏩ Cont");
        continueButton.getStyleClass().add("toolbar-btn");
        continueButton.setDisable(true);
        continueButton.setOnAction(e -> eventBus.publish(new CoreApplicationEvents.DebugContinueRequestedEvent()));

        // ● Record (2026-12-15): the run that goes, else the next one, as a video kept on this PC; the core records.
        recordButton = new SplitMenuButton();
        recordButton.getStyleClass().add("toolbar-btn");
        // What the next video shows, the user's pick on the ▾ menu: the run's boxes drawn on it, or the screen alone.
        ToggleGroup looks = new ToggleGroup();
        RadioMenuItem boxed = new RadioMenuItem("With the run's boxes");
        boxed.setToggleGroup(looks);
        boxed.setUserData(CoreEvent.Recording.Look.BOXED);
        boxed.setSelected(true);
        RadioMenuItem plain = new RadioMenuItem("The screen alone");
        plain.setToggleGroup(looks);
        plain.setUserData(CoreEvent.Recording.Look.PLAIN);
        recordButton.setOnAction(e -> eventBus.publish(new CoreApplicationEvents.RecordRequestedEvent(
                recording.state() == CoreEvent.Recording.State.OFF,
                (CoreEvent.Recording.Look) looks.getSelectedToggle().getUserData())));
        MenuItem openVideo = new MenuItem("Open the last video");
        openVideo.setOnAction(e -> {
            if (!lastVideo.isEmpty()) BrowserLauncher.open(Path.of(lastVideo).toUri().toString());
        });
        MenuItem showVideos = new MenuItem("Show the videos folder");
        showVideos.setOnAction(e -> {
            if (!lastVideo.isEmpty()) BrowserLauncher.open(Path.of(lastVideo).getParent().toUri().toString());
        });
        recordButton.getItems().addAll(boxed, plain, new SeparatorMenuItem(), openVideo, showVideos);
        recordButton.setOnShowing(e -> {
            openVideo.setDisable(lastVideo.isEmpty());
            showVideos.setDisable(lastVideo.isEmpty());
        });
        showRecording();

        updateToolbarState();
        return new OverflowBar(5, 5, TOOLBAR_MAX_ROWS, HPos.RIGHT,
                runButton, recordButton, unifiedStopButton, stepOverButton, continueButton);
    }

    /** ● Record's face: what the core last said of its recording. */
    private void showRecording() {
        if (recordButton == null) return;
        String video = lastVideo.isEmpty() ? "" : "\nThe last video: " + lastVideo;
        switch (recording.state()) {
            case OFF -> {
                recordButton.setText("● Record");
                recordButton.setStyle("");
                recordButton.setTooltip(new Tooltip("Record the next run as a video, kept on this PC only; "
                        + "during a run, record it from now." + video));
            }
            case ARMED -> {
                recordButton.setText("● Armed");
                recordButton.setStyle("-fx-text-fill: #E74C3C;");
                recordButton.setTooltip(new Tooltip("The next run is recorded. Press again not to." + video));
            }
            case GOING -> {
                recordButton.setText("■ Save video");
                recordButton.setStyle("-fx-background-color: #E74C3C; -fx-text-fill: white;");
                recordButton.setTooltip(new Tooltip("Recording this run. Press to stop and save the video; "
                        + "the run's end saves it too." + video));
            }
        }
    }

    /** The Run split button's choice, as the project last saved it; Run when it never chose. */
    private RunChoice runChoice() {
        if (settings == null || settings.projectConfig() == null) return lastRunChoice;
        StudioProjectSettings.WorkspaceLayout layout = settings.current().workspaceLayout();
        return RunChoice.fromId(layout == null ? null : layout.runChoice());
    }

    /** Remembers {@code choice} as the button's face, in the project when one is open. */
    private void chooseRun(RunChoice choice) {
        lastRunChoice = choice;
        if (settings != null && settings.projectConfig() != null) {
            StudioProjectSettings current = settings.current();
            StudioProjectSettings.WorkspaceLayout layout = current.workspaceLayout() == null
                    ? new StudioProjectSettings.WorkspaceLayout(null, null, null) : current.workspaceLayout();
            settings.saveNow(current.withWorkspaceLayout(layout.withRunChoice(choice.id())));
        }
        showRunChoice();
    }

    private void showRunChoice() {
        if (runButton == null) return;
        RunChoice choice = runChoice();
        // Most settings changes are not this one; the face is redrawn only when it changes.
        if (choice.displayName().equals(runButton.getText())) return;
        runButton.setText(choice.displayName());
        runButton.setTooltip(new Tooltip(choice.tooltip() + " — ▾ for Run, Debug, Follow or Compile"));
    }

    private void setAppState(AppState state) {
        this.currentAppState = state;
        debugPaused = false;
        updateToolbarState();
        // A plugin's BOT_RUNNING or BOT_STOPPED item follows the run as the Run/Stop cluster does.
        refreshItems();
    }

    private void updateToolbarState() {
        if (runButton == null) return;
        boolean isBusy = (currentAppState != AppState.IDLE);
        runButton.setDisable(isBusy);
        unifiedStopButton.setDisable(!isBusy);
        unifiedStopButton.setStyle(isBusy ? "-fx-background-color: #E74C3C; -fx-text-fill: white;" : "");

        // Step and Continue exist only while debugging: outside a session they are neither shown nor laid out.
        boolean debugging = currentAppState == AppState.DEBUGGING;
        for (Button b : List.of(stepOverButton, continueButton)) {
            b.setManaged(debugging);
            b.setDisable(!(debugging && debugPaused));
        }
    }

    private void updateDebugControls(boolean isPaused) {
        debugPaused = isPaused;
        if (runButton != null) updateToolbarState();
    }
}
