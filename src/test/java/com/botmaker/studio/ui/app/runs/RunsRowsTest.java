// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry.Hold;
import com.botmaker.core.run.claims.StoredStatus;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The table of a project's Runs window (run-claims phase 14, the user's pick P-A). */
class RunsRowsTest {

    private static final String ACCOUNT = "com.refbot.params.bot.Farm#account";
    private static final String INSTANCE = "com.botmaker.sdk.Sdk#instance";
    private static final String SDK = "com.github.BotMakerDev:botmaker-sdk";
    private static final long NOW = 10_000_000L;

    @Test
    void liveThenReadyThenNotDealtThenOtherBotsHoldingThePluginsElements() {
        LiveRunsView.Live live = new LiveRunsView.Live("r1", NOW - 42 * 60_000, List.of(
                Hold.plugin(SDK, INSTANCE, "Instance.of(\"LDPlayer-1\")"), Hold.bot("farm", ACCOUNT, "GameAccount.MAIN")),
                List.of(), "Daily quests done", Map.of());
        LiveRunsView.Group mine = new LiveRunsView.Group("farm", "farm", LiveRunsView.Kind.MY_BOT,
                Optional.of(Path.of("farm")), List.of(live));
        CoreEvent.RunsStarted count = new CoreEvent.RunsStarted("t1", "1 of 3 can run: too few instances", List.of(
                new CoreEvent.RunsStarted.Started(1, "", Map.of(INSTANCE, List.of("Instance.of(\"LDPlayer-2\")"),
                        ACCOUNT, List.of("GameAccount.ALT")), List.of("LDPlayer-2 last read other@example.com"))),
                List.of(), List.of("Add instances…"), true);
        LiveRunsView.Group arena = new LiveRunsView.Group("arena", "Arena bot", LiveRunsView.Kind.MY_BOT,
                Optional.of(Path.of("arena")), List.of(new LiveRunsView.Live("a1", NOW, List.of(
                Hold.plugin(SDK, INSTANCE, "Instance.of(\"LDPlayer-3\")"), Hold.bot("arena", ACCOUNT, "X.Y")),
                List.of(), "", Map.of())));

        RunsRows rows = RunsRows.of(Optional.of(mine), Optional.of(count), 3, List.of(arena), NOW);

        assertEquals(List.of(INSTANCE, ACCOUNT), rows.columns());
        assertEquals(List.of(RunsRows.Kind.LIVE, RunsRows.Kind.READY, RunsRows.Kind.MISSING, RunsRows.Kind.MISSING,
                RunsRows.Kind.OTHER), rows.rows().stream().map(RunsRows.Row::kind).toList());
        assertEquals("Running · 42 min", rows.rows().getFirst().status());
        assertEquals(0, rows.rows().get(1).index(), "a pin names the count's row from 0");
        assertEquals("Ready ⚠ LDPlayer-2 last read other@example.com", rows.rows().get(1).shownStatus());
        assertEquals("Running · 42 min", rows.rows().getFirst().shownStatus(), "no note, no ⚠");
        CoreEvent.RunsStarted started = new CoreEvent.RunsStarted("t2", "2 of 2 started", List.of(
                new CoreEvent.RunsStarted.Started(1, "r-1", Map.of(), List.of("a", "b")),
                new CoreEvent.RunsStarted.Started(2, "r-2", Map.of(), List.of())), List.of(), List.of(), false);
        assertEquals("2 of 2 started · run 1 ⚠ a; b", RunsRows.said(started), "a started run's notes stay said");
        assertEquals(1, rows.ready());
        RunsRows.Row other = rows.rows().getLast();
        assertEquals("Held by Arena bot", other.status());
        assertEquals(Map.of(INSTANCE, List.of("Instance.of(\"LDPlayer-3\")")), other.picks(),
                "only a plugin's element is another bot's to hold; its own account is not this bot's");
    }

    @Test
    void aChildRowSitsUnderItsParent() {
        LiveRunsView.Live child = new LiveRunsView.Live("c1", NOW - 60_000, List.of(), List.of(), "",
                Map.of(SDK, status("picking an account", false)), "p1");
        RunsRows rows = RunsRows.of(Optional.of(group("SwordXStaff", run("p1", Map.of()), run("p2", Map.of()))),
                Optional.empty(), 0, List.of(group("GoogleChooseAccount", child)), NOW);

        assertEquals(List.of("p1", "c1", "p2"), rows.rows().stream().map(RunsRows.Row::runId).toList(),
                "the called run's row comes right after its caller's, and never again as another bot's");
        RunsRows.Row under = rows.rows().get(1);
        assertEquals(1, under.depth());
        assertEquals("GoogleChooseAccount · picking an account", under.status());
        assertEquals(0, rows.rows().getFirst().depth());
    }

    @Test
    void theParentSaysWaitingOn() {
        LiveRunsView.Live child = new LiveRunsView.Live("c1", NOW - 42_000, List.of(), List.of(), "", Map.of(), "p1");
        RunsRows rows = RunsRows.of(Optional.of(group("SwordXStaff", run("p1", Map.of()))), Optional.empty(), 0,
                List.of(group("GoogleChooseAccount", child)), NOW);

        RunsRows.Row parent = rows.rows().getFirst();
        assertEquals("⏳ waiting on GoogleChooseAccount · under a minute", parent.status());
        assertEquals(false, parent.waits(), "waiting on a bot it called is not waiting on its user");
    }

    /** Review finding 2026-11-29: A → B → C showed no C, and a called run's claims vanished from the table. */
    @Test
    void aGrandchildSitsUnderItsCallerAndKeepsItsClaims() {
        String desktop = "com.acme.params.bot.Farm#desktop";
        LiveRunsView.Live child = new LiveRunsView.Live("c1", NOW - 60_000, List.of(), List.of(), "", Map.of(), "p1");
        LiveRunsView.Live grandchild = new LiveRunsView.Live("g1", NOW - 30_000,
                List.of(new Hold(Hold.Kind.PLUGIN, "com.github.acme:desktops", desktop, "Desktop 2", 1)), List.of(), "",
                Map.of(), "c1");
        RunsRows rows = RunsRows.of(Optional.of(group("SwordXStaff", run("p1", Map.of()))), Optional.empty(), 0,
                List.of(group("GoogleChooseAccount", child), group("GoogleSignIn", grandchild)), NOW);

        assertEquals(List.of("p1", "c1", "g1"), rows.rows().stream().map(RunsRows.Row::runId).toList());
        assertEquals(List.of(0, 1, 2), rows.rows().stream().map(RunsRows.Row::depth).toList());
        assertEquals("GoogleChooseAccount · waiting on GoogleSignIn", rows.rows().get(1).status());
        assertEquals(Map.of(desktop, List.of("Desktop 2")), rows.rows().get(2).picks(), "its claim stays on its row");
    }

    private static final String WEB = "com.github.acme:web-plugin";

    private static StoredStatus status(String headline, boolean waits) {
        return new StoredStatus(headline, 0, 0, List.of(), List.of(), waits, NOW);
    }

    private static LiveRunsView.Live run(String id, Map<String, StoredStatus> statuses) {
        return new LiveRunsView.Live(id, NOW - 5 * 60_000, List.of(), List.of(), "last", statuses);
    }

    private static LiveRunsView.Group group(String bot, LiveRunsView.Live... runs) {
        return new LiveRunsView.Group(bot, bot, LiveRunsView.Kind.MY_BOT, Optional.empty(), List.of(runs));
    }

    /** Review focus 1 and 2: a waiting run first, counted per bot and in all; two runs, two plugins each. */
    @Test
    void aWaitingRunComesFirstInItsBotAndIsCounted() {
        LiveRunsView.Live fine = run("r1", Map.of(SDK, status("Farming", false), WEB, status("Page 3", false)));
        LiveRunsView.Live waiting = run("r2", new LinkedHashMap<>(Map.of(SDK, status("Farming", false))));
        Map<String, Map<String, StoredStatus>> told = Map.of("r2", Map.of(WEB, status("Tap 64 on your phone", true)));
        LiveRunsView view = new LiveRunsView(List.of(group("farm", fine, waiting), group("arena", run("a1", Map.of()))));

        List<RunsRows.Bot> board = RunsRows.board(view, told, RunsRows.Density.CARDS, Set.of());

        RunsRows.Bot farm = board.getFirst();
        assertEquals(List.of("r2", "r1"), farm.runs().stream().map(line -> line.run().runId()).toList());
        assertEquals(1, farm.waits());
        assertEquals(List.of(WEB, SDK), farm.runs().getFirst().cards().stream().map(RunsRows.Card::plugin).toList(),
                "the waiting plugin's card first");
        assertEquals("Tap 64 on your phone", farm.runs().getFirst().headline());
        assertEquals(2, farm.runs().get(1).cards().size(), "two plugins, two cards");
        assertEquals(1, RunsRows.waits(board));
        assertEquals("⏳ 1 waits on you", RunsRows.waitsChip(1));
        assertEquals("⏳ 3 wait on you", RunsRows.waitsChip(3));
        assertEquals("", RunsRows.waitsChip(0));
        assertEquals("last", board.get(1).runs().getFirst().headline(), "no status: the last line printed");
    }

    @Test
    void compactFoldsAnAllFineBotAndAClickTogglesIt() {
        LiveRunsView view = new LiveRunsView(List.of(group("farm", run("r1", Map.of(SDK, status("Farming", false)))),
                group("sign", run("s1", Map.of(SDK, status("Code?", true))))));

        List<RunsRows.Bot> compact = RunsRows.board(view, Map.of(), RunsRows.Density.COMPACT, Set.of());
        assertTrue(compact.get(0).folded());
        assertFalse(compact.get(1).folded(), "a bot with a wait never folds");
        assertFalse(RunsRows.board(view, Map.of(), RunsRows.Density.COMPACT, Set.of("farm")).get(0).folded());
        assertFalse(RunsRows.board(view, Map.of(), RunsRows.Density.CARDS, Set.of()).get(0).folded());
        assertTrue(RunsRows.board(view, Map.of(), RunsRows.Density.FULL, Set.of("farm")).get(0).folded());
        assertFalse(RunsRows.board(view, Map.of(), RunsRows.Density.CARDS, Set.of("sign")).get(1).folded());
        assertEquals(RunsRows.Density.CARDS, RunsRows.Density.fromId("nonsense"));
        assertEquals(RunsRows.Density.COMPACT, RunsRows.Density.fromId("compact"));
    }

    /** Review focus 1: a run's end clears its wait (the told overlay emptied, the registry's status gone). */
    @Test
    void aProjectsWaitingRowComesFirstAndItsEndClearsIt() {
        LiveRunsView.Group mine = group("farm", run("r1", Map.of(SDK, status("Farming", false))),
                run("r2", Map.of(SDK, status("Farming", false))));
        Map<String, Map<String, StoredStatus>> told = Map.of("r2", Map.of(SDK, status("Type the code", true)));

        RunsRows rows = RunsRows.of(Optional.of(mine), told, Optional.empty(), 0, List.of(), NOW);
        assertEquals(List.of("r2", "r1"), rows.rows().stream().map(RunsRows.Row::runId).toList());
        assertTrue(rows.rows().getFirst().waits());
        assertEquals("⏳ Type the code · 5 min", rows.rows().getFirst().status());
        assertEquals("Running · 5 min · Farming", rows.rows().get(1).status());

        RunsRows ended = RunsRows.of(Optional.of(mine), Map.of(), Optional.empty(), 0, List.of(), NOW);
        assertFalse(ended.rows().stream().anyMatch(RunsRows.Row::waits));
        RunsRows empty = RunsRows.of(Optional.of(group("farm", run("r1", Map.of(SDK, status("", true))))), Map.of(),
                Optional.empty(), 0, List.of(), NOW);
        assertFalse(empty.rows().getFirst().waits(), "an empty headline is no status");
    }

    @Test
    void beforeACountOnlyTheLiveRowsShow() {
        RunsRows rows = RunsRows.of(Optional.empty(), Optional.empty(), 2, List.of(), NOW);
        assertEquals(List.of(), rows.rows());
        assertEquals(List.of(), rows.columns());
    }

    /**
     * What live runs hold, for a bot's page to count again when it changes (2026-12-02): a run that ended left the
     * count saying its place was held by it.
     */
    @Test
    void whatLiveRunsHoldChangesWithARunsEndAndAClaimButNotItsOutput() {
        LiveRunsView.Live live = new LiveRunsView.Live("r1", NOW, List.of(Hold.plugin(SDK, INSTANCE,
                "Instance.of(\"LDPlayer-1\")")), List.of(), "first line", Map.of());
        LiveRunsView one = new LiveRunsView(List.of(new LiveRunsView.Group("farm", "farm", LiveRunsView.Kind.MY_BOT,
                Optional.of(Path.of("farm")), List.of(live))));
        LiveRunsView printed = new LiveRunsView(List.of(new LiveRunsView.Group("farm", "farm",
                LiveRunsView.Kind.MY_BOT, Optional.of(Path.of("farm")), List.of(new LiveRunsView.Live("r1", NOW,
                        live.holds(), List.of(), "next line", Map.of())))));
        LiveRunsView claimed = new LiveRunsView(List.of(new LiveRunsView.Group("farm", "farm",
                LiveRunsView.Kind.MY_BOT, Optional.of(Path.of("farm")), List.of(new LiveRunsView.Live("r1", NOW,
                        live.holds(), List.of("desktop-pointer"), "next line", Map.of())))));

        assertEquals(RunsRows.holdings(one), RunsRows.holdings(printed));
        assertFalse(RunsRows.holdings(one).equals(RunsRows.holdings(claimed)));
        assertFalse(RunsRows.holdings(one).equals(RunsRows.holdings(new LiveRunsView(List.of()))));
    }

    @Test
    void headingsElementsAndTimesAreShortWords() {
        assertEquals("account()", RunsRows.heading(ACCOUNT));
        assertEquals(Optional.of("Farm"), RunsRows.owner(ACCOUNT));
        assertEquals("LDPlayer-1", RunsRows.shown("Instance.of(\"LDPlayer-1\")"));
        assertEquals("GameAccount.MAIN", RunsRows.shown("GameAccount.MAIN"));
        assertEquals("a \"b\"", RunsRows.shown("\"a \\\"b\\\"\""));
        assertEquals("under a minute", RunsRows.since(NOW - 5_000, NOW));
        assertEquals("1 h 05", RunsRows.since(NOW - 65 * 60_000, NOW));
    }
}
