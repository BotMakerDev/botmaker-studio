// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.ai.AiTool;
import com.botmaker.core.assist.McpEndpoint;
import com.botmaker.core.server.CoreLauncher;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.studio.ui.app.terminal.TerminalView;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The Assistant of a plugin project (plan {@code 2026-12-19-plugin-project.md} phase 9): an AI command-line tool in a
 * terminal, run in the plugin's folder against the core's MCP, as {@link AiTool.Work#PLUGIN}. It keeps its own file
 * edits (the library is the author's ordinary Java, the user's call) and is told of {@code plugin_engine}, which writes
 * the glue; Studio registers no tool of its own for it, so the bot tools the core serves refuse a plugin by name.
 */
final class PluginAssistant {

    private static final String SHELL = System.getenv("SHELL");

    private final Path repository;
    /** Where the core's MCP is reached, from the plugin window's own tie; empty while it has none. */
    private final Supplier<Optional<CoreLauncher.Address>> core;
    private final Stage stage = new Stage();
    private final ComboBox<AiTool> tool = new ComboBox<>();
    private final Button open = new Button("Open");
    private final CheckBox allowShell = new CheckBox("Allow shell commands");
    private final Label status = new Label();
    private final TabPane sessions = new TabPane();
    private final Map<AiTool, Optional<Path>> found = new EnumMap<>(AiTool.class);
    private final BorderPane root = new BorderPane();
    private StackPane placeholder;
    /** This window's private directory for the tools' config files, which hold the token; made on first use. */
    private Path configDir;

    PluginAssistant(Path repository, Supplier<Optional<CoreLauncher.Address>> core) {
        this.repository = repository;
        this.core = core;
        build();
        findTools();
    }

    /** How {@code chosen} at {@code executable} starts on a plugin: its own edits kept, the shell as asked. */
    static AiTool.Launch launch(AiTool chosen, Path executable, CoreLauncher.Address at, Path configDir,
                                boolean allowShell) throws IOException {
        return chosen.launch(executable, new AiTool.Connection.Http(McpEndpoint.url(at.port()), at.token(), configDir),
                allowShell, AiTool.Work.PLUGIN);
    }

    void show() {
        stage.show();
        stage.toFront();
    }

    /** Ends every session and deletes the config files. */
    void close() {
        for (Tab tab : List.copyOf(sessions.getTabs())) {
            if (tab.getUserData() instanceof TerminalView view) view.dispose();
        }
        sessions.getTabs().clear();
        stage.hide();
        deleteConfigDir();
    }

    private void build() {
        tool.getItems().setAll(AiTool.offered());
        tool.setValue(AiTool.CLAUDE_CODE);
        tool.setOnAction(e -> updateOpen());
        open.setOnAction(e -> openTool());
        allowShell.setOnAction(e -> updateOpen());
        allowShell.setTooltip(new Tooltip("Lets the tool run commands in the plugin's folder (a build, git)."));
        status.getStyleClass().add(StyleClasses.DIALOG_HINT);
        HBox bar = new HBox(8, new Label("AI tool"), tool, open, allowShell, status);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8));
        sessions.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        Label empty = new Label("Pick an AI tool and press Open. It runs in " + repository.getFileName() + ", edits the "
                + "library as ordinary Java, and writes the plugin's glue with BotMaker's plugin_engine tool.");
        empty.setWrapText(true);
        empty.getStyleClass().add(StyleClasses.DIALOG_HINT);
        placeholder = new StackPane(empty);
        placeholder.setPadding(new Insets(16));
        sessions.getTabs().addListener((ListChangeListener<Tab>) c ->
                root.setCenter(sessions.getTabs().isEmpty() ? placeholder : sessions));
        root.setTop(bar);
        root.setCenter(placeholder);
        stage.setTitle(repository.getFileName() + " — Assistant");
        stage.setScene(ThemedWindows.scene(root, 900, 600));
        // Its close box only hides it: a long session is kept for Assistant… to show again, and ends with the plugin
        // window (close()).
        updateOpen();
    }

    private void updateOpen() {
        AiTool chosen = tool.getValue();
        Optional<Path> where = chosen == null ? null : found.get(chosen);
        open.setDisable(where == null || where.isEmpty());
        if (chosen == null || where == null) return;
        status.setText(where.isEmpty() ? chosen.displayName() + " is not installed. Install: " + chosen.installHint()
                : chosen.guard(allowShell.isSelected(), AiTool.Work.PLUGIN));
    }

    /** Looks each tool up off the FX thread: {@code PATH} first, then the login shell's. */
    private void findTools() {
        status.setText("Looking for AI tools…");
        Thread.ofVirtual().name("plugin-assistant-find").start(() -> {
            Path home = Path.of(System.getProperty("user.home"));
            Map<AiTool, Optional<Path>> answers = new EnumMap<>(AiTool.class);
            for (AiTool candidate : AiTool.offered()) {
                Optional<Path> where = candidate.locate(System.getenv("PATH"), home);
                answers.put(candidate, where.isPresent() ? where : candidate.locateByLoginShell(SHELL));
            }
            Platform.runLater(() -> {
                found.putAll(answers);
                updateOpen();
            });
        });
    }

    private void openTool() {
        AiTool chosen = tool.getValue();
        Optional<Path> where = chosen == null ? Optional.empty() : found.getOrDefault(chosen, Optional.empty());
        if (where.isEmpty()) return;
        Optional<CoreLauncher.Address> at = core.get();
        if (at.isEmpty()) {
            status.setText("BotMaker's core is not reached yet; try again in a moment.");
            return;
        }
        boolean shell = allowShell.isSelected();
        AiTool.Launch launch;
        try {
            launch = launch(chosen, where.get(), at.get(), configDir(), shell);
        } catch (IOException | RuntimeException e) {
            status.setText("Could not prepare " + chosen.displayName() + ": " + e.getMessage());
            return;
        }
        long same = sessions.getTabs().stream().filter(t -> t.getText().startsWith(chosen.displayName())).count();
        String title = chosen.displayName() + (same == 0 ? "" : " " + (same + 1));
        Tab tab = new Tab(title);
        TerminalView view = new TerminalView(new TerminalView.Launch(
                AiTool.viaLoginShell(SHELL, launch.command()), repository, launch.env()),
                code -> Platform.runLater(() -> tab.setText(title + " (exited)")));
        tab.setContent(view.node());
        tab.setUserData(view);
        tab.setOnClosed(e -> view.dispose());
        sessions.getTabs().add(tab);
        sessions.getSelectionModel().select(tab);
        status.setText("Connected to BotMaker's core · " + chosen.guard(shell, AiTool.Work.PLUGIN));
        view.focus();
    }

    private Path configDir() throws IOException {
        if (configDir == null) {
            try {
                configDir = Files.createTempDirectory("botmaker-ai-",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            } catch (UnsupportedOperationException e) {
                configDir = Files.createTempDirectory("botmaker-ai-");
            }
        }
        return configDir;
    }

    private void deleteConfigDir() {
        if (configDir == null) return;
        try (Stream<Path> walk = Files.walk(configDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // Best effort: what is left is readable by the user only.
                }
            });
        } catch (IOException ignored) {
            // As above.
        }
        configDir = null;
    }
}
