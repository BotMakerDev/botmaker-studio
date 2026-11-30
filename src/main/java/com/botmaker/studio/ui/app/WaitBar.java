// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.studio.services.ProjectWaits;
import com.botmaker.studio.ui.app.runs.StatusCards;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The editor's amber bar under the ribbon while one of the project's runs waits on its user (spec
 * {@code 2026-11-29-run-waits-on-you-design.md} § Studio, the user's pick S2): the newest wait's headline, its first
 * picture small, a link opening the bot's run page on that run, and its ask's controls when it asks; gone when nothing
 * waits. FX thread only.
 */
final class WaitBar {

    /**
     * What the bar shows: the newest wait, and how many others wait.
     */
    record Shown(ProjectWaits.Wait newest, int more) {

        /** {@code ⏳ Tap 64 on your phone}, then {@code · 2 more wait} when others do. */
        String line() {
            return "⏳ " + newest.status().headline() + (more == 0 ? "" : " · " + more + " more " + (more == 1
                    ? "waits" : "wait"));
        }
    }

    /** The bar for {@code waits}, newest first; empty while nothing waits. */
    static Optional<Shown> shown(List<ProjectWaits.Wait> waits) {
        return waits.isEmpty() ? Optional.empty() : Optional.of(new Shown(waits.getFirst(), waits.size() - 1));
    }

    /** The status bar's chip: {@code ⏳ 2 · Tap 64 on your phone}; empty while nothing waits. */
    static String chip(List<ProjectWaits.Wait> waits) {
        return waits.isEmpty() ? "" : "⏳ " + waits.size() + " · " + waits.getFirst().status().headline();
    }

    private final ProjectWaits waits;
    private final Path folder;
    private final Consumer<String> openRun;
    private final HBox node = new HBox(10);
    private Optional<Shown> drawn = Optional.empty();
    private long answerOf = -1;

    /**
     * @param folder  the run registry's folder, where a status's pictures are
     * @param openRun opens the bot's run page on Home on the run of that id
     */
    WaitBar(ProjectWaits waits, Path folder, Consumer<String> openRun) {
        this.waits = waits;
        this.folder = folder;
        this.openRun = openRun;
        node.getStyleClass().add("wait-bar");
        node.pseudoClassStateChanged(StatusCards.WAITS, true);
        node.setAlignment(Pos.CENTER_LEFT);
        node.setVisible(false);
        node.managedProperty().bind(node.visibleProperty());
    }

    Node node() {
        return node;
    }

    /** Draws the newest wait again; only what changed is rebuilt, so an answer being typed stays. */
    void refresh() {
        Optional<Shown> now = shown(waits.waits());
        if (now.equals(drawn)) return;
        drawn = now;
        node.setVisible(now.isPresent());
        if (now.isEmpty()) {
            node.getChildren().clear();
            answerOf = -1;
            return;
        }
        ProjectWaits.Wait wait = now.get().newest();
        Optional<ProjectWaits.Ask> ask = wait.ask();
        Node answer = ask.isPresent() && ask.get().id() == answerOf && node.getChildren().size() > 1
                ? node.getChildren().get(node.getChildren().size() - 1) : null;
        Label line = new Label(now.get().line());
        line.getStyleClass().add("runs-group-name");
        line.setWrapText(true);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox.setHgrow(line, Priority.SOMETIMES);
        node.getChildren().setAll(line);
        StatusCards.first(wait.status(), folder, 40).ifPresent(node.getChildren()::add);
        if (!wait.runId().equals(ProjectWaits.THIS_RUN)) {
            Hyperlink open = new Hyperlink("Open in Runs");
            open.setOnAction(e -> openRun.accept(wait.runId()));
            node.getChildren().add(open);
        }
        node.getChildren().add(spacer);
        if (ask.isPresent()) {
            StatusCards.question(ask.get()).forEach(words -> node.getChildren().add(new Label(words)));
            if (answer == null) {
                ProjectWaits.Ask open = ask.get();
                answer = StatusCards.answer(open, value -> waits.answer(open.id(), value));
            }
            answerOf = ask.get().id();
            node.getChildren().add(answer);
        } else {
            answerOf = -1;
        }
    }
}
