// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.edit.EditResult;
import com.botmaker.studio.services.BotCallsService;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Bots it calls tab of Plugins & Libraries (pick 1A): add links one through the core and lists its pin. */
class BotsItCallsTest extends FxHeadlessTest {

    private static final String POM = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.github.x</groupId>
              <artifactId>A</artifactId>
              <version>1.0.0-SNAPSHOT</version>
              <dependencies>%s</dependencies>
            </project>
            """;

    private final List<String> asked = new ArrayList<>();
    private Path project;

    @Override
    public void start(Stage stage) throws IOException {
        project = Files.createTempDirectory("bots-it-calls");
        Files.writeString(project.resolve("pom.xml"), POM.formatted(""));
        // Stands in for the core: writes the link into the pom, as CallLinks would once it found the bot.
        BotCallsService.Writes core = new BotCallsService.Writes() {
            @Override
            public EditResult link(String bot, String version) {
                asked.add("link " + bot + " " + version);
                CalledBot called = CalledBot.from(bot);
                try {
                    Files.writeString(project.resolve("pom.xml"), POM.formatted("<dependency><groupId>"
                            + called.groupId() + "</groupId><artifactId>" + called.artifactId() + "</artifactId><version>"
                            + version + "</version><type>bmk</type></dependency>"));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return new EditResult.Accepted(List.of());
            }

            @Override
            public EditResult unlink(String bot) {
                return new EditResult.Refused("not in this test");
            }

            @Override
            public EditResult apply(String bot, String version) {
                return new EditResult.Refused("not in this test");
            }
        };
        BotsItCallsTab.Asks asks = new BotsItCallsTab.Asks() {
            @Override
            public Optional<String[]> botToLink() {
                return Optional.of(new String[]{" com.github.x:Picker ", "1.2.0"});
            }

            @Override
            public Optional<String> versionFor(BotCallsService.Row row) {
                return Optional.empty();
            }
        };
        BotsItCallsTab tab = new BotsItCallsTab(new BotCallsService(project, () -> false, core), asks, () -> {},
                Runnable::run);
        stage.setScene(new Scene((Parent) tab.node(), 600, 400));
        stage.show();
    }

    @Test
    void addLinksAndShowsTheVersion() {
        clickOn("Add a bot…");
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals(List.of("link com.github.x:Picker 1.2.0"), asked, "trimmed, sent to the core");
        @SuppressWarnings("unchecked")
        TableView<BotCallsService.Row> table = lookup(".table-view").queryAs(TableView.class);
        assertEquals(1, table.getItems().size());
        BotCallsService.Row row = table.getItems().getFirst();
        assertEquals("Picker", row.bot().artifactId());
        assertEquals("1.2.0", row.version());
    }

    @Test
    void devModeShowsLocalFolder() {
        Path dir = Path.of("/home/me/BotMakerProjects/Picker");
        CalledBot picker = CalledBot.from("com.github.x:Picker");
        assertEquals("(local folder) " + dir,
                new BotCallsService.Row(picker, "1.3.0-SNAPSHOT", new CalledBots.Source.Folder(dir)).from());
        assertEquals("release", new BotCallsService.Row(picker, "1.2.0", new CalledBots.Source.RunCopy(dir)).from());
    }

    @Test
    void aBotNobodyLinksCanBeGivenNothing() throws IOException {
        Path caller = Files.createTempDirectory("caller");
        BotCallsService service = BotCallsService.inProcess(caller, () -> false);
        BotCallsService.Row row = new BotCallsService.Row(CalledBot.from("com.github.x:SignOut"), "1.0.0-SNAPSHOT",
                new CalledBots.Source.Folder(caller));

        assertEquals(List.of(), service.canBeGiven(row));
    }
}
