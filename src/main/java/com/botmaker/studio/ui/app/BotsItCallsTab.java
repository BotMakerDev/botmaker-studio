// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.edit.EditResult;
import com.botmaker.studio.services.BotCallsService;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * The <b>Bots it calls</b> tab of <b>Plugins &amp; Libraries</b> (spec {@code 2026-11-29-bot-contract-design.md} §9;
 * copies, {@code 2026-12-09-called-bot-copies-design.md}): each copy the pom links ({@code botmaker.call.<NAME>}, a
 * library-bot's dependency), by its name, its version, and where this PC finds it — a release, or in dev mode a
 * {@code -SNAPSHOT} bot's own folder. <i>Add a bot…</i> opens the {@link CallPicker}, whose Apply links and unlinks
 * copies; <i>Update…</i> moves one link's version, keeping its name; <i>Unlink</i> removes it; each goes to the core,
 * which writes the pom and reloads.
 */
public final class BotsItCallsTab {

    /** What the tab asks the user; a test answers it without a dialog. */
    public interface Asks {
        /** The copies the pom should link, as the picker left them ticked; empty when cancelled. */
        Optional<Set<CalledBot>> botsToCall();

        /** The version to update {@code row}'s bot to; empty when cancelled. */
        Optional<String> versionFor(BotCallsService.Row row);
    }

    private final BotCallsService service;
    private final Asks asks;
    private final Runnable afterChanged;
    private final Executor background;
    private final TableView<BotCallsService.Row> table = new TableView<>();
    private final Label status = new Label();
    /** What each row's bot can be given by a call, a line each, read with the rows. */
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
            List<String> lines = service.canBeGiven(row);
            takes.put(row, lines.isEmpty() ? "nothing" : String.join("\n", lines));
        }
        table.getItems().setAll(rows);
    }

    private VBox build() {
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("This bot calls no other bot. Add one to call it from the bot's code."));
        TableColumn<BotCallsService.Row, String> name = new TableColumn<>("Name in code");
        name.setCellValueFactory(c -> new SimpleStringProperty("Bots." + c.getValue().name()));
        TableColumn<BotCallsService.Row, String> bot = new TableColumn<>("Bot");
        bot.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().bot().artifactId()));
        TableColumn<BotCallsService.Row, String> version = new TableColumn<>("Version");
        version.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().version()));
        TableColumn<BotCallsService.Row, String> from = new TableColumn<>("From");
        from.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().from()));
        TableColumn<BotCallsService.Row, String> taken = new TableColumn<>("Can be given");
        taken.setCellValueFactory(c -> new SimpleStringProperty(takes.getOrDefault(c.getValue(), "")));
        table.getColumns().setAll(List.of(name, bot, version, from, taken));
        table.setRowFactory(t -> {
            TableRow<BotCallsService.Row> row = new TableRow<>();
            row.itemProperty().addListener((o, was, now) ->
                    row.setTooltip(now == null ? null : new Tooltip(now.bot().toString())));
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
        Label hint = new Label("A bot this one calls runs on its own starting values, but for what a call sets:"
                + " Bots.X.builder().setter(value).run(), one setter per parameter it can be given."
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
        asks.botsToCall().ifPresent(ticked -> {
            Set<CalledBot> linked = service.linked();
            long adding = ticked.stream().filter(bot -> !linked.contains(bot)).count();
            long removing = linked.stream().filter(bot -> !ticked.contains(bot)).count();
            if (adding == 0 && removing == 0) return;
            write(() -> service.apply(ticked), words(adding, removing));
        });
    }

    /** {@code Linked 2 and unlinked 1.} */
    private static String words(long adding, long removing) {
        String linked = adding == 0 ? "" : "linked " + adding;
        String unlinked = removing == 0 ? "" : "unlinked " + removing;
        String both = linked.isEmpty() || unlinked.isEmpty() ? linked + unlinked : linked + " and " + unlinked;
        return Character.toUpperCase(both.charAt(0)) + both.substring(1) + ".";
    }

    private void update() {
        BotCallsService.Row row = table.getSelectionModel().getSelectedItem();
        if (row == null) return;
        asks.versionFor(row).ifPresent(version -> write(() -> service.update(row, version.strip()),
                "Updated " + row.bot().artifactId() + " to " + version.strip() + "."));
    }

    private void unlink() {
        BotCallsService.Row row = table.getSelectionModel().getSelectedItem();
        if (row != null) write(() -> service.unlink(row), "Unlinked " + row.name() + ".");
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
        public Optional<Set<CalledBot>> botsToCall() {
            CallPicker picker = new CallPicker(service, CallPicker.Prefs.ofThisPc(), background);
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.initOwner(node.getScene() == null ? null : node.getScene().getWindow());
            dialog.setTitle("Bots it calls");
            dialog.setHeaderText("Tick each copy this bot calls: a bot's folder on this PC (dev"
                    + (service.devMode() ? ")" : ", in Dev mode only)") + " or a published release.");
            dialog.setResizable(true);
            dialog.getDialogPane().setContent(picker.node());
            ButtonType apply = new ButtonType("Apply", ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, apply);
            return dialog.showAndWait().filter(apply::equals).map(ok -> picker.ticked());
        }

        @Override
        public Optional<String> versionFor(BotCallsService.Row row) {
            TextInputDialog dialog = new TextInputDialog(row.version());
            dialog.initOwner(node.getScene() == null ? null : node.getScene().getWindow());
            dialog.setTitle("Update " + row.bot().artifactId());
            dialog.setHeaderText("The version of " + row.bot().artifactId() + " to call, now " + row.version() + ".");
            return dialog.showAndWait().filter(text -> !text.isBlank());
        }
    }
}
