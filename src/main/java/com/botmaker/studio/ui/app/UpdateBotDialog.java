// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.calls.ChainUpdate;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Updating a bot this one calls to another version (spec {@code 2026-12-03-called-bot-inputs-design.md}): nothing to
 * answer, since the called bot's own parameters are its own. It says which parameters this bot gains, one per type the
 * new version takes from its caller that this bot has none of.
 */
public final class UpdateBotDialog {

    private UpdateBotDialog() {
    }

    /** What the dialog shows for {@code update}. */
    public static Node body(ChainUpdate.Update update) {
        VBox node = new VBox(4);
        node.setPadding(new Insets(4));
        if (update.adds().isEmpty()) {
            node.getChildren().add(new Label("Nothing to add: this bot already has what "
                    + update.bot().artifactId() + " " + update.toVersion() + " takes from it."));
            return node;
        }
        node.getChildren().add(new Label(update.bot().artifactId() + " " + update.toVersion()
                + " takes from this bot what it has none of, so it gains:"));
        for (String added : update.adds()) {
            node.getChildren().add(new Label(added + " — at its type's blank value; set it in Parameters"));
        }
        return node;
    }

    /** Asks over {@code owner}; whether the user pressed Update. */
    public static boolean ask(Window owner, ChainUpdate.Update update) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Update " + update.bot().artifactId());
        dialog.setHeaderText("Update " + update.bot().artifactId() + " " + update.fromVersion() + " → "
                + update.toVersion());
        ButtonType apply = new ButtonType("Update", ButtonType.OK.getButtonData());
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, apply);
        dialog.getDialogPane().setContent(body(update));
        return dialog.showAndWait().filter(apply::equals).isPresent();
    }
}
