// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.pilot.account.PcAccount;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * "Pixel 8 wants to join this PC. Check code 123456. Approve?": a phone of the BotMaker account asks to join this PC.
 * It opens the request at once ({@code join-open}), and shows the check code only once the phone's reveal matched what
 * it committed to; the user compares it with the code on the phone, then approves with one click. Refuse, or closing
 * the window before answering, refuses the request. When the request cannot be opened (another device answers it, the
 * phone's key did not match its commit, it expired) the window says why and shows no code.
 *
 * <p>The check code is shown here and nowhere else: never logged.
 */
final class ApprovePhoneDialog {

    /** The core's answers; each runs off the FX thread and completes on any thread. */
    interface Answers {
        /** Opens the request; completes with the check code, or fails with the sentence to show. */
        CompletableFuture<String> open(String requestId);

        /** Approves it; completes empty once done, or with why it could not be. */
        CompletableFuture<Optional<String>> approve(String requestId);

        /** Refuses it. */
        void refuse(String requestId);
    }

    private final PcAccount.JoinRequest request;
    private final Answers answers;
    private final Stage stage = new Stage();
    private final Label text = new Label();
    private final Label note = new Label();
    private final Button approve = new Button("Approve");
    private final Button refuse = new Button("Refuse");
    /** Answered or failed: closing no longer refuses. On the FX thread. */
    private boolean settled;

    private ApprovePhoneDialog(PcAccount.JoinRequest request, Answers answers) {
        this.request = request;
        this.answers = answers;
    }

    /** Shows the prompt for {@code request} beside {@code owner} and opens the request. On the FX thread. */
    static void show(Window owner, PcAccount.JoinRequest request, Answers answers) {
        new ApprovePhoneDialog(request, answers).open(owner);
    }

    private String device() {
        return request.deviceName() == null || request.deviceName().isBlank() ? "A phone" : request.deviceName();
    }

    private void open(Window owner) {
        Label title = new Label("Approve phone?");
        title.getStyleClass().add("section-title");
        text.setWrapText(true);
        text.setText(device() + " wants to join this PC. Getting the check code…");
        note.setWrapText(true);
        approve.setDefaultButton(true);
        approve.setDisable(true);
        approve.setOnAction(e -> approve());
        refuse.setOnAction(e -> {
            settle();
            answers.refuse(request.requestId());
            stage.close();
        });
        HBox buttons = new HBox(8, refuse, approve);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        Label hint = new Label("Approve only if the phone shows the same code. Approving gives it the same access as "
                + "scanning this PC's pairing code.");
        hint.setWrapText(true);
        VBox body = new VBox(10, title, text, hint, note, buttons);
        body.setPadding(new Insets(14));

        stage.initModality(Modality.NONE);
        if (owner != null) stage.initOwner(owner);
        stage.setTitle("BotMaker — a phone asks to join");
        stage.setScene(ThemedWindows.scene(body, 420, 230));
        stage.setOnHidden(e -> {
            if (!settled) {
                settled = true;
                answers.refuse(request.requestId());
            }
        });
        stage.show();
        stage.toFront();

        answers.open(request.requestId()).whenComplete((code, failed) -> Platform.runLater(() -> {
            if (settled) return;
            if (failed != null) {
                settle();
                text.setText(device() + " wants to join this PC, but the request could not be checked: "
                        + reason(failed));
                approve.setVisible(false);
                approve.setManaged(false);
                refuse.setText("Close");
                refuse.setOnAction(e -> stage.close());
                return;
            }
            text.setText(device() + " wants to join this PC. Check code " + code + ". Approve?");
            approve.setDisable(false);
        }));
    }

    private void approve() {
        approve.setDisable(true);
        refuse.setDisable(true);
        note.setText("Approving…");
        answers.approve(request.requestId()).whenComplete((why, failed) -> Platform.runLater(() -> {
            if (failed == null && why.isEmpty()) {
                settle();
                stage.close();
                return;
            }
            // Not sent: the request was not checked or is gone. Nothing more to do with it.
            settle();
            note.setText("Not approved: " + (failed != null ? reason(failed) : why.get()));
            approve.setVisible(false);
            approve.setManaged(false);
            refuse.setDisable(false);
            refuse.setText("Close");
            refuse.setOnAction(e -> stage.close());
        }));
    }

    private void settle() {
        settled = true;
    }

    private static String reason(Throwable failed) {
        Throwable t = failed;
        while (t.getCause() != null && (t.getMessage() == null || t instanceof java.util.concurrent.CompletionException)) {
            t = t.getCause();
        }
        return t.getMessage() == null ? "unknown error" : t.getMessage();
    }
}
