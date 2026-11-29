// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.studio.ui.app.botinfo.BotIconView;
import com.botmaker.studio.ui.app.runs.RunsRows;
import com.botmaker.studio.ui.app.runs.RunsWindow;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * A bot's run page on Home (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 5, the user's U1): its name,
 * <i>✎ Edit</i>, <i>▶ Start N</i> and <i>Stop all</i>, its live runs as the Runs board draws them (density, cards,
 * the run's pane on a click), and <i>▸ Settings</i> below. Starting opens nothing: the core starts the runs, the bot
 * open or not ({@link RunStarts}). <i>▸ Settings</i> unfolds the bot's parameters in place (phase 5b, {@link Settings}),
 * let go when folded or when the page is left.
 */
public final class RunPage {

    /** What the page asks of the shell. */
    public interface Actions {
        /** Opens the bot in the editor, or shows it when it is open. */
        void edit(Path dir);

        /** Gets the bot's settings and hands them to {@code unfold} on the FX thread ({@link BotSettings}). */
        void settings(Path dir, Consumer<Settings> unfold);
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
    private final RunStarts starts;
    private final RunsWindow board;
    private final Spinner<Integer> count = new Spinner<>(1, SeveralRuns.MOST, 1);
    private final Button start = new Button(START + 1);
    private final Label said = new Label();
    private final VBox root;
    private final Actions actions;
    private final Button settingsButton = new Button(SETTINGS_FOLDED);
    private final VBox fold = new VBox();
    private boolean starting;
    /** Whether the user unfolded the settings: kept while the page is away, which lets them go. */
    private boolean unfolded;
    private boolean onScreen;
    /** The settings in the fold, or null; {@link #asking} counts the asks, so a late answer of an old one is closed. */
    private Settings settings;
    private int asking;

    /**
     * @param runPageOf shows another bot's run page (the board's links)
     * @param bots      My bots' folders
     */
    public RunPage(Path dir, String name, RunStarts starts, Actions actions, Consumer<Path> runPageOf,
                   Supplier<List<Path>> bots) {
        this.dir = dir.toAbsolutePath().normalize();
        this.starts = starts;
        this.actions = actions;
        this.board = RunsWindow.board(Optional.of(this.dir), runPageOf, actions::edit, bots);

        Label title = new Label(name);
        title.getStyleClass().add("runner-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button edit = new Button("✎ Edit");
        edit.setOnAction(e -> actions.edit(this.dir));
        // Its arrows only, [− n +]: typed text would reach the factory's converter unchecked.
        count.setPrefWidth(80);
        count.valueProperty().addListener((o, was, now) -> start.setText(START + now));
        start.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        start.setOnAction(e -> start());
        Button stopAll = new Button("Stop all");
        stopAll.setOnAction(e -> stopAll());
        HBox head = new HBox(10, BotIconView.local(name, this.dir, 30), title, spacer, edit, count, start, stopAll);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("run-page-head");

        said.getStyleClass().add("gallery-card-note");
        said.setWrapText(true);
        said.managedProperty().bind(said.visibleProperty());
        said.setVisible(false);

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
        // The runs and the cards share the page, the cards up to their own height.
        VBox.setVgrow(fold, Priority.SOMETIMES);

        root = new VBox(10, head, said, runs, settingsButton, fold);
        root.setPadding(new Insets(16, 20, 16, 20));
        root.getStyleClass().add("run-page");
    }

    public Path dir() {
        return dir;
    }

    public Node node() {
        return root;
    }

    /** Reads its runs while shown; left, it stops and closes the plugins' views it showed. */
    public void shown(boolean shown) {
        onScreen = shown;
        board.reading(shown);
        // Left, its settings go with their plugins, and come back read again: the bot may be opened meanwhile.
        if (shown && unfolded && settings == null) askSettings();
        else if (!shown) letGoSettings();
    }

    /** Asks the shell for the settings and puts them in the fold when they come, unless they are no longer wanted. */
    private void askSettings() {
        int ask = ++asking;
        Label loading = new Label("Reading the settings…");
        loading.getStyleClass().add("gallery-card-note");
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

    /** Starts the runs asked for, off the FX thread; what started, or why none did, is said under the head. */
    void start() {
        if (starting) return;
        starting = true;
        start.setDisable(true);
        int runs = count.getValue();
        Thread.ofVirtual().name("run-page-start").start(() -> {
            String words;
            try {
                CoreEvent.RunsStarted started = starts.start(dir, runs);
                words = RunsRows.said(started);
            } catch (Exception e) {
                words = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String told = words;
            Platform.runLater(() -> {
                starting = false;
                start.setDisable(false);
                said.setText(told);
                said.setVisible(!told.isBlank());
                board.reading(root.getScene() != null);
            });
        });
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
