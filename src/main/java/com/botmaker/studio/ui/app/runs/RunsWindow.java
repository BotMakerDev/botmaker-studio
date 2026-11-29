// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.plugin.api.run.PluginPool;
import com.botmaker.plugin.api.run.PoolOffer;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.studio.plugin.FxUi;
import com.botmaker.studio.services.ProjectWaits;
import com.botmaker.studio.ui.app.runs.RunsRows.Density;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

/**
 * The Runs window (spec {@code 2026-11-15-run-claims-design.md} §7, plan phase 14, the user's picks H-A and P-A).
 * From Studio's home it lists every live run on this PC grouped by bot, each group with <i>Start more</i> and
 * <i>Stop all</i>; from a project, ▶ Run's <i>Run several…</i>, it is this bot's runs: the live ones, then the rows a
 * count deals for <i>Start N more</i>, a pick pinned by a click in its cell, the other bots' runs holding what this
 * bot's rows need greyed, the capacity line with the plugins' offers, and the shared parameters named below.
 *
 * <p>The registry of live runs is read every two seconds while the window shows; the dealing is the core's, asked
 * through {@link Several}. The window starts, deals and decides nothing itself.
 *
 * <p>How each run goes (2026-11-29, spec {@code 2026-11-29-run-waits-on-you-design.md}): the home window shows each
 * run's plugin cards in the density picked (Compact, Cards, Full; remembered), a run that waits on its user first in
 * its bot and amber, with a chip counting the waits; a bot with nothing waiting folds in Compact, and a click on its
 * name folds or opens it. A click on a run opens its pane: the plugin's own view of it ({@code run.StatusView}) when
 * the run is the open project's, else its cards, the ask's controls, ■ Stop, Watch live, the log's last lines. An
 * ask is answered once, here, in the editor's bar or in the plugin's view, through {@link ProjectWaits}. A plugin's
 * view is closed as soon as it is not shown.
 */
public final class RunsWindow {

    /** What starts a project's runs: the core's {@code runSeveral}, asked off the FX thread. */
    @FunctionalInterface
    public interface Several {
        CoreEvent.RunsStarted run(SeveralAsk ask);
    }

    /**
     * The project the window is filtered to.
     *
     * @param parameters opens the Parameters window, where a pool is added or changed
     */
    public record Project(ProjectConfig config, ProjectState state, Several several, Runnable parameters,
                          Runnable showAll, ProjectWaits waits) {
    }

    private static final Duration READ_EVERY = Duration.seconds(2);
    private static final String PREFS_NODE = "/com/botmaker/studio";
    private static final String DENSITY_KEY = "runs.density";
    private static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");
    private static final String PANE = "pane";
    private static final String FULL = "full";
    private static final String WATCH = "watch";
    /** Where home's <i>Start more</i> asked to go: opened by the project's window, which then shows Run several. */
    private static volatile Path pendingSeveral;

    private final Stage stage = new Stage();
    private final Optional<Project> project;
    private final Consumer<Path> startRunsOf;
    /** On a page of Home's, not a window of its own (plan 2026-11-29 phase 5), and the one bot it shows, if one. */
    private final boolean embedded;
    private final Optional<Path> only;
    /** What a run's pane's <i>Edit the bot</i> does. */
    private final Consumer<Path> edit;
    private final Supplier<List<Path>> bots;
    private final Timeline reading = new Timeline(new KeyFrame(READ_EVERY, e -> read()));
    private final AtomicBoolean busyReading = new AtomicBoolean();
    private final VBox body = new VBox(10);
    private final Label header = new Label();
    private LiveRunsView view = new LiveRunsView(List.of());
    private boolean built;
    /** Home's ▶ Start runs of…, its items My bots as listed when the window last showed. */
    private MenuButton startOf;
    private final AtomicBoolean botsAsked = new AtomicBoolean();

    // A project's: what is asked, the count's answer, the pins, and what the last start said.
    private final Spinner<Integer> asked = new Spinner<>(1, SeveralRuns.MOST, 1);
    private final Button start = new Button("▶ Start");
    private Optional<CoreEvent.RunsStarted> counted = Optional.empty();
    private final Map<Integer, Map<String, List<String>>> pins = new LinkedHashMap<>();
    private String said = "";
    private boolean counting;
    private boolean countAgain;

    // How each run goes (2026-11-29): the density, the bots folded by a click, the run whose pane shows.
    private final Optional<ProjectWaits> waits;
    private final HostedViews views;
    private final Path registryFolder;
    private Density density = Density.fromId(prefs().get(DENSITY_KEY, Density.CARDS.id()));
    private final Set<String> toggled = new HashSet<>();
    private Optional<String> picked = Optional.empty();
    /** The runs whose plugin view shows in a window of its own, Watch live; closed with it. */
    private final Map<String, Stage> watching = new HashMap<>();
    /** An ask's controls, kept across redraws so what is typed stays: by where it shows and ask id. */
    private final Map<String, Node> answers = new HashMap<>();
    private final Label chip = new Label();
    private final VBox pane = new VBox(8);
    private final ScrollPane paneScroll = new ScrollPane(pane);
    private BorderPane root;
    private final AtomicBoolean busyLog = new AtomicBoolean();
    private List<String> log = List.of();
    private String logOf = "";

    private RunsWindow(Optional<Project> project, Consumer<Path> startRunsOf, Supplier<List<Path>> bots,
                       Optional<HostedViews.Here> here) {
        this(project, startRunsOf, bots, here, false, Optional.empty(), startRunsOf);
    }

    private RunsWindow(Optional<Project> project, Consumer<Path> startRunsOf, Supplier<List<Path>> bots,
                       Optional<HostedViews.Here> here, boolean embedded, Optional<Path> only, Consumer<Path> edit) {
        this.project = project;
        this.startRunsOf = startRunsOf;
        this.embedded = embedded;
        this.only = only.map(dir -> dir.toAbsolutePath().normalize());
        this.edit = edit;
        this.bots = bots;
        this.waits = here.map(HostedViews.Here::waits);
        this.registryFolder = RunRegistry.ofThisPc().folder();
        this.views = new HostedViews(here, registryFolder);
        reading.setCycleCount(Timeline.INDEFINITE);
        stage.setTitle(project.map(p -> "Runs — " + p.config().projectName()).orElse("Runs on this PC"));
        stage.setOnHidden(e -> {
            reading.stop();
            closeViews();
        });
        waits.ifPresent(w -> w.onChange(() -> Platform.runLater(() -> {
            if (showing()) draw();
        })));
    }

    /**
     * Home's board on a page (plan 2026-11-29 phase 5): the runs of the bot in {@code only}, else every live run on
     * this PC. {@code runPageOf} shows a bot's run page (<i>Start more</i>, <i>▶ Start runs of…</i>), {@code edit}
     * opens it in the editor; {@link #node()} is the page's part, read while {@link #reading(boolean)}.
     */
    public static RunsWindow board(Optional<Path> only, Consumer<Path> runPageOf, Consumer<Path> edit,
                                   Supplier<List<Path>> bots) {
        return new RunsWindow(Optional.empty(), runPageOf, bots, Optional.empty(), true, only, edit);
    }

    /** The board's node, built once: for a {@link #board} only. */
    public Parent node() {
        if (!built) build(null);
        return root;
    }

    /** Reads the registry every two seconds while {@code on}; off closes the plugins' views it showed. */
    public void reading(boolean on) {
        if (on) {
            botsAsked.set(true);
            read();
            reading.play();
        } else {
            reading.stop();
            closeViews();
        }
    }

    private boolean showing() {
        return embedded ? root != null && root.getScene() != null : stage.isShowing();
    }

    private Scene scene() {
        return embedded ? (root == null ? null : root.getScene()) : stage.getScene();
    }

    /**
     * Home's window: every live run on this PC. {@code startRunsOf} opens a bot to start its runs there, and
     * {@code bots} lists My bots' folders for <i>Start runs of…</i>.
     */
    public static RunsWindow home(Consumer<Path> startRunsOf, Supplier<List<Path>> bots) {
        return new RunsWindow(Optional.empty(), startRunsOf, bots, Optional.empty());
    }

    /**
     * Every live run on this PC, from an open project: its own runs answer their asks here and show their plugins'
     * views, from {@code waits}.
     */
    public static RunsWindow home(Consumer<Path> startRunsOf, Supplier<List<Path>> bots, ProjectWaits waits,
                                  ProjectConfig config) {
        return new RunsWindow(Optional.empty(), startRunsOf, bots, Optional.of(here(waits, config)));
    }

    /** A project's window, filtered to its bot. */
    public static RunsWindow of(Project project) {
        return new RunsWindow(Optional.of(project), dir -> {}, List::of,
                Optional.of(here(project.waits(), project.config())));
    }

    private static HostedViews.Here here(ProjectWaits waits, ProjectConfig config) {
        return new HostedViews.Here(waits, config, SeveralRuns.bot(config.projectPath()), FxUi::focusedWindow);
    }

    /** Shows the window with run {@code runId}'s pane open: the editor's bar's run name. */
    public void showRun(Window owner, String runId) {
        picked = Optional.of(runId);
        show(owner);
    }

    /** Asks the window of the bot in {@code dir}, once it opens, to show its runs: home's <i>Start more</i>. */
    public static void showSeveralWhenOpened(Path dir) {
        pendingSeveral = dir.toAbsolutePath().normalize();
    }

    /**
     * Whether home asked for the runs of the bot in {@code dir}. The ask is spent by the next project to open,
     * whichever it is, so an open that failed never shows the window hours later.
     */
    public static boolean takeSeveralAsked(Path dir) {
        Path pending = pendingSeveral;
        pendingSeveral = null;
        return pending != null && pending.equals(dir.toAbsolutePath().normalize());
    }

    /** How many runs are live on this PC, every bot's: the count home's <i>Runs</i> shows. Off the FX thread. */
    public static int liveCount() {
        return RunRegistry.ofThisPc().live().size();
    }

    /** Shows the window in front of {@code owner}, read again. */
    public void show(Window owner) {
        if (!built) build(owner);
        botsAsked.set(true);
        read();
        if (project.isPresent()) count();
        stage.show();
        stage.toFront();
        reading.play();
    }

    /** Closes the window for good. */
    public void dispose() {
        reading.stop();
        closeViews();
        stage.close();
    }

    private void closeViews() {
        List.copyOf(watching.values()).forEach(Stage::close);
        watching.clear();
        views.closeAll();
    }

    public Stage stage() {
        return stage;
    }

    private void build(Window owner) {
        built = true;
        if (owner != null && !Double.isNaN(owner.getX())) {
            stage.setX(owner.getX() + 60);
            stage.setY(owner.getY() + 40);
        }
        header.getStyleClass().add("runner-title");
        chip.getStyleClass().add("wait-chip");
        chip.setVisible(false);
        chip.managedProperty().bind(chip.visibleProperty());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(10, header, chip, spacer);
        top.setAlignment(Pos.CENTER_LEFT);
        if (project.isEmpty()) {
            ToggleGroup densities = new ToggleGroup();
            HBox picker = new HBox();
            for (Density each : Density.values()) {
                ToggleButton button = new ToggleButton(each.displayName());
                button.setToggleGroup(densities);
                button.setSelected(each == density);
                button.setOnAction(e -> {
                    if (!button.isSelected()) button.setSelected(true);
                    density = each;
                    prefs().put(DENSITY_KEY, each.id());
                    draw();
                });
                picker.getChildren().add(button);
            }
            top.getChildren().add(picker);
            MenuButton startOf = new MenuButton("▶ Start runs of…");
            startOf.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
            startOf.getItems().add(new MenuItem("Looking for your bots…"));
            this.startOf = startOf;
            // A bot's run page starts its own runs.
            if (only.isEmpty()) top.getChildren().add(startOf);
        } else {
            // Its arrows only, [− n +]: typed text would reach the factory's converter unchecked.
            asked.setPrefWidth(80);
            asked.valueProperty().addListener((o, was, now) -> {
                pins.keySet().removeIf(row -> row >= now);
                said = "";
                count();
            });
            start.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
            start.setOnAction(e -> start());
            Button all = new Button("Show all runs on this PC");
            all.setOnAction(e -> project.get().showAll().run());
            top.getChildren().addAll(new Label("Start"), asked, new Label("more"), start, all);
        }
        top.getStyleClass().add("runner-header");
        top.setPadding(new Insets(8, 16, 8, 16));
        body.setPadding(new Insets(12, 16, 16, 16));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        root = new BorderPane(scroll);
        root.setTop(top);
        pane.getStyleClass().add("runs-pane");
        pane.setPrefWidth(420);
        paneScroll.setFitToWidth(true);
        paneScroll.setPrefWidth(440);
        if (!embedded) stage.setScene(ThemedWindows.scene(root, 1100, 680));
    }

    /** Reads the registry off the FX thread, then draws. */
    private void read() {
        if (!busyReading.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("runs-window-read").start(() -> {
            try {
                LiveRunsView read = LiveRunsView.of(RunRegistry.ofThisPc());
                // My bots for ▶ Start runs of…, listed here: listing opens every bot's repository.
                List<Path> mine = project.isEmpty() && botsAsked.getAndSet(false) ? bots.get() : null;
                Platform.runLater(() -> {
                    // Embedded and left meanwhile: a draw now would show again the plugins' views closeViews closed.
                    if (embedded && !showing()) return;
                    view = read;
                    if (mine != null) showBots(mine);
                    draw();
                });
            } catch (RuntimeException unreadable) {
                // The registry or a bot unreadable for now; the next read says.
            } finally {
                busyReading.set(false);
            }
        });
    }

    private void showBots(List<Path> mine) {
        startOf.getItems().setAll(mine.stream().map(dir -> {
            MenuItem item = new MenuItem(dir.getFileName() == null ? dir.toString() : dir.getFileName().toString());
            item.setOnAction(a -> startRunsOf.accept(dir));
            return item;
        }).toList());
        if (mine.isEmpty()) startOf.getItems().add(new MenuItem("No bot of yours yet"));
    }

    private void draw() {
        // An answer being typed keeps its focus and caret: its node is kept across draws, but setAll reparents it.
        Scene scene = scene();
        Node focused = scene == null ? null : scene.getFocusOwner();
        int caret = focused instanceof TextInputControl field ? field.getCaretPosition() : -1;
        drawAll();
        if (focused != null && !focused.isFocused() && focused.getScene() == scene) {
            focused.requestFocus();
            if (focused instanceof TextInputControl field && caret >= 0) field.positionCaret(caret);
        }
    }

    private void drawAll() {
        Set<String> kept = new HashSet<>();
        if (project.isPresent()) drawProject(project.get(), kept);
        else drawHome(kept);
        drawPane(kept);
        for (String runId : List.copyOf(watching.keySet())) {
            // Told each new status, and closed once the run is gone.
            Optional<Map.Entry<LiveRunsView.Group, RunsRows.RunLine>> at = lineOf(runId);
            if (at.isEmpty()) {
                watching.get(runId).close();
                continue;
            }
            views.node(WATCH, at.get().getKey().bot(), at.get().getValue());
            kept.add(HostedViews.key(WATCH, runId));
        }
        views.retain(kept);
        Set<Long> open = waits.map(w -> w.asks().stream().map(ProjectWaits.Ask::id).collect(Collectors.toSet()))
                .orElse(Set.of());
        answers.keySet().removeIf(key -> !open.contains(Long.parseLong(key.substring(key.indexOf('|') + 1))));
    }

    /** Each run's status per plugin as this Studio knows it beyond the registry: its own project's runs. */
    private Map<String, Map<String, StoredStatus>> told() {
        return waits.map(ProjectWaits::statuses).orElse(Map.of());
    }

    private List<RunsRows.Bot> board() {
        return RunsRows.board(view, told(), density, toggled).stream()
                .filter(bot -> only.isEmpty() || bot.group().dir()
                        .map(dir -> dir.toAbsolutePath().normalize().equals(only.get())).orElse(false))
                .toList();
    }

    private void chip(int waiting) {
        chip.setText(RunsRows.waitsChip(waiting));
        chip.setVisible(waiting > 0);
    }

    // --- Home (H-A; densities, 2026-11-29) ---

    private void drawHome(Set<String> kept) {
        List<RunsRows.Bot> board = board();
        header.setText(only.isPresent()
                ? "Runs  ·  " + board.stream().mapToInt(bot -> bot.group().runs().size()).sum() + " live"
                : "Runs on this PC  ·  " + view.count() + " live · " + view.groups().size()
                        + (view.groups().size() == 1 ? " bot" : " bots"));
        chip(RunsRows.waits(board));
        List<Node> groups = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (RunsRows.Bot bot : board) {
            LiveRunsView.Group group = bot.group();
            Label name = new Label((bot.folded() ? "▸ " : "▾ ") + group.name());
            name.getStyleClass().add("runs-bot-name");
            name.setOnMouseClicked(e -> {
                if (!toggled.remove(group.bot())) toggled.add(group.bot());
                draw();
            });
            Label kind = new Label(group.kind().displayName() + " · " + runs(group.runs().size())
                    + (bot.folded() ? " · all fine" : ""));
            kind.getStyleClass().add("gallery-card-note");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox head = new HBox(8, name, kind);
            if (bot.waits() > 0) head.getChildren().add(styled(RunsRows.waitsChip(bot.waits()), "wait-chip"));
            head.getChildren().add(spacer);
            head.setAlignment(Pos.CENTER_LEFT);
            // A bot's run page has its own Start and Stop all.
            if (group.dir().isPresent() && only.isEmpty()) {
                Button more = new Button("Start more");
                more.setOnAction(e -> startRunsOf.accept(group.dir().get()));
                Button stopAll = new Button("Stop all");
                stopAll.setOnAction(e -> stop(group.runs()));
                head.getChildren().addAll(more, stopAll);
            }
            VBox box = new VBox(6, head);
            box.getStyleClass().add("runs-group");
            if (!bot.folded()) {
                for (RunsRows.RunLine line : bot.runs()) box.getChildren().add(runNode(group, line, now, kept));
            }
            groups.add(box);
        }
        if (groups.isEmpty()) groups.add(note(only.isPresent() ? "No run of this bot is live. ▶ Start starts one."
                : "No run is live on this PC. ▶ Start runs of… picks a bot."));
        body.getChildren().setAll(groups);
    }

    /** One run as the density draws it; a click on its name opens its pane. */
    private Node runNode(LiveRunsView.Group group, RunsRows.RunLine line, long now, Set<String> kept) {
        LiveRunsView.Live run = line.run();
        Label name = styled("● " + line.name(), "runs-live");
        Label since = new Label(RunsRows.since(run.startedMillis(), now));
        HBox top = new HBox(10, name, since);
        top.setAlignment(Pos.CENTER_LEFT);
        top.getStyleClass().add("runs-run");
        top.pseudoClassStateChanged(StatusCards.WAITS, line.waits());
        top.pseudoClassStateChanged(PICKED, picked.filter(run.runId()::equals).isPresent());
        top.setOnMouseClicked(e -> pick(run.runId()));
        Optional<ProjectWaits.Ask> ask = askOf(group, run.runId());
        if (density == Density.COMPACT) {
            Label headline = new Label((line.waits() ? "⏳ " : "") + line.headline());
            HBox.setHgrow(headline, Priority.ALWAYS);
            top.getChildren().add(headline);
            if (line.waits()) {
                StatusCards.first(line.cards().getFirst().status(), registryFolder, 32)
                        .ifPresent(top.getChildren()::add);
                ask.ifPresent(open -> top.getChildren().add(answer("row", open)));
            }
            if (group.dir().isPresent()) top.getChildren().add(stopButton(run));
            return top;
        }
        if (group.dir().isPresent()) top.getChildren().add(stopButton(run));
        VBox box = new VBox(4, top);
        FlowPane cards = new FlowPane(8, 8);
        for (RunsRows.Card card : line.cards()) cards.getChildren().add(StatusCards.card(card, registryFolder, 120));
        if (line.cards().isEmpty() && !run.lastLine().isEmpty()) cards.getChildren().add(note(run.lastLine()));
        box.getChildren().add(cards);
        ask.ifPresent(open -> box.getChildren().add(answer("row", open)));
        if (density == Density.FULL && !run.runId().equals(picked.orElse(""))) {
            views.node(FULL, group.bot(), line).ifPresent(node -> {
                kept.add(HostedViews.key(FULL, run.runId()));
                box.getChildren().add(node);
            });
        }
        return box;
    }

    private Optional<ProjectWaits.Ask> askOf(LiveRunsView.Group group, String runId) {
        return waits.flatMap(w -> w.askOf(runId));
    }

    /** An ask's controls at {@code where}, the same node across redraws. */
    private Node answer(String where, ProjectWaits.Ask ask) {
        return answers.computeIfAbsent(where + "|" + ask.id(), key -> StatusCards.answer(ask,
                value -> waits.map(w -> w.answer(ask.id(), value)).orElse(false)));
    }

    private void pick(String runId) {
        picked = picked.filter(runId::equals).isPresent() ? Optional.empty() : Optional.of(runId);
        draw();
    }

    // --- A run's pane (2026-11-29) ---

    /** The picked run's pane: its plugin's view large, else its cards; Stop, Watch live, Edit, its log's last lines. */
    /** Live run {@code runId}'s bot and line, as the registry was last read. */
    private Optional<Map.Entry<LiveRunsView.Group, RunsRows.RunLine>> lineOf(String runId) {
        for (RunsRows.Bot bot : RunsRows.board(view, told(), Density.CARDS, Set.of())) {
            for (RunsRows.RunLine line : bot.runs()) {
                if (line.run().runId().equals(runId)) return Optional.of(Map.entry(bot.group(), line));
            }
        }
        return Optional.empty();
    }

    private void drawPane(Set<String> kept) {
        Optional<Map.Entry<LiveRunsView.Group, RunsRows.RunLine>> at = picked.flatMap(this::lineOf);
        if (at.isEmpty()) {
            // Not read yet (the editor's bar opened the window on it), or ended: no pane until it is live.
            if (root != null) root.setRight(null);
            return;
        }
        String runId = picked.get();
        Optional<LiveRunsView.Group> group = Optional.of(at.get().getKey());
        RunsRows.RunLine line = at.get().getValue();
        Label title = styled(line.name(), "runs-group-name");
        Button close = new Button("✕");
        close.setOnAction(e -> pick(runId));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, title, new Label(group.get().name()), spacer, close);
        head.setAlignment(Pos.CENTER_LEFT);
        List<Node> nodes = new ArrayList<>(List.of(head));
        Optional<Node> own = views.node(PANE, group.get().bot(), line);
        if (own.isPresent()) {
            kept.add(HostedViews.key(PANE, runId));
            nodes.add(own.get());
        } else {
            for (RunsRows.Card card : line.cards()) nodes.add(StatusCards.card(card, registryFolder, 320));
            if (line.cards().isEmpty()) nodes.add(note("No plugin of this run told how it goes yet."));
        }
        askOf(group.get(), runId).ifPresent(ask -> {
            StatusCards.question(ask).forEach(words -> nodes.add(new Label(words)));
            nodes.add(answer(PANE, ask));
        });
        HBox actions = new HBox(8);
        if (group.get().dir().isPresent()) {
            Button stop = new Button("■ Stop");
            stop.setOnAction(e -> stop(List.of(line.run())));
            actions.getChildren().add(stop);
        }
        if (views.offers(group.get().bot(), line)) {
            Button watch = new Button("Watch live");
            watch.setOnAction(e -> watch(group.get(), line));
            actions.getChildren().add(watch);
        }
        if (project.isEmpty() && group.get().dir().isPresent()) {
            Button edit = new Button("Edit the bot");
            edit.setOnAction(e -> this.edit.accept(group.get().dir().get()));
            actions.getChildren().add(edit);
        }
        nodes.add(actions);
        group.get().dir().ifPresent(dir -> {
            readLog(dir, runId);
            Label lines = new Label(logOf.equals(runId) ? String.join("\n", log) : "");
            lines.getStyleClass().add("runs-log");
            lines.setWrapText(true);
            nodes.add(styled("Last lines", "gallery-card-note"));
            nodes.add(lines);
        });
        pane.getChildren().setAll(nodes);
        if (root.getRight() != paneScroll) root.setRight(paneScroll);
    }

    /** The run's log's last lines, read off the FX thread; the pane shows them on its next draw. */
    private void readLog(Path dir, String runId) {
        if (!busyLog.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("runs-window-log").start(() -> {
            List<String> read;
            try {
                read = SeveralRuns.lastLines(dir, runId, 12);
            } catch (IOException | RuntimeException unreadable) {
                read = List.of();
            } finally {
                busyLog.set(false);
            }
            List<String> lines = read;
            Platform.runLater(() -> {
                boolean changed = !logOf.equals(runId) || !lines.equals(log);
                log = lines;
                logOf = runId;
                if (changed && picked.filter(runId::equals).isPresent()) draw();
            });
        });
    }

    /** The run's plugin view in a window of its own, closed with it. */
    private void watch(LiveRunsView.Group group, RunsRows.RunLine line) {
        String runId = line.run().runId();
        Stage shown = watching.get(runId);
        if (shown != null) {
            shown.toFront();
            return;
        }
        Optional<Node> node = views.node(WATCH, group.bot(), line);
        if (node.isEmpty()) return;
        Stage window = new Stage();
        Scene on = scene();
        window.initOwner(embedded && on != null ? on.getWindow() : stage);
        window.setTitle("Live — " + line.name());
        window.setScene(ThemedWindows.scene(new BorderPane(node.get()), 760, 560));
        window.setOnHidden(e -> {
            watching.remove(runId);
            views.close(WATCH, runId);
        });
        watching.put(runId, window);
        window.show();
    }

    private Button stopButton(LiveRunsView.Live run) {
        Button stop = new Button("■");
        stop.setOnAction(e -> stop(List.of(run)));
        return stop;
    }

    /** Stops {@code runs}' processes, found again by run id; the registry drops each as it next reads it. */
    private void stop(List<LiveRunsView.Live> runs) {
        Set<String> ids = runs.stream().map(LiveRunsView.Live::runId).collect(Collectors.toSet());
        Thread.ofVirtual().name("runs-window-stop").start(() -> {
            for (RunRegistry.LiveRun live : RunRegistry.ofThisPc().live()) {
                if (ids.contains(live.runId())) SeveralRuns.stop(live);
            }
            Platform.runLater(this::read);
        });
    }

    // --- A project (P-A) ---

    private void drawProject(Project p, Set<String> kept) {
        Path dir = p.config().projectPath();
        Optional<LiveRunsView.Group> mine = view.groupOf(dir);
        int live = mine.map(g -> g.runs().size()).orElse(0);
        header.setText("Runs of this bot  ·  " + live + " live");
        RunsRows table = RunsRows.of(mine, told(), counted, asked.getValue(), view.others(dir),
                System.currentTimeMillis());
        chip((int) table.rows().stream().filter(RunsRows.Row::waits).count());
        start.setText("▶ Start " + table.ready());
        start.setDisable(counting || table.ready() == 0);

        List<Node> nodes = new ArrayList<>();
        GridPane grid = grid(table.columns().size() + 1);
        int r = 0;
        List<Node> heads = new ArrayList<>();
        for (String column : table.columns()) heads.add(styled(RunsRows.heading(column), "gallery-card-note"));
        heads.add(styled("status", "gallery-card-note"));
        grid.addRow(r++, heads.toArray(Node[]::new));
        for (RunsRows.Row row : table.rows()) {
            String style = switch (row.kind()) {
                case LIVE -> "runs-live";
                case READY -> "runs-ready";
                case MISSING -> "runs-missing";
                case OTHER -> "runs-other";
            };
            List<Node> cells = new ArrayList<>();
            for (String column : table.columns()) cells.add(cell(row, column, style));
            Label status = styled((row.kind() == RunsRows.Kind.LIVE && !row.waits() ? "● "
                    : row.kind() == RunsRows.Kind.READY ? "◆ "
                    : row.kind() == RunsRows.Kind.MISSING ? "◇ " : "") + row.shownStatus(), style);
            // A run its caller's row called sits under it, indented (spec 2026-11-29 §9, pick A).
            if (row.depth() > 0) {
                status.getStyleClass().add("runs-called");
                // One step deeper per call in a chain (A → B → C): the stylesheet's indent is depth 1's.
                if (row.depth() > 1) status.setStyle(status.getStyle() + "-fx-padding: 2 6 2 " + (6 + 20 * row.depth()) + ";");
            }
            if (row.kind() == RunsRows.Kind.LIVE) {
                // A live row opens its run's pane; one that waits is amber, its ask answered in place.
                status.getStyleClass().add("runs-run");
                status.pseudoClassStateChanged(StatusCards.WAITS, row.waits());
                status.pseudoClassStateChanged(PICKED, picked.filter(row.runId()::equals).isPresent());
                status.setOnMouseClicked(e -> pick(row.runId()));
                Optional<ProjectWaits.Ask> ask = waits.flatMap(w -> w.askOf(row.runId()));
                cells.add(ask.<Node>map(open -> new VBox(4, status, answer("row", open))).orElse(status));
            } else {
                cells.add(status);
            }
            grid.addRow(r++, cells.toArray(Node[]::new));
        }
        nodes.add(grid);
        if (table.columns().isEmpty() && counted.isPresent()) {
            nodes.add(note("No pool deals this bot's runs: every run gets the same values. Add a pool in Parameters."));
        }
        if (counting) nodes.add(note("Counting what can run…"));
        else counted.ifPresent(c -> nodes.add(capacity(c, table)));
        if (!said.isEmpty()) nodes.add(note(said));

        String shared = shared(p, table.columns());
        Button parameters = new Button("Parameters…");
        parameters.setOnAction(e -> p.parameters().run());
        Label sharedLine = note(shared.isEmpty() ? "Every parameter is dealt by a pool."
                : "Shared by every run: " + shared + ". Change them, or add a pool, in Parameters.");
        sharedLine.setWrapText(true);
        HBox foot = new HBox(10, sharedLine, parameters);
        foot.setAlignment(Pos.CENTER_LEFT);
        nodes.add(foot);
        nodes.add(note("A click on a ready row's cell pins that pick. A run's Claims in code are decided while it runs."));
        body.getChildren().setAll(nodes);
    }

    /** A cell: a ready row's is clicked to pin its pick, or to free it again. */
    private Node cell(RunsRows.Row row, String column, String style) {
        List<String> picks = row.picks().getOrDefault(column, List.of());
        String text = picks.stream().map(RunsRows::shown).collect(Collectors.joining("  "));
        Label cell = styled(text.isEmpty() ? "—" : text, style);
        if (row.kind() != RunsRows.Kind.READY || picks.isEmpty()) return cell;
        boolean pinned = picks.equals(pins.getOrDefault(row.index(), Map.of()).get(column));
        if (pinned) {
            cell.setText(cell.getText() + " 📌");
            cell.getStyleClass().add("runs-pinned");
        }
        cell.getStyleClass().add("runs-cell");
        cell.setOnMouseClicked(e -> {
            Map<String, List<String>> rowPins = pins.computeIfAbsent(row.index(), i -> new LinkedHashMap<>());
            if (pinned) rowPins.remove(column);
            else rowPins.put(column, picks);
            if (rowPins.isEmpty()) pins.remove(row.index());
            said = "";
            count();
        });
        return cell;
    }

    /** {@code 3 of 4 can run: …}, with each plugin offer as a button. */
    private Node capacity(CoreEvent.RunsStarted count, RunsRows table) {
        Label words = new Label(count.words());
        words.setWrapText(true);
        words.getStyleClass().add("runs-group-name");
        FlowPane line = new FlowPane(8, 6, words);
        int missing = asked.getValue() - table.ready();
        for (String title : count.offers()) {
            Button offer = new Button(title);
            offer.setOnAction(e -> runOffer(title, asked.getValue(), missing));
            line.getChildren().add(offer);
        }
        for (String warning : count.warnings()) line.getChildren().add(styled(warning, "runs-missing"));
        return line;
    }

    /**
     * Runs the plugin offer titled {@code title}, as its plugin gives it again for the same shortfall: the core
     * listed it by title only, and the action is the plugin's own, run here on the user's click.
     */
    private void runOffer(String title, int askedRuns, int missing) {
        StudioServices services = HostServices.forProject(project.orElseThrow().config(), FxUi.ownedBy(() -> stage));
        PluginPool.Shortfall shortfall = new PluginPool.Shortfall() {
            @Override
            public int asked() {
                return askedRuns;
            }

            @Override
            public int missing() {
                return Math.max(missing, 1);
            }
        };
        for (LoadedPlugin plugin : PluginHost.plugins()) {
            for (PluginPool<?> pool : plugin.plugin().pools()) {
                try {
                    for (PoolOffer offer : pool.offers(shortfall, services)) {
                        if (offer.title().equals(title)) {
                            offer.run(services);
                            said = "";
                            count();
                            return;
                        }
                    }
                } catch (RuntimeException | LinkageError e) {
                    // That plugin offers nothing now; the next may still offer it.
                }
            }
        }
        said = "\"" + title + "\" is no longer offered. The count is read again.";
        count();
    }

    /** Asks the core what the runs asked for would be dealt, holding nothing. */
    private void count() {
        Project p = project.orElseThrow();
        if (counting) {
            countAgain = true;
            return;
        }
        counting = true;
        countAgain = false;
        SeveralAsk ask = new SeveralAsk(asked.getValue(), SeveralAsk.How.COUNT, Map.copyOf(pins));
        if (built) draw();
        // What the last start said stays until the user changes the ask: the count after a start keeps it.
        ask(p, ask, result -> counted = Optional.of(result));
    }

    /** Starts the rows the count dealt, as pinned. */
    private void start() {
        Project p = project.orElseThrow();
        if (counting) return;
        counting = true;
        SeveralAsk ask = new SeveralAsk(asked.getValue(), SeveralAsk.How.START, Map.copyOf(pins));
        draw();
        ask(p, ask, result -> {
            said = RunsRows.said(result);
            pins.clear();
            counted = Optional.empty();
            countAgain = true;
        });
    }

    private void ask(Project p, SeveralAsk ask, Consumer<CoreEvent.RunsStarted> heard) {
        Thread.ofVirtual().name("runs-window-ask").start(() -> {
            String refused = null;
            CoreEvent.RunsStarted result = null;
            try {
                result = p.several().run(ask);
            } catch (RuntimeException e) {
                // A refusal says why; anything else still frees the window for the next ask.
                refused = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            CoreEvent.RunsStarted answer = result;
            String why = refused;
            Platform.runLater(() -> {
                counting = false;
                if (answer != null) heard.accept(answer);
                else {
                    said = why == null ? "The core did not answer." : why;
                    counted = Optional.empty();
                }
                read();
                if (countAgain) count();
                else draw();
            });
        });
    }

    /** The bot's own parameters no pool fills, {@code Farm.plan()} each. */
    private static String shared(Project p, List<String> columns) {
        try {
            List<JavaParameter> own = JavaParameters.scan(p.config(), p.state()).stream()
                    .filter(parameter -> !parameter.declaredByPlugin()).toList();
            Function<JavaParameter, Boolean> pooled = parameter -> columns.stream().anyMatch(column ->
                    RunsRows.owner(column).filter(parameter.className()::equals).isPresent()
                            && RunsRows.heading(column).equals(parameter.name() + "()"));
            return own.stream().filter(parameter -> !pooled.apply(parameter))
                    .map(parameter -> parameter.className() + "." + parameter.name() + "()")
                    .collect(Collectors.joining(" · "));
        } catch (RuntimeException unreadable) {
            return "";
        }
    }

    private static GridPane grid(int columns) {
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(4);
        for (int i = 0; i < columns; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setHgrow(i == columns - 1 ? Priority.ALWAYS : Priority.NEVER);
            grid.getColumnConstraints().add(column);
        }
        return grid;
    }

    private static Label styled(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static Label note(String text) {
        Label label = styled(text, "gallery-card-note");
        label.setWrapText(true);
        return label;
    }

    private static Preferences prefs() {
        return Preferences.userRoot().node(PREFS_NODE);
    }

    private static String runs(int n) {
        return n + (n == 1 ? " run" : " runs");
    }
}
