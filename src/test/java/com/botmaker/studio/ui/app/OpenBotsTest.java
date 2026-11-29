// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The open bots of one Studio window (plan 2026-11-29-run-page-and-open-bots.md phase 4). */
class OpenBotsTest {

    /** What happened to each bot, in order. */
    private final List<String> log = new ArrayList<>();

    private OpenBots.Bot bot(String name) {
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
            public void shown(boolean shown) {
                log.add(name + (shown ? " shown" : " left"));
            }

            @Override
            public boolean waiting() {
                return false;
            }

            @Override
            public void close() {
                log.add(name + " closed");
            }
        };
    }

    @Test
    void openingASecondBotKeepsTheFirstLoaded() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        OpenBots.Bot b = bot("b");
        bots.add(a);
        bots.add(b);

        assertEquals(List.of("a shown", "a left", "b shown"), log);
        assertEquals(List.of(a, b), bots.all());
        assertEquals(Optional.of(b), bots.shown());
    }

    @Test
    void aSwitchMovesNothingInTheList() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        OpenBots.Bot b = bot("b");
        OpenBots.Bot c = bot("c");
        bots.add(a);
        bots.add(b);
        bots.add(c);
        log.clear();

        assertTrue(bots.show(Path.of("/bots/./a")));

        assertEquals(List.of("c left", "a shown"), log);
        assertEquals(List.of(a, b, c), bots.all());
        assertTrue(bots.show(Path.of("/bots/a")));
        assertEquals(2, log.size(), "showing the bot shown changes nothing");
        assertFalse(bots.show(Path.of("/bots/none")));
    }

    @Test
    void homeLeavesTheShownBotOpen() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        bots.add(a);
        bots.showHome();

        assertEquals(Optional.empty(), bots.shown());
        assertEquals(List.of(a), bots.all());
        assertEquals(List.of("a shown", "a left"), log);
    }

    @Test
    void closingOneBotLeavesTheOthersAsTheyAre() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        OpenBots.Bot b = bot("b");
        bots.add(a);
        bots.add(b);
        log.clear();

        assertTrue(bots.close(Path.of("/bots/a")));

        assertEquals(List.of("a closed"), log);
        assertEquals(List.of(b), bots.all());
        assertEquals(Optional.of(b), bots.shown());
        assertFalse(bots.close(Path.of("/bots/a")));
    }

    @Test
    void aBotOpenedAgainAfterARemoveIsShown() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        OpenBots.Bot b = bot("b");
        bots.add(a);
        bots.add(b);
        bots.remove(Path.of("/bots/a"));
        OpenBots.Bot again = bot("a");
        bots.add(again);

        assertEquals(List.of(b, again), bots.all());
        assertEquals(Optional.of(again), bots.shown());
    }

    @Test
    void everyBotIsTakenOutTheShownFirst() {
        OpenBots bots = new OpenBots();
        OpenBots.Bot a = bot("a");
        OpenBots.Bot b = bot("b");
        OpenBots.Bot c = bot("c");
        bots.add(a);
        bots.add(b);
        bots.add(c);
        bots.show(Path.of("/bots/b"));

        assertEquals(List.of(b, a, c), bots.removeAll());
        assertEquals(List.of(), bots.all());
        assertEquals(Optional.empty(), bots.shown());
    }
}
