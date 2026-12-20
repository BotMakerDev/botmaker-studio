// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.sharing.FirebaseSession;
import com.botmaker.core.sharing.GoogleAuth;
import com.botmaker.shared.oauth.DeviceFlow;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.concurrent.CompletableFuture;

import static com.botmaker.studio.ui.app.DeviceSignIn.show;

/**
 * Sign-in to the <b>BotMaker account</b> (a Firebase user of project {@code botmaker-pilot}), with Google or GitHub,
 * each through its OAuth device flow ({@link DeviceSignIn}) and then exchanged for a Firebase session
 * ({@link FirebaseSession}). Separate from {@link GitHubAccountBar}'s publishing sign-in: the GitHub button here keeps
 * its token under its own key, and signing in to one does not sign in to the other.
 *
 * <p>Signed in, it offers <b>Sign out</b> and <b>Remove this PC from my account</b>. The Google button shows only once
 * Google's device-flow client is configured ({@link GoogleAuth#isConfigured()}).
 */
final class BotMakerAccountBar extends VBox {

    /** What the host does as the account changes; each runs on the FX thread. */
    interface Listener {
        /** Signed in now: the host claims this PC for the account. */
        void signedIn();

        /** Signed out. */
        void signedOut();

        /** The user confirmed taking this PC out of the account. */
        void removeThisPc();
    }

    private final Window owner;
    private final FirebaseSession session;
    private final GoogleAuth google;
    private final Listener listener;

    private final Label status = new Label();
    private final Button googleButton = new Button("Sign in with Google");
    private final Button gitHubButton = new Button("Sign in with GitHub");
    private final Button signOut = new Button("Sign out");
    private final Button removePc = new Button("Remove this PC from my account");

    BotMakerAccountBar(Window owner, FirebaseSession session, GoogleAuth google, Listener listener) {
        super(6);
        this.owner = owner;
        this.session = session;
        this.google = google;
        this.listener = listener;

        status.setWrapText(true);
        googleButton.setOnAction(e -> signInWithGoogle());
        gitHubButton.setOnAction(e -> signInWithGitHub());
        signOut.setOnAction(e -> {
            session.signOut();
            refresh();
            listener.signedOut();
        });
        removePc.setOnAction(e -> {
            if (confirm(owner, "Take this PC out of your BotMaker account? Your phones stop seeing it in their list "
                    + "until you sign in here again.")) {
                listener.removeThisPc();
            }
        });
        FlowPane buttons = new FlowPane(8, 6, googleButton, gitHubButton, signOut, removePc);
        buttons.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(status, buttons);
        refresh();
    }

    /** Re-reads the session and shows the buttons that fit it. */
    void refresh() {
        boolean in = session.isSignedIn();
        show(googleButton, !in && google.isConfigured());
        show(gitHubButton, !in);
        show(signOut, in);
        show(removePc, in);
        if (!in) {
            status.setText("Sign in to your BotMaker account so your phones can find this PC and ask to join it, "
                    + "without scanning a code.");
            return;
        }
        String email = session.email();
        status.setText(email.isBlank() ? "Signed in to BotMaker." : "Signed in to BotMaker as " + email + ".");
    }

    private void signInWithGoogle() {
        disable(true);
        DeviceSignIn.run(owner, "Google", status, google::requestDeviceCode,
                code -> google.pollForToken(code).thenCompose(ignored -> {
                    String idToken = google.idToken();
                    if (idToken == null) {
                        return CompletableFuture.failedFuture(new IllegalStateException("Google gave no ID token."));
                    }
                    return session.signInWithGoogle(idToken);
                }),
                this::finished, listener::signedIn);
    }

    private void signInWithGitHub() {
        disable(true);
        DeviceFlow flow = FirebaseSession.gitHubFlow();
        DeviceSignIn.run(owner, "GitHub", status, flow::requestCode,
                code -> flow.pollForToken(code, () -> false).thenCompose(session::signInWithGitHub),
                this::finished, listener::signedIn);
    }

    private void finished() {
        disable(false);
        String said = status.getText();
        refresh();
        // A failure is said by DeviceSignIn after this runs; a success is said by refresh.
        if (!session.isSignedIn()) status.setText(said);
    }

    private void disable(boolean busy) {
        googleButton.setDisable(busy);
        gitHubButton.setDisable(busy);
    }

    /** Asks {@code question} with OK and Cancel; true on OK. */
    static boolean confirm(Window owner, String question) {
        Alert alert = ThemedWindows.alert(Alert.AlertType.CONFIRMATION, question, ButtonType.OK, ButtonType.CANCEL);
        if (owner != null) alert.initOwner(owner);
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }
}
