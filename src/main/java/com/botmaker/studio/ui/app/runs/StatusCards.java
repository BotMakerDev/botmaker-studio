// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.run.AskAnswers;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.run.RunStatus;
import com.botmaker.studio.services.ProjectWaits;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * How Studio draws a run's status where its plugin gives no view of its own (spec
 * {@code 2026-11-29-run-waits-on-you-design.md} § Studio): a card per plugin, its still, headline, progress and facts,
 * amber while it waits on its user; and an open ask's controls, answered in place. Shared by Home's runs boards, the
 * editor's bar and the run's pane, so each draws the same card.
 */
public final class StatusCards {

    /** What a card says of a value no line of text answers (2026-12-18): only the assistant's tool answers it. */
    static final String ELSEWHERE = "Answer it by tool, through the assistant.";

    /** A card, a row or a bar whose run waits on its user. */
    public static final PseudoClass WAITS = PseudoClass.getPseudoClass("waits");

    private StatusCards() {}

    /** One plugin's card: its name, still (at most {@code pictureHeight} high, none for 0), headline, progress, facts. */
    public static Node card(RunsRows.Card card, Path folder, double pictureHeight) {
        StoredStatus status = card.status();
        VBox box = new VBox(3);
        box.getStyleClass().add("runs-card");
        box.pseudoClassStateChanged(WAITS, status.waits());
        Label plugin = new Label(card.pluginName());
        plugin.getStyleClass().add("gallery-card-note");
        Label headline = new Label((status.waits() ? "⏳ " : "") + status.headline());
        headline.setWrapText(true);
        headline.getStyleClass().add("runs-group-name");
        box.getChildren().addAll(plugin, headline);
        if (!card.progress().isEmpty()) box.getChildren().add(new Label(card.progress()));
        for (StoredStatus.Fact fact : status.facts()) {
            Label line = new Label(fact.value().isEmpty() ? fact.name() : fact.name() + ": " + fact.value());
            line.getStyleClass().add("gallery-card-note");
            box.getChildren().add(line);
        }
        if (pictureHeight > 0) first(status, folder, pictureHeight).ifPresent(view -> box.getChildren().add(1, view));
        box.setMaxWidth(360);
        return box;
    }

    /** The status's first picture, at most {@code height} high; empty with none, or a file gone or unreadable. */
    public static Optional<ImageView> first(StoredStatus status, Path folder, double height) {
        if (status.pictures().isEmpty()) return Optional.empty();
        return image(status.pictures().getFirst(), folder).map(image -> {
            ImageView view = new ImageView(image);
            view.setPreserveRatio(true);
            view.setFitHeight(Math.min(height, image.getHeight()));
            return view;
        });
    }

    private static Optional<Image> image(StoredStatus.Shot shot, Path folder) {
        Optional<Path> file = shot.in(folder);
        if (file.isEmpty()) return Optional.empty();
        try (InputStream in = Files.newInputStream(file.get())) {
            Image image = new Image(in);
            return image.isError() ? Optional.empty() : Optional.of(image);
        } catch (IOException gone) {
            return Optional.empty();
        }
    }

    /**
     * The status as the contract carries it to a plugin's own view, its pictures read back from their files; a
     * picture gone or unreadable is left out.
     */
    public static RunStatus toRunStatus(StoredStatus stored, Path folder) {
        if (stored.headline().isEmpty()) return RunStatus.none();
        RunStatus status = RunStatus.of(stored.headline()).progress(stored.done(), stored.total());
        for (StoredStatus.Fact fact : stored.facts()) {
            if (!fact.name().isBlank()) status = status.fact(fact.name(), fact.value());
        }
        for (StoredStatus.Shot shot : stored.pictures()) {
            Optional<Path> file = shot.in(folder);
            if (file.isEmpty()) continue;
            try {
                status = status.picture(Files.readAllBytes(file.get()), shot.caption());
            } catch (IOException | IllegalArgumentException unreadable) {
                // the run took it back, or it is no picture: the rest still shows
            }
        }
        return stored.waits() ? status.waitsOnYou() : status;
    }

    /**
     * An open ask's controls: a button per choice (a list past four), Yes and No, or a field and Answer. {@code
     * answer} sends what was picked and says whether the ask took it; a refusal says another place answered first.
     */
    public static Node answer(ProjectWaits.Ask ask, Predicate<String> answer) {
        Label result = new Label();
        result.getStyleClass().add("gallery-card-note");
        HBox box = new HBox(6);
        box.setAlignment(Pos.CENTER_LEFT);
        Predicate<String> send = value -> {
            if (!ask.fits(value)) {
                result.setText("That does not answer it; again.");
                return false;
            }
            boolean took = answer.test(value);
            result.setText(took ? "Answered." : "Answered elsewhere already.");
            box.getChildren().stream().filter(node -> node != result).forEach(node -> node.setDisable(true));
            return took;
        };
        if (!ask.here()) {
            result.setText(ELSEWHERE);
            box.getChildren().add(result);
            return box;
        }
        if (ask.ordered()) {
            box.getChildren().addAll(ranking(ask.choices(), send), result);
            return box;
        }
        switch (ask.kind()) {
            case YES_NO -> box.getChildren().addAll(button("Yes", () -> send.test("true")),
                    button("No", () -> send.test("false")));
            case CHOICE -> {
                if (ask.choices().size() <= 4) {
                    FlowPane choices = new FlowPane(6, 4);
                    for (String choice : ask.choices()) choices.getChildren().add(button(choice, () -> send.test(choice)));
                    box.getChildren().add(choices);
                } else {
                    ComboBox<String> pick = new ComboBox<>();
                    pick.getItems().setAll(ask.choices());
                    pick.getSelectionModel().selectFirst();
                    box.getChildren().addAll(pick, button("Answer", () -> {
                        if (pick.getValue() != null) send.test(pick.getValue());
                    }));
                }
            }
            case TEXT, NUMBER, WHOLE, UNKNOWN -> {
                TextField field = new TextField();
                field.setPromptText(ask.kind().displayName());
                field.setPrefColumnCount(14);
                Runnable typed = () -> send.test(field.getText());
                field.setOnAction(e -> typed.run());
                box.getChildren().addAll(field, button("Answer", typed));
            }
        }
        box.getChildren().add(result);
        return box;
    }

    /**
     * An ordered question's choices, numbered in the order they are clicked (2026-12-18, the run's window's layout C):
     * a numbered one clicked again leaves, Clear starts over, Answer sends the labels first first.
     */
    private static Node ranking(List<String> labels, Predicate<String> send) {
        List<String> order = new ArrayList<>();
        FlowPane rows = new FlowPane(6, 4);
        List<Button> buttons = new ArrayList<>();
        Button answer = button("Answer", () -> send.test(AskAnswers.picked(order)));
        Runnable redraw = () -> {
            for (int i = 0; i < labels.size(); i++) {
                int rank = order.indexOf(labels.get(i));
                buttons.get(i).setText(rank < 0 ? labels.get(i) : (rank + 1) + "  " + labels.get(i));
            }
            answer.setDisable(order.isEmpty());
        };
        for (String label : labels) {
            buttons.add(button(label, () -> {
                if (!order.remove(label)) order.add(label);
                redraw.run();
            }));
        }
        rows.getChildren().addAll(buttons);
        Button clear = button("Clear", () -> {
            order.clear();
            redraw.run();
        });
        redraw.run();
        HBox actions = new HBox(6, clear, answer);
        return new VBox(4, new Label("Click them in the order to try."), rows, actions);
    }

    private static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(e -> action.run());
        return button;
    }

    /** The asks' prompt when its card says something else: the question itself, under the card. */
    public static List<String> question(ProjectWaits.Ask ask) {
        return ask.prompt().isBlank() || ask.prompt().equals(ask.card().headline()) ? List.of() : List.of(ask.prompt());
    }
}
