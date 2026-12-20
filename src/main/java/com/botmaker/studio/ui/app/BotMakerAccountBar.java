// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.sharing.FirebaseSession;
import com.botmaker.shared.oauth.DeviceFlow;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import com.botmaker.studio.util.BrowserLauncher;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import static com.botmaker.studio.ui.app.DeviceSignIn.show;

/**
 * Sign-in to the <b>BotMaker account</b> (a Firebase user of project {@code botmaker-pilot}), with Google or GitHub,
 * using Google's system browser flow or GitHub's device flow and then exchanged for a Firebase session
 * ({@link FirebaseSession}). Separate from {@link GitHubAccountBar}'s publishing sign-in: the GitHub button here keeps
 * its token under its own key, and signing in to one does not sign in to the other.
 *
 * <p>Signed in, it offers <b>Sign out</b> and <b>Remove this PC from my account</b>. The Google button shows only once
 * Google's desktop client is configured.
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
    private final GoogleDesktopSignIn google;
    private CompletableFuture<String> pendingGoogle;
    private final Listener listener;

    private final Label status = new Label();
    private final Button googleButton = new Button("Sign in with Google");
    private final Button gitHubButton = new Button("Sign in with GitHub");
    private final Button signOut = new Button("Sign out");
    private final Button removePc = new Button("Remove this PC from my account");

    /** Fallback when no Firebase key was supplied through the system property or environment. */
    static FirebaseSession localSession(Path config) {
        try {
            String key = Files.readString(config.resolve("firebase-api-key.txt")).strip();
            if (key.isEmpty()) return null;
            return new FirebaseSession(key, FirebaseSession.Http.jdk(), FirebaseSession.Store.credentials(), Clock.systemUTC());
        } catch (IOException ignored) {
            return null;
        }
    }

    BotMakerAccountBar(Window owner, FirebaseSession session, GoogleDesktopSignIn google, Listener listener) {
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
        show(googleButton, !in && google != null);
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
        if (pendingGoogle != null) {
            cancelGoogle();
            finished();
            status.setText("Google sign-in cancelled.");
            return;
        }
        disable(true);
        googleButton.setText("Cancel Google sign-in");
        googleButton.setDisable(false);
        status.setText("Finish Google sign-in in your browser.");
        var attempt = google.start(BrowserLauncher::open);
        pendingGoogle = attempt;
        attempt.whenComplete((token, error) -> Platform.runLater(() -> {
            if (pendingGoogle != attempt) return;
            pendingGoogle = null;
            googleButton.setText("Sign in with Google");
            if (error != null) {
                finished();
                status.setText(error.getCause() instanceof TimeoutException
                        ? "Google sign-in timed out. Try again." : "Google sign-in did not finish. Try again.");
                return;
            }
            googleButton.setDisable(true);
            status.setText("Signing in to BotMaker…");
            session.signInWithGoogle(token).whenComplete((ignored, failure) -> Platform.runLater(() -> {
                finished();
                if (failure == null) listener.signedIn();
                else status.setText("Sign-in failed: " + DeviceSignIn.rootMessage(failure));
            }));
        }));
    }

    void cancelGoogle() {
        if (pendingGoogle != null) pendingGoogle.cancel(false);
        pendingGoogle = null;
        googleButton.setText("Sign in with Google");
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
