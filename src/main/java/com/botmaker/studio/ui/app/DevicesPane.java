// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.pilot.account.AccountDevice;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The BotMaker account's devices (phones and browsers signed in to it), each with <b>Remove</b>. Removing one takes its
 * access to every PC of the account away: each PC re-keys, and re-seals the new pairing to the devices that stay. A
 * phone paired only by scanning the code, with no account, loses the pairing and must scan again; the confirmation
 * says so before anything is removed.
 */
final class DevicesPane extends VBox {

    /** The core's answers; each completes with the account's devices now, or fails with the sentence to show. */
    interface Source {
        CompletableFuture<List<AccountDevice>> list();

        CompletableFuture<List<AccountDevice>> remove(String deviceId);
    }

    private final Supplier<Window> owner;
    private final Source source;
    private final VBox rows = new VBox(4);
    private final Label said = new Label();
    private final Button refresh = new Button("Refresh");

    DevicesPane(Supplier<Window> owner, Source source) {
        super(6);
        this.owner = owner;
        this.source = source;
        said.setWrapText(true);
        refresh.setOnAction(e -> load());
        Label about = new Label("Phones and browsers signed in to your BotMaker account.");
        about.setWrapText(true);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(8, about, gap, refresh);
        head.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, rows, said);
        rows.getChildren().add(new Label("Not loaded yet."));
    }

    /** Lists the devices again. On the FX thread. */
    void load() {
        refresh.setDisable(true);
        said.setText("Loading…");
        source.list().whenComplete((list, failed) -> Platform.runLater(() -> shown(list, failed)));
    }

    /** Empties the list: signed out. */
    void clear() {
        rows.getChildren().setAll(new Label("Sign in to see your devices."));
        said.setText("");
    }

    private void shown(List<AccountDevice> list, Throwable failed) {
        refresh.setDisable(false);
        if (failed != null) {
            // Signed in but not listed: no stale "Sign in" or old rows under the reason.
            rows.getChildren().setAll(new Label("Your devices could not be listed."));
            said.setText(reason(failed));
            return;
        }
        said.setText("");
        rows.getChildren().clear();
        if (list.isEmpty()) {
            rows.getChildren().add(new Label("No device yet: sign in to the BotMaker app on a phone."));
            return;
        }
        for (AccountDevice device : list) {
            String name = device.name().isBlank() ? "Unnamed device" : device.name();
            Label what = new Label(name + (device.lastSeen().isBlank() ? "" : " · last seen " + day(device.lastSeen())));
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Button remove = new Button("Remove");
            remove.setOnAction(e -> confirmRemove(device, name));
            HBox row = new HBox(8, what, gap, remove);
            row.setAlignment(Pos.CENTER_LEFT);
            rows.getChildren().add(row);
        }
    }

    private void confirmRemove(AccountDevice device, String name) {
        if (!BotMakerAccountBar.confirm(owner.get(), "Remove " + name + " from your BotMaker account? It loses access "
                + "to every PC of the account. Each of those PCs gets a new pairing: the devices of your account keep "
                + "access, but phones paired only by scanning the QR code (without a BotMaker account) will need to "
                + "scan again.")) {
            return;
        }
        refresh.setDisable(true);
        said.setText("Removing " + name + "…");
        source.remove(device.deviceId()).whenComplete((list, failed) -> Platform.runLater(() -> shown(list, failed)));
    }

    /** The date part of an ISO-8601 instant, as the relay wrote it. */
    private static String day(String instant) {
        int t = instant.indexOf('T');
        return t > 0 ? instant.substring(0, t) : instant;
    }

    private static String reason(Throwable failed) {
        Throwable t = failed;
        while (t.getCause() != null && (t.getMessage() == null || t instanceof java.util.concurrent.CompletionException)) {
            t = t.getCause();
        }
        return t.getMessage() == null ? "The devices could not be listed." : t.getMessage();
    }
}
