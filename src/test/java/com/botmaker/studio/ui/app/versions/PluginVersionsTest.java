// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.versions;

import com.botmaker.core.project.ProjectKind;
import com.botmaker.core.project.vcs.ProjectVcs;
import com.botmaker.core.project.vcs.VersionOrigin;
import com.botmaker.studio.ui.app.pluginproject.PluginVersions;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Versions window on a plugin project (plan {@code 2026-12-19-plugin-project.md} phase 9): no editor, the
 * repository's git read from its files, and a Publish sheet that names no system a plugin runs on.
 */
class PluginVersionsTest extends FxHeadlessTest {

    private Path repo;
    private VersionsPane pane;

    @Override
    public void start(Stage stage) {
        try {
            repo = Files.createTempDirectory("plugin-versions").resolve("greeter-repo");
            Files.createDirectories(repo);
            Files.writeString(repo.resolve("pom.xml"), pom("greeter-parent", "pom",
                    "<modules><module>greeter</module><module>greeter-plugin</module></modules>"));
            Path library = Files.createDirectories(repo.resolve("greeter/src/main/java/example"));
            Files.writeString(repo.resolve("greeter/pom.xml"), pom("greeter", "jar", ""));
            Files.writeString(library.resolve("Greeter.java"), "package example;\npublic class Greeter {}\n");
            Files.createDirectories(repo.resolve("greeter-plugin"));
            Files.writeString(repo.resolve("greeter-plugin/pom.xml"), pom("greeter-plugin", "jar",
                    "<properties><botmaker.plugin>example.GreeterPlugin</botmaker.plugin></properties>"));
            new ProjectVcs(repo).init();
            pane = new VersionsPane(stage, PluginVersions.context(repo), null, null);
            pane.display(VersionsView.SIMPLE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        stage.setScene(new Scene((Parent) pane.node(), 900, 400));
        stage.show();
    }

    private static String pom(String artifactId, String packaging, String more) {
        return "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
                + "<groupId>com.example</groupId><artifactId>" + artifactId + "</artifactId><version>1.0.0</version>"
                + "<packaging>" + packaging + "</packaging>" + more + "</project>";
    }

    @Test
    void aLibraryChangeIsSavedAndListed() throws Exception {
        assertEquals(ProjectKind.PLUGIN, ProjectKind.of(repo));
        Files.writeString(repo.resolve("greeter/src/main/java/example/Greeter.java"),
                "package example;\npublic class Greeter { public String hello() { return \"hi\"; } }\n");
        interact(pane::refresh);
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS,
                () -> !pane.rows().isEmpty() && pane.rows().getFirst() instanceof Timeline.Unsaved);

        interact(() -> pane.saveAs("Hello"));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS,
                () -> !pane.rows().isEmpty() && pane.rows().getFirst() instanceof Timeline.Version);
        List<Timeline.Row> rows = pane.rows();
        Timeline.Version saved = assertInstanceOf(Timeline.Version.class, rows.getFirst());
        assertEquals("Hello", saved.commit().title());
        assertEquals(VersionOrigin.SAVE, saved.commit().origin());
    }

    /** A plugin's Publish names no system it runs on: the catalog's systems are a bot's. */
    @Test
    void aPluginsPublishNamesNoSystem() {
        interact(pane::openPublish);
        assertTrue(pane.publishing());
        // A build with no GitHub OAuth client id shows the sheet's notice in place of its form: read what it decided.
        assertTrue(pane.sheet().plugin(), "the folder publishes as a plugin");
        assertFalse(lookup(n -> n instanceof Labeled l && "Runs on:".equals(l.getText())).tryQuery().isPresent());
    }
}
