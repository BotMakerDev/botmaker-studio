// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ribbon's open-bots switcher (plan 2026-11-29 phase 4: icon and name; the list in the order opened). */
class BotSwitcherTest extends FxHeadlessTest {

    @Override
    public void start(Stage stage) {
        stage.show();
    }

    private static OpenBots.Bot bot(String name, boolean waiting) {
        return new OpenBots.Bot() {
            @Override
            public Path dir() {
                return Path.of("/bots", name);
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public void shown(boolean shown) {}

            @Override
            public boolean waiting() {
                return waiting;
            }

            @Override
            public void close() {}
        };
    }

    private static final BotSwitcher.Actions NOTHING = new BotSwitcher.Actions() {
        @Override
        public void home() {}

        @Override
        public void show(OpenBots.Bot bot) {}

        @Override
        public void close(OpenBots.Bot bot) {}

        @Override
        public void openAnother() {}
    };

    private static <T> T onFx(Callable<T> work) throws Exception {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(work.call());
            } catch (Exception e) {
                done.completeExceptionally(e);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }

    @Test
    void theSwitcherMarksAWaitingBot() throws Exception {
        OpenBots bots = new OpenBots();
        bots.add(bot("Farm", false));
        bots.add(bot("Mail", true));
        List<MenuItem> items = onFx(() -> new BotSwitcher(bots, Path.of("/bots/Farm"), "Farm", NOTHING).items());

        assertFalse(waits(items.get(2)), "Farm waits on nobody");
        assertTrue(waits(items.get(3)), "Mail waits on its user");
    }

    @Test
    void homeThenTheBotsInTheOrderOpenedThenOpenAnother() throws Exception {
        OpenBots bots = new OpenBots();
        bots.add(bot("Farm", false));
        bots.add(bot("Mail", false));
        bots.show(Path.of("/bots/Farm"));
        List<MenuItem> items = onFx(() -> new BotSwitcher(bots, Path.of("/bots/Farm"), "Farm", NOTHING).items());

        assertEquals(6, items.size());
        assertEquals(BotSwitcher.HOME, items.get(0).getText());
        assertTrue(items.get(1) instanceof SeparatorMenuItem);
        assertEquals(Path.of("/bots/Farm"), items.get(2).getUserData());
        assertEquals(Path.of("/bots/Mail"), items.get(3).getUserData());
        assertTrue(items.get(2).getStyleClass().contains("bot-switcher-shown"), "its own bot is marked");
        assertTrue(items.get(4) instanceof SeparatorMenuItem);
        assertEquals(BotSwitcher.OPEN_ANOTHER, items.get(5).getText());
    }

    @Test
    void theButtonNamesItsWindowsBotOrHome() throws Exception {
        OpenBots bots = new OpenBots();
        bots.add(bot("Farm", false));
        String own = onFx(() -> ((MenuButton) new BotSwitcher(bots, Path.of("/bots/Farm"), "Farm", NOTHING).node())
                .getText());
        String home = onFx(() -> ((MenuButton) new BotSwitcher(bots, null, null, NOTHING).node()).getText());

        assertEquals("Farm", own);
        assertEquals(BotSwitcher.HOME, home);
    }

    /** Whether a bot item's row shows the ⏳. */
    private static boolean waits(MenuItem item) {
        List<Node> nodes = new ArrayList<>();
        collect(((CustomMenuItem) item).getContent(), nodes);
        return nodes.stream().anyMatch(node -> node.getStyleClass().contains(BotSwitcher.WAIT_CLASS));
    }

    private static void collect(Node node, List<Node> into) {
        into.add(node);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) collect(child, into);
    }
}
