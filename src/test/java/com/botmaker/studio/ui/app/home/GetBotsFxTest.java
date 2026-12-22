// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.cli.catalog.Catalog;
import com.botmaker.core.sharing.CatalogClient;
import com.botmaker.core.sharing.GalleryEntry;
import com.botmaker.core.sharing.HiddenBots;
import com.botmaker.core.sharing.PublisherRank;
import com.botmaker.core.sharing.ShowCommunity;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Get more bots' Get and Edit in Studio (2026-10-25): a bot nobody reviewed is agreed to first; both go to the loading
 * page, which downloads or clones it; a bot with no {@code .bmk} offers only Edit; one in My bots says so.
 */
class GetBotsFxTest extends FxHeadlessTest {

    private static final GalleryEntry TAVERN = ready(GetBotsTest.bot("Tavern", "someone", PublisherRank.COMMUNITY,
            "Plays the tavern"));
    private static final GalleryEntry FIRESTONE = ready(GetBotsTest.bot("Firestone", "LiQiyeDev",
            PublisherRank.ADMIN, "Idle game farming"));
    private static final GalleryEntry MINER = GetBotsTest.bot("Miner", "vetted", PublisherRank.TRUSTED, "Mines ore");

    /** {@code entry} with its listed tag pinned with a {@code .bmk}, its downloads and its date known. */
    private static GalleryEntry ready(GalleryEntry entry) {
        return new GalleryEntry(entry.name(), entry.owner(), entry.repo(), entry.description(), entry.tags(), "",
                entry.tag(), entry.rank(), 0, List.of(), PublisherRank.ADMIN,
                List.of(new Catalog.Bot.Release(entry.tag(), "abc1234", List.of(), "ab".repeat(32),
                        "2026-12-01T10:00:00Z", 60, List.of())));
    }

    /** What happened, in order: "asked <name>", "run <name>", "edit <name>". */
    private final List<String> events = new CopyOnWriteArrayList<>();
    private volatile boolean agree;
    private GetBots getBots;

    @Override
    public void start(Stage stage) {
        getBots = new GetBots(entry -> {
            events.add("asked " + entry.name());
            return agree;
        }, new GetBots.Got() {
            @Override
            public void run(GalleryEntry entry) {
                events.add("run " + entry.name());
            }

            @Override
            public void edit(GalleryEntry entry) {
                events.add("edit " + entry.name());
            }
        }, new ShowCommunity(true), new HiddenBots(Set.of()));
        stage.setScene(new Scene(new StackPane(getBots.node()), 1200, 600));
        getBots.show(List.of(TAVERN, FIRESTONE, MINER), CatalogClient.Trust.VERIFIED);
        stage.show();
    }

    private Node cardOf(String name) {
        return lookup(".getbots-card").queryAll().stream()
                .filter(card -> card.lookupAll(".label").stream()
                        .anyMatch(n -> n instanceof Label l && name.equals(l.getText())))
                .findFirst().orElseThrow();
    }

    private Optional<Button> button(String card, String text) {
        return cardOf(card).lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst();
    }

    private boolean says(String card, String text) {
        return cardOf(card).lookupAll(".label").stream().anyMatch(n -> n instanceof Label l
                && l.getText() != null && l.getText().startsWith(text));
    }

    private void waitFor(int count) {
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> events.size() >= count);
        } catch (TimeoutException e) {
            throw new AssertionError("only " + events, e);
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void getAsksFirst() {
        agree = false;
        clickOn(button("Tavern", "Get").orElseThrow());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(List.of("asked Tavern"), events, "declined: nothing downloaded");

        agree = true;
        clickOn(button("Tavern", "Get").orElseThrow());
        waitFor(3);
        // Agreed: straight to the loading page, which downloads it (spec § 1b, P1).
        assertEquals(List.of("asked Tavern", "asked Tavern", "run Tavern"), events);
    }

    @Test
    void anOfficialBotGoesToTheLoadingPageWithoutAsking() {
        clickOn(button("Firestone", "Get").orElseThrow());
        waitFor(1);
        assertEquals(List.of("run Firestone"), events);
    }

    @Test
    void editInStudioGoesToTheLoadingPage() {
        clickOn(button("Firestone", "Edit in Studio").orElseThrow());
        waitFor(1);
        // The loading page clones it (N13): the card shows no progress of its own.
        assertEquals(List.of("edit Firestone"), events);
        assertTrue(!says("Firestone", "Getting"));
    }

    /** Every button of a card is read whole, never cut to "...", whatever its ★ line says. */
    @Test
    void aCardsButtonsAreNotCut() {
        for (String text : List.of("Hide", "Edit in Studio", "Get")) {
            Button button = button("Firestone", text).orElseThrow();
            assertTrue(button.getWidth() >= button.prefWidth(-1),
                    text + " is " + button.getWidth() + " wide, wants " + button.prefWidth(-1));
        }
    }

    @Test
    void aBotWithNoBmkOffersOnlyEdit() {
        assertTrue(button("Miner", "Get").isEmpty(), "nothing to download");
        assertTrue(button("Miner", "Edit in Studio").isPresent());
        assertTrue(says("Miner", "No ready-to-run file yet"));
    }

    @Test
    void aBotInMyBotsByItsRepositorySaysSo() {
        Platform.runLater(() -> getBots.mine(Set.of(MyBots.key("liqiyedev", "FIRESTONE"))));
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(button("Firestone", "In My bots").isPresent());
        assertTrue(button("Firestone", "Get").isEmpty() && button("Firestone", "Edit in Studio").isEmpty());
        assertTrue(button("Tavern", "Get").isPresent(), "another bot is not");
    }
}
