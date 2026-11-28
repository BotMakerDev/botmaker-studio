// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The Parameters window's side panel (2026-11-28, spec parameters-side-panel §3, option B): one parameter's editor at
 * the window's right, beside the cards, in place of the popover dialog. A frame only: the window builds the body,
 * because the body reads and writes the window's rows, history and pools.
 *
 * <p>No OK and no Cancel: every change in it is written as it is made, one step of the window's undo. ✕ or Esc closes
 * it; a click on another card switches it.
 */
final class ParamPanel extends VBox {

    /** The panel's width; the cards flow in what is left. */
    static final double WIDTH = 320;

    private final Label title = new Label();
    private final Label said = new Label();
    private final VBox body = new VBox(8);

    /** @param openInCode opens the parameter's declaration; null offers no link */
    ParamPanel(Runnable close, Runnable openInCode) {
        super(8);
        getStyleClass().add("param-panel");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        setPadding(new Insets(10));

        title.getStyleClass().add("param-card-name");
        title.setWrapText(true);
        Button shut = new Button("✕");
        shut.getStyleClass().add("row-icon-button");
        shut.setTooltip(new Tooltip("Close (Esc). Everything here is already saved; ↶ takes it back."));
        shut.setOnAction(e -> close.run());
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(6, title, spacer, shut);
        head.setAlignment(Pos.CENTER_LEFT);

        said.getStyleClass().add("dialog-error-text");
        said.setWrapText(true);
        said.setManaged(false);
        said.setVisible(false);

        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(head, said, scroll);
        if (openInCode != null) {
            Button open = new Button("Open in code");
            open.setOnAction(e -> openInCode.run());
            getChildren().add(open);
        }
    }

    /** Shows {@code content} under {@code heading}, in place of what was shown. */
    void show(String heading, Node content) {
        title.setText(heading);
        body.getChildren().setAll(content);
    }

    /** Says why the last change was not written; blank says nothing. */
    void say(String message) {
        boolean any = message != null && !message.isBlank();
        said.setText(any ? message : "");
        said.setManaged(any);
        said.setVisible(any);
    }
}
