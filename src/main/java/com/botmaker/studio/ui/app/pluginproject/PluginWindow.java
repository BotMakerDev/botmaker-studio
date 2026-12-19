// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.core.config.AppVersion;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.project.ProjectKind;
import com.botmaker.core.server.CoreClient;
import com.botmaker.core.server.CoreLauncher;
import com.botmaker.core.server.CoreLink;
import com.botmaker.studio.services.CoreEdits;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A plugin project's window (plan {@code 2026-12-19-plugin-project.md} phase 5): what the core reads of the plugin, by
 * type, told again after each read. Phase 6 gives each type its tabs and edits; until then it only shows.
 *
 * <p>It holds a channel of its own to the core, which looks at the plugin ({@code Request.PluginLook}) and ends with
 * the window; the plugin stays open in the core until {@code close_project}.
 */
public final class PluginWindow {

    /** The open windows, by repository: opening one again brings it to the front. FX thread only. */
    private static final Map<Path, PluginWindow> OPEN = new ConcurrentHashMap<>();

    private final Path repository;
    private final Stage stage = new Stage();
    private final Label state = new Label("Reading the plugin…");
    private final Label counts = new Label();
    private final ListView<PluginView.TypeView> types = new ListView<>();
    private final VBox page = new VBox(8);
    private volatile CoreLink link;
    private volatile boolean closed;

    private PluginWindow(Path repository) {
        this.repository = repository;
    }

    /** The window of the plugin repository {@code repository}, opened or brought to the front. On the FX thread. */
    public static void show(Path repository) {
        Path given = repository.toAbsolutePath().normalize();
        // The core tells its views by the repository, given its -plugin module too.
        Path at = ProjectKind.pluginRepository(given).orElse(given);
        PluginWindow open = OPEN.get(at);
        if (open != null) {
            open.stage.toFront();
            return;
        }
        PluginWindow window = new PluginWindow(at);
        window.build();
        window.stage.show();
        OPEN.put(at, window);
        window.look();
    }

    private void build() {
        Label name = new Label(repository.getFileName() + "");
        name.getStyleClass().add("runner-title");
        Label where = new Label(repository.toString());
        where.getStyleClass().add("dialog-hint");
        state.setWrapText(true);
        state.getStyleClass().add("dialog-status");
        counts.getStyleClass().add("dialog-hint");
        counts.setWrapText(true);
        VBox head = new VBox(4, name, where, state, counts);
        head.setPadding(new Insets(12, 12, 8, 12));

        types.setCellFactory(list -> new TypeCell());
        types.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> showType(now));
        types.setPrefWidth(280);
        page.setPadding(new Insets(12));
        ScrollPane pageScroll = new ScrollPane(page);
        pageScroll.setFitToWidth(true);
        SplitPane split = new SplitPane(types, pageScroll);
        split.setDividerPositions(0.32);

        BorderPane root = new BorderPane(split);
        root.setTop(head);
        stage.setTitle(repository.getFileName() + " — plugin");
        stage.setScene(ThemedWindows.scene(root, 960, 640));
        stage.setOnHidden(e -> close());
    }

    /** Ties to the core off the FX thread and looks at the plugin; a new core is looked at again. */
    private void look() {
        Thread.ofVirtual().name("plugin-window").start(() -> {
            try {
                CoreLink tied = CoreLink.connect(CoreEdits.coreDir(), AppVersion.label(), CoreLauncher.process(),
                        this::told, call -> { }, new CoreLink.Listener() {
                            @Override
                            public void stopped() {
                                say("BotMaker's core stopped; starting it again…", false);
                            }

                            @Override
                            public void restarted() {
                                // The rejoin looks again; its view says the rest.
                            }

                            @Override
                            public void lost(IOException why) {
                                say("Lost BotMaker's core: " + why.getMessage() + ". Reopen the window to try again.",
                                        true);
                            }
                        });
                tied.rejoin(this::lookOn);
                if (closed) {
                    tied.close();
                    return;
                }
                link = tied;
                // A close between the check above and the line before found no link to close.
                if (closed) {
                    link = null;
                    tied.close();
                    return;
                }
                lookOn(tied.client());
            } catch (IOException e) {
                say("Could not reach BotMaker's core: " + e.getMessage(), true);
            }
        });
    }

    private void lookOn(CoreClient client) throws IOException {
        if (client.pluginLook(repository) instanceof EditResult.Refused refused) {
            say(refused.reason(), true);
        }
    }

    /** A core event, on the channel's thread: only this plugin's views are drawn. */
    private void told(CoreEvent event) {
        if (event instanceof CoreEvent.PluginViewed viewed && viewed.plugin().equals(repository.toString())) {
            Platform.runLater(() -> draw(viewed));
        }
    }

    private void draw(CoreEvent.PluginViewed viewed) {
        if (closed) return;
        PluginView view = viewed.view();
        if (!view.failure().isEmpty()) {
            setState("Doesn't build: " + view.failure(), true);
        } else if (!view.noLibrary().isEmpty()) {
            setState(view.noLibrary(), false);
        } else {
            int gaps = view.counts().values().stream().mapToInt(Integer::intValue).sum();
            setState(gaps == 0 ? "No gaps: the plugin covers its library." : gaps + (gaps == 1 ? " gap" : " gaps")
                    + " to close.", gaps > 0);
        }
        String byKind = view.counts().entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey().displayName() + " " + e.getValue()).collect(Collectors.joining(" · "));
        String said = String.join(" ", viewed.said());
        counts.setText(String.join("  —  ", Stream.of(byKind,
                view.readOnly().isEmpty() ? "" : view.readOnly().size() + " read-only steps (values, windows, toolbar)",
                view.stale().isEmpty() ? "" : view.stale().size() + " stale dismissals", said)
                .filter(s -> !s.isEmpty()).toList()));
        String picked = types.getSelectionModel().getSelectedItem() == null ? null
                : types.getSelectionModel().getSelectedItem().name();
        types.getItems().setAll(view.types());
        view.types().stream().filter(t -> t.name().equals(picked)).findFirst()
                .ifPresentOrElse(t -> types.getSelectionModel().select(t), () -> {
                    if (!view.types().isEmpty()) types.getSelectionModel().selectFirst();
                    else showType(null);
                });
    }

    /** The page of {@code type}: its gaps, then what the plugin already says of it. */
    private void showType(PluginView.TypeView type) {
        page.getChildren().clear();
        if (type == null) return;
        Label name = new Label(type.name());
        name.getStyleClass().add("dialog-heading");
        name.setWrapText(true);
        page.getChildren().add(name);
        page.getChildren().add(section("Gaps"));
        if (type.gaps().isEmpty()) page.getChildren().add(hint("None."));
        for (Gap gap : type.gaps()) {
            Label row = new Label(gap.kind().displayName() + (gap.member().isType() ? "" : " — "
                    + gap.member().name()) + ": " + gap.why());
            row.setWrapText(true);
            page.getChildren().add(row);
        }
        page.getChildren().add(section("What the plugin says"));
        page.getChildren().add(hint(type.shapes().size() + " written as · " + type.facts().size() + " call facts · "
                + type.palette().size() + " palette steps · " + type.refs().size() + " refs"));
    }

    private static Label section(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-subheading");
        return label;
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-hint");
        label.setWrapText(true);
        return label;
    }

    private void say(String text, boolean bad) {
        Platform.runLater(() -> setState(text, bad));
    }

    private void setState(String text, boolean bad) {
        state.setText(text);
        state.getStyleClass().removeAll("dialog-status--ok", "dialog-status--error");
        state.getStyleClass().add(bad ? "dialog-status--error" : "dialog-status--ok");
    }

    private void close() {
        closed = true;
        OPEN.remove(repository, this);
        CoreLink tied = link;
        link = null;
        if (tied != null) tied.close();
    }

    /** A type in the list: a dot, red with a gap and green without, its simple name and its gap count. */
    private static final class TypeCell extends ListCell<PluginView.TypeView> {
        @Override
        protected void updateItem(PluginView.TypeView type, boolean empty) {
            super.updateItem(type, empty);
            getStyleClass().removeAll("dialog-status--ok", "dialog-status--error");
            if (empty || type == null) {
                setText(null);
                return;
            }
            String simple = type.name().substring(type.name().lastIndexOf('.') + 1);
            setText("● " + simple + (type.gaps().isEmpty() ? "" : "  (" + type.gaps().size() + ")"));
            getStyleClass().add(type.gaps().isEmpty() ? "dialog-status--ok" : "dialog-status--error");
        }
    }
}
