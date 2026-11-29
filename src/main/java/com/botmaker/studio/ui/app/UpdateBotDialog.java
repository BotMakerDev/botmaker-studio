// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.calls.ChainUpdate;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Updating a bot this one calls to another version (spec {@code 2026-11-29-bot-contract-design.md} §5.6, §9 pick B):
 * only the questions. What the new version adds and what it renamed by its own rule fold into one summary line; each
 * parameter it lacks asks what it became — one of the parameters added to its group at its type — or to drop it with its
 * value, or to leave it while the caller's code names it, the default.
 */
public final class UpdateBotDialog {

    private UpdateBotDialog() {
    }

    /** The dialog's body over {@code update}, and the choices it holds now. */
    public static final class Form {
        private final VBox node = new VBox(10);
        private final Map<String, Question> questions = new LinkedHashMap<>();

        public Form(ChainUpdate.Update update) {
            node.setPadding(new Insets(4));
            List<ChainUpdate.Change> quiet = update.changes().stream()
                    .filter(change -> !(change instanceof ChainUpdate.Change.Gone)).toList();
            long added = quiet.stream().filter(ChainUpdate.Change.Added.class::isInstance).count();
            long carried = quiet.size() - added;
            VBox listed = new VBox(2);
            for (ChainUpdate.Change change : quiet) {
                listed.getChildren().add(new Label(switch (change) {
                    case ChainUpdate.Change.Added a -> a.parameter() + " — new, at its starting value";
                    case ChainUpdate.Change.Carried c -> c.from() + " → " + c.parameter() + " — your value moves";
                    case ChainUpdate.Change.Gone g -> g.parameter();
                }));
            }
            TitledPane summary = new TitledPane(added + " new, " + carried + " renamed (your value moves)", listed);
            summary.setExpanded(false);
            summary.setDisable(quiet.isEmpty());
            node.getChildren().add(summary);
            for (ChainUpdate.Change.Gone gone : update.gone()) {
                Question question = new Question(gone);
                questions.put(gone.parameter(), question);
                node.getChildren().add(question.node);
            }
            if (update.gone().isEmpty()) {
                node.getChildren().add(new Label("No parameter is gone: nothing to answer."));
            }
        }

        public Node node() {
            return node;
        }

        /** What each gone parameter's question says now; one left on its default is absent (kept while named). */
        public Map<String, ChainUpdate.Choice> choices() {
            Map<String, ChainUpdate.Choice> out = new LinkedHashMap<>();
            questions.forEach((parameter, question) -> question.choice().ifPresent(c -> out.put(parameter, c)));
            return out;
        }
    }

    /** One gone parameter's three answers. */
    private static final class Question {
        private final VBox node;
        private final RadioButton became = new RadioButton("It became:");
        private final RadioButton drop = new RadioButton("nothing — drop it and its value");
        private final RadioButton keep = new RadioButton("leave it while my code names it");
        private final ComboBox<String> candidates = new ComboBox<>();

        Question(ChainUpdate.Change.Gone gone) {
            ToggleGroup group = new ToggleGroup();
            for (RadioButton each : List.of(became, drop, keep)) each.setToggleGroup(group);
            keep.setSelected(true);
            candidates.getItems().setAll(gone.candidates());
            if (!gone.candidates().isEmpty()) candidates.getSelectionModel().selectFirst();
            became.setDisable(gone.candidates().isEmpty());
            candidates.disableProperty().bind(became.selectedProperty().not());
            Label heading = new Label(gone.parameter() + " is gone.");
            heading.setStyle("-fx-font-weight: bold;");
            List<Node> rows = new ArrayList<>(List.of(heading, new HBox(6, became, candidates), drop, keep));
            node = new VBox(4, rows.toArray(Node[]::new));
            node.getStyleClass().add("update-question");
            node.setUserData(gone.parameter());
        }

        Optional<ChainUpdate.Choice> choice() {
            if (drop.isSelected()) return Optional.of(new ChainUpdate.Choice.Drop());
            if (became.isSelected() && candidates.getValue() != null) {
                return Optional.of(new ChainUpdate.Choice.Becomes(candidates.getValue()));
            }
            return Optional.empty();
        }
    }

    /** Asks over {@code owner}; the choices once the user pressed Update, empty when cancelled. */
    public static Optional<Map<String, ChainUpdate.Choice>> ask(Window owner, ChainUpdate.Update update) {
        Form form = new Form(update);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Update " + update.bot().artifactId());
        dialog.setHeaderText("Update " + update.bot().artifactId() + " " + update.fromVersion() + " → "
                + update.toVersion());
        ButtonType apply = new ButtonType("Update", ButtonType.OK.getButtonData());
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, apply);
        dialog.getDialogPane().setContent(form.node());
        return dialog.showAndWait().filter(apply::equals).map(pressed -> form.choices());
    }
}
