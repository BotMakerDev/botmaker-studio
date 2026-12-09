// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.cli.catalog.Catalog;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.LinkNames;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.project.ProjectInfo;
import com.botmaker.core.sharing.CatalogIndex;
import com.botmaker.core.sharing.GalleryEntry;
import com.botmaker.core.sharing.PublisherRank;
import com.botmaker.studio.services.BotCallsService;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Bots it calls tab of Plugins &amp; Libraries and its picker (spec {@code 2026-12-09-called-bot-copies-design.md}
 * § The dialog): this PC's dev copy and the catalog's releases of a bot on one row, ticked copies linked on Apply.
 */
class BotsItCallsTest extends FxHeadlessTest {

    private static final String POM = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.github.x</groupId>
              <artifactId>%s</artifactId>
              <version>%s</version>
              <properties>%s</properties>
            </project>
            """;

    private static final CalledBot DEV = CalledBot.from("com.github.x:Picker:0.3.0-SNAPSHOT");
    private static final CalledBot RELEASE = CalledBot.from("com.github.x:Picker:v0.1.0");

    /** The pom's call links, as the fake core keeps them. */
    private final Map<String, String> links = new LinkedHashMap<>();
    private final List<String> asked = new ArrayList<>();
    private Path project;
    private Path pickerDir;
    private Optional<CatalogIndex> catalog;
    private BotCallsService service;
    private final InMemoryPrefs prefs = new InMemoryPrefs();
    private CallPicker picker;
    private BotsItCallsTab tab;
    private StackPane pickerHolder;

    @Override
    public void start(Stage stage) throws IOException {
        Path root = Files.createTempDirectory("bots-it-calls");
        project = Files.createDirectories(root.resolve("A"));
        pickerDir = Files.createDirectories(root.resolve("Picker"));
        Files.writeString(pickerDir.resolve("pom.xml"), POM.formatted("Picker", "0.3.0-SNAPSHOT", ""));
        writePom();
        catalog = Optional.of(new CatalogIndex(List.of(), List.of(entry("Picker", "v0.1.0"))));
        BotCallsService.Sources sources = new BotCallsService.Sources() {
            @Override
            public List<ProjectInfo> projects() {
                return List.of(new ProjectInfo("A", project, LocalDateTime.now()),
                        new ProjectInfo("Picker", pickerDir, LocalDateTime.now()));
            }

            @Override
            public Optional<CatalogIndex> catalog() {
                return catalog;
            }
        };
        service = new BotCallsService(project, () -> true, new FakeCore(), sources);
        BotsItCallsTab.Asks asks = new BotsItCallsTab.Asks() {
            @Override
            public Optional<Set<CalledBot>> botsToCall() {
                return Optional.of(picker.ticked());
            }

            @Override
            public Optional<String> versionFor(BotCallsService.Row row) {
                return Optional.empty();
            }
        };
        tab = new BotsItCallsTab(service, asks, () -> {}, Runnable::run);
        pickerHolder = new StackPane();
        VBox scene = new VBox(tab.node(), pickerHolder); // one above the other: the picker must not cover the tab's buttons
        stage.setScene(new Scene(scene, 900, 900));
        stage.show();
    }

    @Test
    void pickerListsDevAndRelease() {
        openPicker();

        assertEquals(1, lookup(".call-picker-bot").queryAll().size(), "one row for the coordinate");
        assertEquals("dev · v0.1.0", text(".call-picker-summary"));
        clickOn("Picker");
        WaitForAsyncUtils.waitForFxEvents();

        List<String> copies = lookup(".call-picker-copy").queryAll().stream()
                .map(node -> ((CheckBox) node.lookup(".check-box")).getUserData().toString()).toList();
        assertEquals(List.of(DEV.toString(), RELEASE.toString()), copies);
    }

    @Test
    void tickTwoCopiesApply() throws IOException {
        openPicker();
        clickOn("Picker");
        WaitForAsyncUtils.waitForFxEvents();
        for (int i = 0; i < 2; i++) { // a tick lays the list out again: find the next box afresh
            clickOn((Node) lookup(".call-picker-copy .check-box")
                    .match(box -> !((CheckBox) box).isSelected()).query());
            WaitForAsyncUtils.waitForFxEvents();
        }
        assertEquals(Set.of(DEV, RELEASE), picker.ticked());

        clickOn("Add a bot…");
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals(List.of("PICKER", "PICKER_V0_1_0"), tableNames());
        assertTrue(Files.readString(project.resolve("pom.xml"))
                .contains("<botmaker.call.PICKER_V0_1_0>" + RELEASE + "</botmaker.call.PICKER_V0_1_0>"));
    }

    @Test
    void untickUnlinks() throws IOException {
        links.put("PICKER", DEV.toString());
        writePom();
        interact(tab::refresh);
        openPicker();
        assertEquals("1 linked", text(".call-picker-badge"));

        clickOn((Node) lookup(".call-picker-copy .check-box").query());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(Set.of(), picker.ticked());
        clickOn("Add a bot…");
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals(List.of(), tableNames());
        assertFalse(Files.readString(project.resolve("pom.xml")).contains("botmaker.call."));
    }

    @Test
    void selfGreyed() {
        openPicker();

        Node self = lookup(".call-picker-self").query();
        assertTrue(self.isDisabled());
        assertTrue(((Label) self.lookup(".call-picker-note")).getText().contains("can't call itself"));
    }

    @Test
    void detailsToggleKept() {
        openPicker();
        assertTrue(lookup("#call-picker-details").query().isVisible());

        clickOn("◂ Details");
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(lookup("#call-picker-details").query().isVisible());
        assertFalse(prefs.details());

        openPicker();
        assertFalse(lookup("#call-picker-details").query().isVisible(), "closed again when reopened");
        assertEquals("Details ▸", lookup(".call-picker-details-toggle").queryAs(Button.class).getText());
    }

    @Test
    void offlineSaysSo() {
        catalog = Optional.empty();
        openPicker();

        assertEquals("The catalog was not reached: published bots are not listed.", text("#call-picker-status"));
        assertEquals("dev", text(".call-picker-summary"), "the dev copy still lists");
    }

    @Test
    void refusedApplyPutsBackWhatItChanged() throws IOException {
        links.put("PICKER", DEV.toString());
        writePom();
        CalledBot refused = CalledBot.from("com.github.x:Refused:1.0.0");

        EditResult result = service.apply(new LinkedHashSet<>(List.of(RELEASE, refused)));

        assertInstanceOf(EditResult.Refused.class, result);
        assertEquals(Map.of("PICKER", DEV.toString()), links, "the release linked first is unlinked again");
    }

    @Test
    void aRefusalAfterThePomWasWrittenIsPutBackToo() {
        links.put("PICKER", DEV.toString());
        writePom();
        CalledBot broken = CalledBot.from("com.github.x:Broken:1.0.0");

        EditResult result = service.apply(new LinkedHashSet<>(List.of(DEV, RELEASE, broken)));

        assertInstanceOf(EditResult.Refused.class, result);
        assertEquals(Map.of("PICKER", DEV.toString()), links, "Broken's own link, written before the refusal, goes too");
    }

    @Test
    void unlinksBeforeLinks() {
        links.put("PICKER", DEV.toString());
        writePom();

        service.apply(Set.of(RELEASE));

        assertEquals(List.of("unlink PICKER", "link " + RELEASE), asked, "a library-bot swaps its one version so");
        assertEquals(Map.of("PICKER", RELEASE.toString()), links);
    }

    private void openPicker() {
        interact(() -> {
            picker = new CallPicker(service, prefs, Runnable::run);
            pickerHolder.getChildren().setAll(picker.node());
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private String text(String query) {
        return lookup(query).queryAs(Label.class).getText();
    }

    private List<String> tableNames() {
        @SuppressWarnings("unchecked")
        TableView<BotCallsService.Row> table = lookup(".table-view").queryAs(TableView.class);
        return table.getItems().stream().map(BotCallsService.Row::name).toList();
    }

    private void writePom() {
        String properties = links.entrySet().stream()
                .map(link -> "<botmaker.call." + link.getKey() + ">" + link.getValue()
                        + "</botmaker.call." + link.getKey() + ">")
                .collect(Collectors.joining());
        try {
            Files.writeString(project.resolve("pom.xml"), POM.formatted("A", "1.0.0-SNAPSHOT", properties));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static GalleryEntry entry(String repo, String tag) {
        Catalog.Bot.Release release = new Catalog.Bot.Release(tag, "abc1234", List.of(), "", "2026-12-01T10:00:00Z",
                null, List.of(), null);
        return new GalleryEntry(repo, "x", repo, "Picks things.", List.of(), "", tag, PublisherRank.COMMUNITY, 0,
                List.of(), PublisherRank.COMMUNITY, List.of(release));
    }

    /** Stands in for the core: names a link as {@code CallLinks} would and writes it into the pom. */
    private final class FakeCore implements BotCallsService.Writes {
        @Override
        public EditResult link(CalledBot bot, String name) {
            asked.add("link " + bot);
            if (bot.artifactId().equals("Refused")) return new EditResult.Refused("Refused is no bot copy.");
            String named = name.isBlank() ? LinkNames.next(bot, CalledBots.links(project)) : name;
            links.put(named, bot.toString());
            writePom();
            // As OpenProject: the pom is written, then the reload refuses.
            if (bot.artifactId().equals("Broken")) return new EditResult.Refused("Broken does not resolve.");
            return new EditResult.Accepted(List.of());
        }

        @Override
        public EditResult unlink(String name) {
            asked.add("unlink " + name);
            if (links.remove(name) == null) return new EditResult.Refused(name + " is no link of this bot.");
            writePom();
            return new EditResult.Accepted(List.of());
        }

        @Override
        public EditResult apply(String name, String version) {
            return new EditResult.Refused("not in this test");
        }
    }

    private static final class InMemoryPrefs implements CallPicker.Prefs {
        private boolean details = true;

        @Override
        public boolean details() {
            return details;
        }

        @Override
        public void details(boolean shown) {
            details = shown;
        }
    }
}
