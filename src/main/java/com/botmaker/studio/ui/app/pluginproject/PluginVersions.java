// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.core.events.EventBus;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.shared.github.GitHubAuth;
import com.botmaker.shared.github.GitHubClient;
import com.botmaker.studio.core.EditorState;
import com.botmaker.studio.project.StudioContext;
import com.botmaker.studio.ui.app.versions.VersionsPane;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.scene.Parent;
import javafx.stage.Stage;

import java.nio.file.Path;

/**
 * The Versions window of a plugin project (plan {@code 2026-12-19-plugin-project.md} phase 9): Studio's own
 * {@link VersionsPane} over the repository's git (a submodule's too, phase 2), and its Publish, which publishes the
 * folder as a plugin ({@code PublishRequest.kind}). A plugin has no editor: the pane's context holds no open file, and
 * a version restored is read again by the plugin window, which watches the files.
 */
public final class PluginVersions {

    private final Stage stage = new Stage();
    private final VersionsPane pane;

    PluginVersions(Path repository) {
        pane = new VersionsPane(stage, context(repository), new GitHubAuth(), new GitHubClient());
        stage.setTitle(repository.getFileName() + " — Versions");
        stage.setScene(ThemedWindows.scene((Parent) pane.node(), 1000, 700));
        stage.focusedProperty().addListener((o, was, now) -> {
            if (now) pane.refresh();
        });
    }

    /** A project context with nothing open: the folder, an empty editor, a bus nobody else hears. */
    public static StudioContext context(Path repository) {
        return new StudioContext(ProjectConfig.forDirectory(repository), new EditorState(), new EventBus(false), null,
                null, null, null, null, null, null);
    }

    VersionsPane pane() {
        return pane;
    }

    void show() {
        stage.show();
        stage.toFront();
        pane.refresh();
    }

    void close() {
        stage.hide();
    }
}
