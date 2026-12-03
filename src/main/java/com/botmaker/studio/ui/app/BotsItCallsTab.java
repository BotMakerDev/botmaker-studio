// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.ChainUpdate;
import com.botmaker.core.edit.EditResult;
import com.botmaker.studio.services.BotCallsService;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The <b>Bots it calls</b> tab of <b>Plugins &amp; Libraries</b> (spec {@code 2026-11-29-bot-contract-design.md} §9,
 * pick A): each bot the pom links ({@code <type>bmk</type>}), its pin, and where this PC finds it — a release, or in
 * dev mode a {@code -SNAPSHOT} bot's own folder. <i>Add a bot…</i> links one, <i>Update…</i> moves the pin through
 * {@link UpdateBotDialog}, <i>Unlink</i> removes it; each goes to the core, which writes the pom and reloads.
 */
public final class BotsItCallsTab {

    /** What the tab asks the user; a test answers it without a dialog. */
    public interface Asks {
        /** A bot to link, {@code groupId:artifactId} and version; empty when cancelled. */
        Optional<String[]> botToLink();

        /** The version to update {@code row}'s bot to; empty when cancelled. */
        Optional<String> versionFor(BotCallsService.Row row);

        /** Whether to make {@code update}, once shown what this bot gains; false when cancelled. */
        boolean confirms(ChainUpdate.Update update);
    }

    private final BotCallsService service;
    private final Asks asks;
    private final Runnable afterChanged;
    private final Executor background;
    private final TableView<BotCallsService.Row> table = new TableView<>();
    private final Label status = new Label();
    /** What each row's bot takes from this one, a line each, read with the rows. */
    private final Map<BotCallsService.Row, String> takes = new HashMap<>();
    private final VBox node;

    public BotsItCallsTab(BotCallsService service, Runnable afterChanged) {
        this(service, null, afterChanged, work -> Thread.ofVirtual().name("bots-it-calls").start(work));
    }

    /**
     * @param asks       what the tab asks; null asks in dialogs over the tab's window
     * @param background where a link, an update's plan and its write run: each waits on the core, which resolves the
     *                   pom again, so never on the FX thread; a test passes {@code Runnable::run}
     */
    public BotsItCallsTab(BotCallsService service, Asks asks, Runnable afterChanged, Executor background) {
        this.service = service;
        this.afterChanged = afterChanged;
        this.background = background;
        this.asks = asks != null ? asks : new DialogAsks();
        this.node = build();
        refresh();
    }

    public Node node() {
        return node;
    }

    /** Reads the links again. */
    public void refresh() {
        List<BotCallsService.Row> rows = service.rows();
        takes.clear();
        for (BotCallsService.Row row : rows) {
            List<String> lines = service.takes(row);
            takes.put(row, lines.isEmpty() ? "nothing" : String.join("\n", lines));
        }
        table.getItems().setAll(rows);
    }

    private VBox build() {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("This bot calls no other bot. Add one to call it from the bot's code."));
        TableColumn<BotCallsService.Row, String> bot = new TableColumn<>("Bot");
        bot.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().bot().artifactId()));
        TableColumn<BotCallsService.Row, String> version = new TableColumn<>("Version");
        version.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().version()));
        TableColumn<BotCallsService.Row, String> from = new TableColumn<>("From");
        from.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().from()));
        TableColumn<BotCallsService.Row, String> taken = new TableColumn<>("Takes from this bot");
        taken.setCellValueFactory(c -> new SimpleStringProperty(takes.getOrDefault(c.getValue(), "")));
        table.getColumns().setAll(List.of(bot, version, from, taken));
        table.setRowFactory(t -> {
            TableRow<BotCallsService.Row> row = new TableRow<>();
            row.itemProperty().addListener((o, was, now) ->
                    row.setTooltip(now == null ? null : new Tooltip(now.bot().coordinate())));
            return row;
        });

        Button add = new Button("Add a bot…");
        add.setOnAction(e -> add());
        Button update = new Button("Update…");
        update.setOnAction(e -> update());
        Button unlink = new Button("Unlink");
        unlink.setOnAction(e -> unlink());
        update.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        unlink.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());

        Label heading = new Label("Bots it calls");
        heading.setStyle("-fx-font-weight: bold;");
        Label hint = new Label("A bot this one calls runs on its own starting values, but for what it marks"
                + " @Param.FromCaller: each call hands it this bot's parameter of that type."
                + " In Dev mode a -SNAPSHOT version runs straight from its folder in BotMaker's projects.");
        hint.setWrapText(true);
        hint.getStyleClass().add("sdk-upgrade-empty");
        status.setWrapText(true);
        status.getStyleClass().add("sdk-upgrade-detail");
        HBox buttons = new HBox(8, add, update, unlink);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(6, heading, table, hint, buttons, status);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPadding(new Insets(8, 0, 0, 0));
        return box;
    }

    private void add() {
        asks.botToLink().ifPresent(asked -> {
            CalledBot bot;
            try {
                bot = CalledBot.from(asked[0].strip());
            } catch (IllegalArgumentException e) {
                status.setText("A bot is named groupId:artifactId, such as com.github.owner:Repo.");
                return;
            }
            String version = asked[1].strip();
            write(() -> service.link(bot, version), "Linked " + bot.artifactId() + " " + version + ".");
        });
    }

    private void update() {
        BotCallsService.Row row = table.getSelectionModel().getSelectedItem();
        if (row == null) return;
        asks.versionFor(row).ifPresent(version -> {
            status.setText("Reading " + row.bot().artifactId() + " " + version.strip() + "…");
            // The plan may look the version up beyond this PC: off the FX thread, its questions asked back on it.
            background.execute(() -> {
                try {
                    ChainUpdate.Update planned = service.plan(row.bot(), version.strip());
                    Platform.runLater(() -> {
                        if (asks.confirms(planned)) {
                            write(() -> service.apply(planned),
                                    "Updated " + row.bot().artifactId() + " to " + planned.toVersion() + ".");
                        } else {
                            status.setText("");
                        }
                    });
                } catch (IOException | RuntimeException e) {
                    Platform.runLater(() -> status.setText(e.getMessage()));
                }
            });
        });
    }

    private void unlink() {
        BotCallsService.Row row = table.getSelectionModel().getSelectedItem();
        if (row != null) write(() -> service.unlink(row.bot()), "Unlinked " + row.bot().artifactId() + ".");
    }

    /** Runs {@code change} off the FX thread, then says how it went on it. */
    private void write(Supplier<EditResult> change, String accepted) {
        status.setText("Working…");
        background.execute(() -> {
            EditResult result;
            try {
                result = change.get();
            } catch (RuntimeException e) {
                result = new EditResult.Refused(String.valueOf(e.getMessage()));
            }
            EditResult told = result;
            Platform.runLater(() -> done(told, accepted));
        });
    }

    /**
     * Says how a change went and reads the links again either way: the core writes the pom before it resolves it, so
     * a refusal at the resolve leaves the link changed on disk, and the rows must show it.
     */
    private void done(EditResult result, String accepted) {
        status.setText(result instanceof EditResult.Refused(String reason) ? reason : accepted);
        refresh();
        afterChanged.run();
    }

    /** The tab's questions as dialogs over its window. */
    private final class DialogAsks implements Asks {
        @Override
        public Optional<String[]> botToLink() {
            TextField coordinate = new TextField();
            coordinate.setPromptText("com.github.owner:Repo");
            TextField version = new TextField();
            version.setPromptText("1.0.0");
            GridPane grid = new GridPane();
            grid.setHgap(8);
            grid.setVgap(8);
            grid.addRow(0, new Label("Bot"), coordinate);
            grid.addRow(1, new Label("Version"), version);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.initOwner(node.getScene() == null ? null : node.getScene().getWindow());
            dialog.setTitle("Add a bot");
            dialog.setHeaderText("A bot this one calls: its GitHub coordinate and a released version"
                    + (service.devMode() ? ", or a -SNAPSHOT version of a bot in BotMaker's projects." : "."));
            dialog.getDialogPane().setContent(grid);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
            return dialog.showAndWait().filter(ButtonType.OK::equals)
                    .filter(ok -> !coordinate.getText().isBlank() && !version.getText().isBlank())
                    .map(ok -> new String[]{coordinate.getText(), version.getText()});
        }

        @Override
        public Optional<String> versionFor(BotCallsService.Row row) {
            TextInputDialog dialog = new TextInputDialog(row.version());
            dialog.initOwner(node.getScene() == null ? null : node.getScene().getWindow());
            dialog.setTitle("Update " + row.bot().artifactId());
            dialog.setHeaderText("The version of " + row.bot().artifactId() + " to call, now " + row.version() + ".");
            return dialog.showAndWait().filter(text -> !text.isBlank());
        }

        @Override
        public boolean confirms(ChainUpdate.Update update) {
            return UpdateBotDialog.ask(node.getScene() == null ? null : node.getScene().getWindow(), update);
        }
    }
}
