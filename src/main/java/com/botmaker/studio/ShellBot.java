// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio;

import com.botmaker.studio.project.BotProject;
import com.botmaker.studio.ui.app.OpenBots;
import com.botmaker.studio.ui.app.ProjectWindow;
import com.botmaker.studio.ui.app.UIManager;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * One bot open in the shell (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 4): its project, the window built
 * for it and that window's root, kept while another bot or Home is shown. The shell keeps one scene and swaps roots
 * ({@code StudioWindow.showOnShell}), so a switch back puts this root and its stylesheets back on it. Left, its other
 * windows (a plugin's, its Versions or Runs window) are hidden and shown again with it. FX thread only.
 */
final class ShellBot implements OpenBots.Bot {

    private final Path dir;
    private final String name;
    private final BotProject project;
    private final ProjectWindow window;
    private final Stage stage;
    private final String title;
    /** Its window's root, on the shell's one scene while shown, and the stylesheets it showed with. */
    private Parent root;
    private List<String> sheets = List.of();
    /** Its windows hidden while it is left, to show again. */
    private final ParkedWindows parked;
    private boolean closed;
    private boolean reloadWanted;

    ShellBot(Path dir, String name, BotProject project, ProjectWindow window, Stage stage, String title) {
        this.dir = dir.toAbsolutePath().normalize();
        this.name = name;
        this.project = project;
        this.window = window;
        this.stage = stage;
        this.title = title;
        this.parked = new ParkedWindows(stage);
    }

    /** Its window is on the shell now: its root and stylesheets are what a switch back shows again. */
    void onShell() {
        Scene shown = stage.getScene();
        this.root = shown.getRoot();
        this.sheets = List.copyOf(shown.getStylesheets());
    }

    BotProject project() {
        return project;
    }

    /** A reload it asked for while left (a rollback from the MCP): done when it is shown again, not over another bot. */
    void reloadWhenShown() {
        this.reloadWanted = true;
    }

    boolean reloadWanted() {
        return reloadWanted;
    }

    ProjectWindow window() {
        return window;
    }

    @Override
    public Path dir() {
        return dir;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void shown(boolean shown) {
        if (closed) return;
        project.shown(shown);
        Scene shell = stage.getScene();
        if (shown) {
            if (root != null && shell != null && shell.getRoot() != root) {
                shell.getStylesheets().setAll(sheets);
                shell.setRoot(root);
            }
            stage.setTitle(title);
            parked.back();
        } else {
            // A theme switched meanwhile changed the shell's sheets: keep what this window last showed with.
            if (shell != null && shell.getRoot() == root) sheets = List.copyOf(shell.getStylesheets());
            parked.leave();
        }
    }

    @Override
    public boolean waiting() {
        return window instanceof UIManager ui && ui.waiting();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        unparkAll();
        end(project::botRuns, project::keepRunning, window::dispose, project::close);
    }

    /**
     * Ends it to open it again (a reload, the other window of it), as a project ended before several bots: a run of it
     * is the core's to end with its last client.
     */
    void drop() {
        if (closed) return;
        closed = true;
        unparkAll();
        end(() -> false, () -> { }, window::dispose, project::close);
    }

    /** Its windows left hidden are forgotten with it: they stay hidden, and its plugins' close with its plugin set. */
    private void unparkAll() {
        parked.forget();
    }

    /**
     * How an open bot ends: a run of it going is kept (closing a bot's editor never stops a run), then its window is
     * disposed, then its project closed.
     */
    static void end(BooleanSupplier runs, Runnable keepRun, Runnable dispose, Runnable close) {
        try {
            if (runs.getAsBoolean()) keepRun.run();
            dispose.run();
        } finally {
            close.run();
        }
    }
}
