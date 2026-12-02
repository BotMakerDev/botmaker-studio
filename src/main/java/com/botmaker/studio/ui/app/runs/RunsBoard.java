// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.studio.services.ProjectWaits;
import com.botmaker.studio.ui.app.runs.RunsRows.Density;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.animation.Animation;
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
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

/**
 * The runs on Home's pages (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 6, which deleted the Runs window):
 * every live run on this PC grouped by bot ({@link #all}), or one bot's on its run page ({@link #of}), each run's
 * plugin cards in the density picked (Compact, Cards, Full; remembered), a run that waits on its user first in its bot
 * and amber, with a chip counting the waits; a bot with nothing waiting folds in Compact, and a click on its name folds
 * or opens it. A click on a run opens its pane: the plugin's own view of it ({@code run.StatusView}) when the bot is
 * open and lends it ({@link OpenBot}), else its cards, the ask's controls, ■ Stop, Watch live, the log's last lines.
 *
 * <p>A bot's page also deals before it starts (spec {@code 2026-11-15-run-claims-design.md} §7, the user's P-A, moved
 * here by the user's call of 2026-11-30): the rows a count of {@link #asked} runs deals, a pick pinned by a click in
 * its cell, the other bots' runs holding what this bot's rows need greyed, the capacity line with the plugins' offers,
 * and the shared parameters named below. The dealing is the core's, asked through {@link Deals}.
 *
 * <p>The registry of live runs is read every two seconds while {@link #reading(boolean)}. An ask is answered once,
 * here, in the editor's bar or in the plugin's view, through {@link ProjectWaits}. A plugin's view is closed as soon as
 * it is not shown.
 */
public final class RunsBoard {

    /** What a bot's page asks of its shell to deal and start its runs. */
    public interface Deals {
        /** The core's count or start of {@code ask}, the bot open or not; off the FX thread. */
        CoreEvent.RunsStarted ask(SeveralAsk ask) throws IOException;

        /** The bot's own parameters no pool fills, {@code Farm.plan()} each, joined: {@code pooled} are the columns. */
        String shared(List<String> pooled);

        /** Runs the plugin offer titled {@code title} on the user's click; false when no plugin gives it now. */
        boolean offer(String title, int asked, int missing);

        /** Shows the bot's parameters, where a pool is added or changed. */
        void parameters();
    }

    private static final Duration READ_EVERY = Duration.seconds(2);
    private static final String PREFS_NODE = "/com/botmaker/studio";
    private static final String DENSITY_KEY = "runs.density";
    private static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");
    private static final String PANE = "pane";
    private static final String FULL = "full";
    private static final String WATCH = "watch";

    private final Optional<Path> only;
    private final Optional<Deals> deals;
    /** A bot's run page: shows it; what a board's <i>Start more</i> and <i>▶ Start runs of…</i> do. */
    private final Consumer<Path> runPageOf;
    /** What a run's pane's <i>Edit the bot</i> does. */
    private final Consumer<Path> edit;
    private final Supplier<List<Path>> bots;
    private final Timeline reading = new Timeline(new KeyFrame(READ_EVERY, e -> read()));
    private final AtomicBoolean busyReading = new AtomicBoolean();
    private final VBox body = new VBox(10);
    private final Label header = new Label();
    private LiveRunsView view = new LiveRunsView(List.of());
    /** Home's ▶ Start runs of…, its items My bots as listed when the board last showed. */
    private MenuButton startOf;
    private final AtomicBoolean botsAsked = new AtomicBoolean();

    // A bot's dealing: what is asked, the count's answer, the pins, and what the last start said.
    private int asked = 1;
    private Optional<CoreEvent.RunsStarted> counted = Optional.empty();
    private final Map<Integer, Map<String, List<String>>> pins = new LinkedHashMap<>();
    private String said = "";
    private boolean counting;
    private boolean countAgain;
    /** A start asked while a count was out: made once it answers. */
    private boolean startWanted;
    /** A start is out: another click waits for nothing and starts nothing. */
    private boolean starting;
    /** What the bot open in the editor lends, asked again at each read: it may close or open meanwhile. */
    private Supplier<Optional<OpenBot>> lender = Optional::empty;

    // How each run goes: the bot lent, the density, the bots folded by a click, the run whose pane shows.
    private Optional<OpenBot> lent = Optional.empty();
    private Runnable unlisten = () -> { };
    private HostedViews views;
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

    private RunsBoard(Optional<Path> only, Optional<Deals> deals, Consumer<Path> runPageOf, Consumer<Path> edit,
                      Supplier<List<Path>> bots) {
        this.only = only.map(dir -> dir.toAbsolutePath().normalize());
        this.deals = deals;
        this.runPageOf = runPageOf;
        this.edit = edit;
        this.bots = bots;
        this.registryFolder = RunRegistry.ofThisPc().folder();
        this.views = new HostedViews(Optional.empty(), registryFolder);
        reading.setCycleCount(Timeline.INDEFINITE);
    }

    /**
     * Every live run on this PC: Home's <i>All runs on this PC</i>. {@code runPageOf} shows a bot's run page (<i>Start
     * more</i>, <i>▶ Start runs of…</i>), {@code edit} opens it in the editor, {@code bots} lists My bots' folders.
     */
    public static RunsBoard all(Consumer<Path> runPageOf, Consumer<Path> edit, Supplier<List<Path>> bots) {
        return new RunsBoard(Optional.empty(), Optional.empty(), runPageOf, edit, bots);
    }

    /** The runs of the bot in {@code dir} on its run page, dealt and started through {@code deals}. */
    public static RunsBoard of(Path dir, Deals deals, Consumer<Path> runPageOf, Consumer<Path> edit) {
        return new RunsBoard(Optional.of(dir), Optional.of(deals), runPageOf, edit, List::of);
    }

    /** The board's node, built once. */
    public Parent node() {
        if (root == null) build();
        return root;
    }

    /**
     * What the bot open in Studio lends the board while it shows: its runs' asks and statuses as its editor hears
     * them, and its plugins' views; empty for none. The views shown so far are closed. Asked again at each read, so a
     * bot closed or opened while the board shows lends what it lends now.
     */
    public void lendFrom(Supplier<Optional<OpenBot>> lender) {
        this.lender = lender;
        lend(lender.get());
    }

    /** The lender's bot again when it opened, closed or was opened anew since it was lent; FX thread. */
    private void lendAgain() {
        Optional<OpenBot> now = lender.get();
        boolean same = now.map(OpenBot::state).equals(lent.map(OpenBot::state));
        if (!same) lend(now);
    }

    private void lend(Optional<OpenBot> open) {
        unlisten.run();
        closeViews();
        lent = open;
        views = new HostedViews(open.map(OpenBot::here), registryFolder);
        unlisten = open.map(bot -> bot.here().waits().onChange(() -> Platform.runLater(() -> {
            if (showing()) draw();
        }))).orElse(() -> { });
    }

    /** Reads the registry every two seconds while {@code on}, a bot's count first; off closes the views it showed. */
    public void reading(boolean on) {
        if (on) {
            botsAsked.set(true);
            read();
            if (deals.isPresent()) count();
            reading.play();
        } else {
            reading.stop();
            closeViews();
            // The lent bot's waits stop telling a board off screen; the next show lends again.
            unlisten.run();
            unlisten = () -> { };
        }
    }

    /** How many runs a bot's page asks for: counted again, the pins past it dropped. */
    public void asked(int runs) {
        if (runs == asked) return;
        asked = runs;
        pins.keySet().removeIf(row -> row >= runs);
        said = "";
        if (deals.isPresent()) count();
    }

    /** Opens run {@code runId}'s pane, shown once the registry lists it: the editor's bar's run name. */
    public void pick(String runId) {
        picked = Optional.of(runId);
        if (showing()) draw();
    }

    private Optional<ProjectWaits> waits() {
        return lent.map(bot -> bot.here().waits());
    }

    private boolean showing() {
        return root != null && root.getScene() != null;
    }

    private void closeViews() {
        List.copyOf(watching.values()).forEach(Stage::close);
        watching.clear();
        views.closeAll();
    }

    private void build() {
        header.getStyleClass().add("runner-title");
        chip.getStyleClass().add("wait-chip");
        chip.setVisible(false);
        chip.managedProperty().bind(chip.visibleProperty());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(10, header, chip, spacer);
        top.setAlignment(Pos.CENTER_LEFT);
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
        // A bot's run page starts its own runs.
        if (only.isEmpty()) {
            startOf = new MenuButton("▶ Start runs of…");
            startOf.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
            startOf.getItems().add(new MenuItem("Looking for your bots…"));
            top.getChildren().add(startOf);
        }
        top.getStyleClass().add("runner-header");
        top.setPadding(new Insets(8, 16, 8, 16));
        body.setPadding(new Insets(12, 16, 16, 16));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        root = new BorderPane(scroll);
        root.setTop(top);
        // Shown after its first read answered: drawn then, not two seconds later.
        root.sceneProperty().addListener((o, was, now) -> {
            if (now != null && reading.getStatus() == Animation.Status.RUNNING) draw();
        });
        pane.getStyleClass().add("runs-pane");
        pane.setPrefWidth(420);
        paneScroll.setFitToWidth(true);
        paneScroll.setPrefWidth(440);
    }

    /** Reads the registry off the FX thread, then draws. */
    private void read() {
        if (!busyReading.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("runs-board-read").start(() -> {
            try {
                LiveRunsView read = LiveRunsView.of(RunRegistry.ofThisPc());
                // My bots for ▶ Start runs of…, listed here: listing opens every bot's repository.
                List<Path> mine = only.isEmpty() && botsAsked.getAndSet(false) ? bots.get() : null;
                Platform.runLater(() -> {
                    boolean holdsChanged = !RunsRows.holdings(view).equals(RunsRows.holdings(read));
                    view = read;
                    // Not on screen yet, or left: kept for the draw once shown; a draw now would show again the
                    // plugins' views closeViews closed.
                    if (!showing() || reading.getStatus() != Animation.Status.RUNNING) {
                        if (mine != null) botsAsked.set(true);
                        return;
                    }
                    if (mine != null) showBots(mine);
                    lendAgain();
                    // A run that started or ended changes what can be dealt: the count says it again. A start's own
                    // count follows its answer, and what that start said stays.
                    if (holdsChanged && deals.isPresent() && !starting) count();
                    else draw();
                });
            } catch (RuntimeException unreadable) {
                // The registry or a bot unreadable for now; the next read says.
            } finally {
                busyReading.set(false);
            }
        });
    }

    private void showBots(List<Path> mine) {
        if (startOf == null) return;
        startOf.getItems().setAll(mine.stream().map(dir -> {
            MenuItem item = new MenuItem(dir.getFileName() == null ? dir.toString() : dir.getFileName().toString());
            item.setOnAction(a -> runPageOf.accept(dir));
            return item;
        }).toList());
        if (mine.isEmpty()) startOf.getItems().add(new MenuItem("No bot of yours yet"));
    }

    private void draw() {
        if (root == null) return;
        // An answer being typed keeps its focus and caret: its node is kept across draws, but setAll reparents it.
        Scene scene = root.getScene();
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
        List<Node> nodes = new ArrayList<>();
        deals.ifPresent(d -> nodes.addAll(dealing(d)));
        nodes.addAll(groups(kept));
        body.getChildren().setAll(nodes);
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
        Set<Long> open = waits().map(w -> w.asks().stream().map(ProjectWaits.Ask::id).collect(Collectors.toSet()))
                .orElse(Set.of());
        answers.keySet().removeIf(key -> !open.contains(Long.parseLong(key.substring(key.indexOf('|') + 1))));
    }

    /** Each run's status per plugin as this Studio knows it beyond the registry: the lent bot's runs. */
    private Map<String, Map<String, StoredStatus>> told() {
        return waits().map(ProjectWaits::statuses).orElse(Map.of());
    }

    private List<RunsRows.Bot> board() {
        return RunsRows.board(view, told(), density, toggled).stream().filter(this::mine).toList();
    }

    /** Every bot on <i>All runs</i>; on a bot's page, that bot only. */
    private boolean mine(RunsRows.Bot bot) {
        return only.isEmpty() || bot.group().dir()
                .map(dir -> dir.toAbsolutePath().normalize().equals(only.get())).orElse(false);
    }

    // --- The runs, by bot (H-A; densities, 2026-11-29) ---

    private List<Node> groups(Set<String> kept) {
        List<RunsRows.Bot> board = board();
        header.setText(only.isPresent()
                ? "Runs  ·  " + board.stream().mapToInt(bot -> bot.group().runs().size()).sum() + " live"
                : "Runs on this PC  ·  " + view.count() + " live · " + view.groups().size()
                        + (view.groups().size() == 1 ? " bot" : " bots"));
        int waiting = RunsRows.waits(board);
        chip.setText(RunsRows.waitsChip(waiting));
        chip.setVisible(waiting > 0);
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
                more.setOnAction(e -> runPageOf.accept(group.dir().get()));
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
        return groups;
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
        top.setOnMouseClicked(e -> togglePick(run.runId()));
        Optional<ProjectWaits.Ask> ask = waits().flatMap(w -> w.askOf(run.runId()));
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

    /** An ask's controls at {@code where}, the same node across redraws. */
    private Node answer(String where, ProjectWaits.Ask ask) {
        return answers.computeIfAbsent(where + "|" + ask.id(), key -> StatusCards.answer(ask,
                value -> waits().map(w -> w.answer(ask.id(), value)).orElse(false)));
    }

    private void togglePick(String runId) {
        picked = picked.filter(runId::equals).isPresent() ? Optional.empty() : Optional.of(runId);
        draw();
    }

    // --- A run's pane (2026-11-29) ---

    /** Live run {@code runId}'s bot and line, as the registry was last read. */
    private Optional<Map.Entry<LiveRunsView.Group, RunsRows.RunLine>> lineOf(String runId) {
        // Another bot's run never opens its pane, nor its Stop, on this bot's page.
        for (RunsRows.Bot bot : RunsRows.board(view, told(), Density.CARDS, Set.of()).stream().filter(this::mine).toList()) {
            for (RunsRows.RunLine line : bot.runs()) {
                if (line.run().runId().equals(runId)) return Optional.of(Map.entry(bot.group(), line));
            }
        }
        return Optional.empty();
    }

    /** The picked run's pane: its plugin's view large, else its cards; Stop, Watch live, Edit, its log's last lines. */
    private void drawPane(Set<String> kept) {
        Optional<Map.Entry<LiveRunsView.Group, RunsRows.RunLine>> at = picked.flatMap(this::lineOf);
        if (at.isEmpty()) {
            // Not read yet (the editor's bar asked for it), or ended: no pane until it is live.
            root.setRight(null);
            return;
        }
        String runId = picked.get();
        LiveRunsView.Group group = at.get().getKey();
        RunsRows.RunLine line = at.get().getValue();
        Label title = styled(line.name(), "runs-group-name");
        Button close = new Button("✕");
        close.setOnAction(e -> togglePick(runId));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, title, new Label(group.name()), spacer, close);
        head.setAlignment(Pos.CENTER_LEFT);
        List<Node> nodes = new ArrayList<>(List.of(head));
        Optional<Node> own = views.node(PANE, group.bot(), line);
        if (own.isPresent()) {
            kept.add(HostedViews.key(PANE, runId));
            nodes.add(own.get());
        } else {
            for (RunsRows.Card card : line.cards()) nodes.add(StatusCards.card(card, registryFolder, 320));
            if (line.cards().isEmpty()) nodes.add(note("No plugin of this run told how it goes yet."));
        }
        waits().flatMap(w -> w.askOf(runId)).ifPresent(ask -> {
            StatusCards.question(ask).forEach(words -> nodes.add(new Label(words)));
            nodes.add(answer(PANE, ask));
        });
        HBox actions = new HBox(8);
        if (group.dir().isPresent()) {
            Button stop = new Button("■ Stop");
            stop.setOnAction(e -> stop(List.of(line.run())));
            actions.getChildren().add(stop);
        }
        if (views.offers(group.bot(), line)) {
            Button watch = new Button("Watch live");
            watch.setOnAction(e -> watch(group, line));
            actions.getChildren().add(watch);
        }
        group.dir().ifPresent(dir -> {
            Button editIt = new Button("Edit the bot");
            editIt.setOnAction(e -> edit.accept(dir));
            actions.getChildren().add(editIt);
        });
        nodes.add(actions);
        group.dir().ifPresent(dir -> {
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
        Thread.ofVirtual().name("runs-board-log").start(() -> {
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
                if (changed && picked.filter(runId::equals).isPresent() && showing()) draw();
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
        if (root.getScene() != null) window.initOwner(root.getScene().getWindow());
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
        Thread.ofVirtual().name("runs-board-stop").start(() -> {
            for (RunRegistry.LiveRun live : RunRegistry.ofThisPc().live()) {
                if (ids.contains(live.runId())) SeveralRuns.stop(live);
            }
            Platform.runLater(this::read);
        });
    }

    // --- A bot's dealing (P-A) ---

    /** The rows a count deals that are not live yet, the capacity, what the last start said and the shared values. */
    private List<Node> dealing(Deals d) {
        Path dir = only.orElseThrow();
        Optional<LiveRunsView.Group> mine = view.groupOf(dir);
        RunsRows table = RunsRows.of(mine, told(), counted, asked, view.others(dir), System.currentTimeMillis());
        List<Node> nodes = new ArrayList<>();
        // The live runs are drawn below, by density; here only what a start would deal and what holds it.
        List<RunsRows.Row> rows = table.rows().stream().filter(row -> row.kind() != RunsRows.Kind.LIVE).toList();
        if (!table.columns().isEmpty() && !rows.isEmpty()) {
            GridPane grid = grid(table.columns().size() + 1);
            int r = 0;
            List<Node> heads = new ArrayList<>();
            for (String column : table.columns()) heads.add(styled(RunsRows.heading(column), "gallery-card-note"));
            heads.add(styled("status", "gallery-card-note"));
            grid.addRow(r++, heads.toArray(Node[]::new));
            for (RunsRows.Row row : rows) {
                String style = switch (row.kind()) {
                    case LIVE -> "runs-live";
                    case READY -> "runs-ready";
                    case MISSING -> "runs-missing";
                    case OTHER -> "runs-other";
                };
                List<Node> cells = new ArrayList<>();
                for (String column : table.columns()) cells.add(cell(row, column, style));
                cells.add(styled((row.kind() == RunsRows.Kind.READY ? "◆ "
                        : row.kind() == RunsRows.Kind.MISSING ? "◇ " : "") + row.shownStatus(), style));
                grid.addRow(r++, cells.toArray(Node[]::new));
            }
            nodes.add(grid);
        }
        if (table.columns().isEmpty() && counted.isPresent()) {
            nodes.add(note("No pool deals this bot's runs: every run gets the same values. Add a pool in Settings."));
        }
        if (counting) nodes.add(note("Counting what can run…"));
        else counted.ifPresent(c -> nodes.add(capacity(d, c, table)));
        if (!said.isEmpty()) nodes.add(note(said));

        String shared = d.shared(table.columns());
        Button parameters = new Button("Settings…");
        parameters.setOnAction(e -> d.parameters());
        // The bot's own parameters only: with none, every run gets the settings below, pooled or not.
        String none = table.columns().isEmpty() ? "Every run gets the same settings."
                : "Each run gets the settings below, and its pooled values from its row.";
        Label sharedLine = note(shared.isEmpty() ? none
                : "Shared by every run: " + shared + ". Change them, or add a pool, in Settings.");
        HBox foot = new HBox(10, sharedLine, parameters);
        foot.setAlignment(Pos.CENTER_LEFT);
        nodes.add(foot);
        if (!table.columns().isEmpty()) {
            nodes.add(note("A click on a ready row's cell pins that pick. A run's Claims in code are decided while it runs."));
        }
        VBox box = new VBox(8);
        box.getChildren().setAll(nodes);
        box.getStyleClass().add("runs-deals");
        return List.of(box);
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
    private Node capacity(Deals d, CoreEvent.RunsStarted count, RunsRows table) {
        Label words = new Label(count.words());
        words.setWrapText(true);
        words.getStyleClass().add("runs-group-name");
        FlowPane line = new FlowPane(8, 6, words);
        int missing = asked - table.ready();
        for (String title : count.offers()) {
            Button offer = new Button(title);
            offer.setOnAction(e -> {
                // The core listed it by title only; the action is the plugin's own, run on the user's click.
                said = d.offer(title, asked, Math.max(missing, 1)) ? ""
                        : "\"" + title + "\" is no longer offered. The count is read again.";
                count();
            });
            line.getChildren().add(offer);
        }
        for (String warning : count.warnings()) line.getChildren().add(styled(warning, "runs-missing"));
        return line;
    }

    /** Asks the core what the runs asked for would be dealt, holding nothing. */
    private void count() {
        Deals d = deals.orElseThrow();
        if (counting) {
            countAgain = true;
            return;
        }
        counting = true;
        countAgain = false;
        SeveralAsk ask = new SeveralAsk(asked, SeveralAsk.How.COUNT, Map.copyOf(pins));
        draw();
        // What the last start said stays until the user changes the ask: the count after a start keeps it.
        ask(d, ask, result -> counted = Optional.of(result));
    }

    /**
     * Starts the rows the count dealt, as pinned: a bot's page's <i>▶ Start N</i>. Asked while a count is out, it
     * starts once that count answers.
     */
    public void start() {
        Deals d = deals.orElseThrow();
        // A second click while a start is out starts nothing more: only a count is waited on.
        if (starting) return;
        if (counting) {
            startWanted = true;
            return;
        }
        startWanted = false;
        counting = true;
        starting = true;
        SeveralAsk ask = new SeveralAsk(asked, SeveralAsk.How.START, Map.copyOf(pins));
        draw();
        ask(d, ask, result -> {
            said = RunsRows.said(result);
            pins.clear();
            counted = Optional.empty();
            countAgain = true;
        });
    }

    private void ask(Deals d, SeveralAsk ask, Consumer<CoreEvent.RunsStarted> heard) {
        Thread.ofVirtual().name("runs-board-ask").start(() -> {
            String refused = null;
            CoreEvent.RunsStarted result = null;
            try {
                result = d.ask(ask);
            } catch (IOException | RuntimeException e) {
                // A refusal says why; anything else still frees the board for the next ask.
                refused = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            CoreEvent.RunsStarted answer = result;
            String why = refused;
            Platform.runLater(() -> {
                counting = false;
                starting = false;
                if (answer != null) heard.accept(answer);
                else {
                    said = why == null ? "The core did not answer." : why;
                    counted = Optional.empty();
                }
                if (startWanted) start();
                else if (countAgain) count();
                else draw();
                read();
            });
        });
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
