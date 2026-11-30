// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.studio.core.EditorState;
import com.botmaker.studio.ui.app.botinfo.BotIconView;
import com.botmaker.studio.ui.app.runs.OpenBot;
import com.botmaker.studio.ui.app.runs.RunsBoard;
import com.botmaker.studio.ui.app.runs.RunsRows;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * A bot's run page on Home (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 5, the user's U1): its name,
 * <i>✎ Edit</i>, <i>▶ Start N</i> and <i>Stop all</i>, what N runs would be dealt and its live runs as the Runs board
 * draws them (phase 6: density, cards, the run's pane on a click, pins and the plugins' offers), and <i>▸ Settings</i>
 * below. Starting opens nothing: the core starts the runs, the bot open or not ({@link RunStarts}). <i>▸ Settings</i>
 * unfolds the bot's parameters in place (phase 5b, {@link Settings}), let go when folded or when the page is left.
 */
public final class RunPage {

    /** What the page asks of the shell. */
    public interface Actions {
        /** Opens the bot in the editor, or shows it when it is open. */
        void edit(Path dir);

        /** Gets the bot's settings and hands them to {@code unfold} on the FX thread ({@link BotSettings}). */
        void settings(Path dir, Consumer<Settings> unfold);

        /** What the bot lends the page when it is open in Studio's editor, read each time the page shows. */
        default Optional<OpenBot> open(Path dir) {
            return Optional.empty();
        }

        /** A pool offer of a bot not open: its plugins live in its editor, so it opens and runs it there. */
        default void offerInEditor(Path dir, String title, int asked, int missing) {
            edit(dir);
        }
    }

    /** A bot's settings, unfolded under its runs (phase 5b): the cards, shown or left, and let go once folded. */
    public interface Settings {
        Node node();

        /** Brought on screen, or left: what was typed is recorded on the way out. */
        void showing(boolean shown);

        /** Folded or left for good: what it bound is let go. */
        void close();
    }

    static final String START = "▶ Start ";
    static final String SETTINGS_FOLDED = "▸ Settings";
    static final String SETTINGS_UNFOLDED = "▾ Settings";

    private final Path dir;
    private final RunsBoard board;
    private final Spinner<Integer> count = new Spinner<>(1, SeveralRuns.MOST, 1);
    private final Button start = new Button(START + 1);
    private final VBox root;
    private final Actions actions;
    private final Button settingsButton = new Button(SETTINGS_FOLDED);
    private final VBox fold = new VBox();
    /** Whether the user unfolded the settings: kept while the page is away, which lets them go. */
    private boolean unfolded;
    private boolean onScreen;
    /** The settings in the fold, or null; {@link #asking} counts the asks, so a late answer of an old one is closed. */
    private Settings settings;
    private int asking;
    /** What the bot lent when the page last showed. */
    private Optional<OpenBot> open = Optional.empty();
    /** The shared parameters as last read, and the pooled columns they were read for: read again on a change. */
    private List<String> sharedFor;
    private String shared = "";

    /** @param runPageOf shows another bot's run page (the board's links) */
    public RunPage(Path dir, String name, RunStarts starts, Actions actions, Consumer<Path> runPageOf) {
        this.dir = dir.toAbsolutePath().normalize();
        this.actions = actions;
        this.board = RunsBoard.of(this.dir, new RunsBoard.Deals() {
            @Override
            public CoreEvent.RunsStarted ask(SeveralAsk ask) throws IOException {
                return starts.ask(RunPage.this.dir, ask);
            }

            @Override
            public String shared(List<String> pooled) {
                return sharedOf(pooled);
            }

            @Override
            public boolean offer(String title, int asked, int missing) {
                open = actions.open(RunPage.this.dir);
                if (open.isPresent()) return open.get().offer(title, asked, missing);
                actions.offerInEditor(RunPage.this.dir, title, asked, missing);
                return true;
            }

            @Override
            public void parameters() {
                if (!unfolded) settingsButton.fire();
            }
        }, runPageOf, actions::edit);

        Label title = new Label(name);
        title.getStyleClass().add("runner-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button edit = new Button("✎ Edit");
        edit.setOnAction(e -> actions.edit(this.dir));
        // Its arrows only, [− n +]: typed text would reach the factory's converter unchecked.
        count.setPrefWidth(80);
        count.valueProperty().addListener((o, was, now) -> {
            start.setText(START + now);
            board.asked(now);
        });
        start.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        start.setOnAction(e -> start());
        Button stopAll = new Button("Stop all");
        stopAll.setOnAction(e -> stopAll());
        HBox head = new HBox(10, BotIconView.local(name, this.dir, 30), title, spacer, edit, count, start, stopAll);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("run-page-head");

        Node runs = board.node();
        VBox.setVgrow(runs, Priority.ALWAYS);
        settingsButton.getStyleClass().add("run-page-fold");
        settingsButton.setOnAction(e -> {
            unfolded = !unfolded;
            settingsButton.setText(unfolded ? SETTINGS_UNFOLDED : SETTINGS_FOLDED);
            if (unfolded) askSettings();
            else letGoSettings();
        });
        fold.getStyleClass().add("run-page-settings");
        fold.setMinHeight(0);
        fold.managedProperty().bind(fold.visibleProperty());
        fold.setVisible(false);
        // Unfolded, the cards take a fixed 60 % of the page whatever they hold, so a filter or a reload never moves
        // the line between them and the runs (the user's report, 2026-11-30); they scroll inside it.
        VBox.setVgrow(fold, Priority.NEVER);

        root = new VBox(10, head, runs, settingsButton, fold);
        fold.prefHeightProperty().bind(root.heightProperty().multiply(0.6));
        fold.maxHeightProperty().bind(fold.prefHeightProperty());
        if (runs instanceof Region region) region.setMinHeight(0);
        root.setPadding(new Insets(16, 20, 16, 20));
        root.getStyleClass().add("run-page");
    }

    public Path dir() {
        return dir;
    }

    public Node node() {
        return root;
    }

    /**
     * Reads its runs while shown, with what the bot lends when it is open; left, it stops and closes the plugins'
     * views it showed.
     */
    public void shown(boolean shown) {
        onScreen = shown;
        if (shown) {
            sharedFor = null;
            // Asked again at each read: the bot may close or open while its page shows.
            board.lendFrom(() -> open = actions.open(dir));
        }
        board.reading(shown);
        // Left, its settings go with their plugins, and come back read again: the bot may be opened meanwhile.
        if (shown && unfolded && settings == null) askSettings();
        else if (!shown) letGoSettings();
    }

    /** Opens run {@code runId}'s pane: the editor's bar's run name, its waits chip. */
    public void pick(String runId) {
        board.pick(runId);
    }

    /** Asks the shell for the settings and puts them in the fold when they come, unless they are no longer wanted. */
    private void askSettings() {
        int ask = ++asking;
        // Resolving the bot's libraries and binding its plugins takes seconds: a spinner says it is under way.
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(22, 22);
        Label words = new Label("Reading the settings: the bot's libraries and plugins…");
        HBox loading = new HBox(10, spinner, words);
        loading.setAlignment(Pos.CENTER_LEFT);
        loading.setPadding(new Insets(12, 16, 12, 16));
        fold.getChildren().setAll(loading);
        fold.setVisible(true);
        actions.settings(dir, got -> {
            if (ask != asking || !unfolded || !onScreen) {
                got.close();
                return;
            }
            settings = got;
            Node cards = got.node();
            VBox.setVgrow(cards, Priority.ALWAYS);
            fold.getChildren().setAll(cards);
            got.showing(true);
        });
    }

    private void letGoSettings() {
        asking++;
        Settings held = settings;
        settings = null;
        if (held != null) {
            held.showing(false);
            held.close();
        }
        fold.getChildren().clear();
        fold.setVisible(unfolded && onScreen);
    }

    /** Starts the runs asked for, as dealt and pinned; what started, or why none did, is said above the runs. */
    void start() {
        board.start();
    }

    /** The bot's own parameters no pool fills, {@code Farm.plan()} each: the open bot's project, else its files. */
    private String sharedOf(List<String> pooled) {
        if (pooled.equals(sharedFor)) return shared;
        sharedFor = List.copyOf(pooled);
        try {
            ProjectConfig config = open.map(OpenBot::config).orElseGet(() -> ProjectConfig.forDirectory(dir));
            ProjectState state = open.map(OpenBot::state).orElseGet(() -> {
                EditorState read = new EditorState();
                read.setSourcePath(config.sourceRoot());
                return read;
            });
            List<JavaParameter> own = JavaParameters.scan(config, state).stream()
                    .filter(parameter -> !parameter.declaredByPlugin()).toList();
            shared = own.stream().filter(parameter -> pooled.stream().noneMatch(column ->
                            RunsRows.owner(column).filter(parameter.className()::equals).isPresent()
                                    && RunsRows.heading(column).equals(parameter.name() + "()")))
                    .map(parameter -> parameter.className() + "." + parameter.name() + "()")
                    .collect(Collectors.joining(" · "));
        } catch (RuntimeException unreadable) {
            shared = "";
        }
        return shared;
    }

    /** Stops every live run of this bot, found again by run id in the registry. */
    private void stopAll() {
        Thread.ofVirtual().name("run-page-stop").start(() -> {
            RunRegistry registry = RunRegistry.ofThisPc();
            Set<String> ids = LiveRunsView.of(registry).groupOf(dir)
                    .map(group -> group.runs().stream().map(LiveRunsView.Live::runId).collect(Collectors.toSet()))
                    .orElse(Set.of());
            for (RunRegistry.LiveRun live : registry.live()) {
                if (ids.contains(live.runId())) SeveralRuns.stop(live);
            }
        });
    }
}
