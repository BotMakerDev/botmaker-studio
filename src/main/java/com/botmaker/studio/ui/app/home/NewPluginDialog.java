// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.shared.github.GitHubAuth;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

import java.util.Objects;
import java.util.Optional;

/**
 * <i>＋ New plugin</i>'s two questions (plan {@code 2026-12-19-plugin-project.md} phase 5), as {@code botmaker plugin
 * new <name> --owner <account>} asks them; the package and the class names follow from them.
 */
final class NewPluginDialog {

    /** What was answered: the repository's name and the GitHub account it goes under. */
    record Answers(String name, String owner) {
    }

    private NewPluginDialog() {
    }

    /** Asks, on the FX thread; empty when cancelled. The owner starts as the signed-in GitHub account, if any. */
    static Optional<Answers> ask(Window owner) {
        Dialog<Answers> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("New plugin");
        dialog.setHeaderText("A library and its plugin, from the example plugin");
        TextField name = new TextField();
        name.setPromptText("discord-notifier");
        TextField account = new TextField(Objects.requireNonNullElse(GitHubAuth.rememberedLogin(), ""));
        account.setPromptText("your GitHub account");
        Label hint = new Label("The folder is made in your projects folder: the library <name> and its plugin "
                + "<name>-plugin, groupId com.github.<owner>.");
        hint.getStyleClass().add("dialog-hint");
        hint.setWrapText(true);
        hint.setMaxWidth(420);
        GridPane grid = new GridPane(8, 8);
        grid.addRow(0, new Label("Name"), name);
        grid.addRow(1, new Label("Owner"), account);
        grid.add(hint, 0, 2, 2, 1);
        grid.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty()
                .bind(name.textProperty().isEmpty().or(account.textProperty().isEmpty()));
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? new Answers(name.getText().strip(), account.getText().strip()) : null);
        ThemedWindows.apply(dialog);
        name.requestFocus();
        return dialog.showAndWait();
    }
}
