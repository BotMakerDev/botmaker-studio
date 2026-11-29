// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.services;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.RunRegistry.LiveRun;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.run.AskKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The open project's waits and asks, which the bar, the Runs window and a plugin's view share (2026-11-29). */
class ProjectWaitsTest {

    private static final String SDK = "com.github.BotMakerDev:botmaker-sdk";
    private static final String WEB = "com.github.acme:web-plugin";

    private static StoredStatus status(String headline, boolean waits, long at) {
        return new StoredStatus(headline, 0, 0, List.of(), List.of(), waits, at);
    }

    private static LiveRun live(String runId, String bot, Map<String, StoredStatus> statuses) {
        return new LiveRun(runId, bot, 1, 1, List.of(), List.of(), statuses);
    }

    /** Review focus 5: an ask is answered once, whichever surface sends first; the second is told it was. */
    @Test
    void anAskIsAnsweredOnce() {
        List<String> sent = new ArrayList<>();
        ProjectWaits waits = new ProjectWaits(List::of, "farm", (id, value) -> sent.add(id + "=" + value));
        AtomicInteger changes = new AtomicInteger();
        waits.onChange(changes::incrementAndGet);
        waits.asked(new CoreEvent.InputAsked(7, "yes-no", "Sell?", List.of(), 3, "", "", null));

        ProjectWaits.Ask ask = waits.askOf(ProjectWaits.THIS_RUN).orElseThrow();
        assertEquals(AskKind.YES_NO, ask.kind());
        assertTrue(waits.answer(7, "true"));
        assertFalse(waits.answer(7, "false"), "the bar answered first; the row's click is too late");
        assertEquals(List.of("7=true"), sent);
        assertTrue(waits.asks().isEmpty());
        assertEquals(2, changes.get(), "asked, then answered; the refused answer changes nothing");
    }

    /** Review focus 5 across clients: the phone answered first; the core says so and every surface drops it. */
    @Test
    void anAskAnsweredByAnotherClientCloses() {
        List<String> sent = new ArrayList<>();
        ProjectWaits waits = new ProjectWaits(List::of, "farm", (id, value) -> sent.add(id + "=" + value));
        AtomicInteger changes = new AtomicInteger();
        waits.onChange(changes::incrementAndGet);
        waits.asked(new CoreEvent.InputAsked(7, "text", "Code?", List.of(), 3, "", "", null));

        waits.closed(7);
        waits.closed(7);
        assertTrue(waits.asks().isEmpty());
        assertFalse(waits.answer(7, "64"), "Studio's bar is too late: nothing is sent");
        assertEquals(List.of(), sent);
        assertEquals(2, changes.get(), "asked, then closed once");
    }

    @Test
    void anAskWithNoCardWaitsWithItsPrompt() {
        ProjectWaits waits = new ProjectWaits(List::of, "farm", (id, value) -> { });
        waits.asked(new CoreEvent.InputAsked(1, "text", "Your name?", List.of(), 3, "", "", null));

        List<ProjectWaits.Wait> now = waits.waits();
        assertEquals(1, now.size());
        assertEquals("Your name?", now.getFirst().status().headline());
        assertEquals(ProjectWaits.THIS_RUN, now.getFirst().runId());
        assertTrue(now.getFirst().ask().isPresent());
    }

    @Test
    void whatTheRunToldOverlaysTheRegistryAndTheNewestWaitComesFirst() {
        List<LiveRun> registry = List.of(
                live("r1", "farm", Map.of(SDK, status("Farming", false, 10), WEB, status("Log in", true, 20))),
                live("r2", "farm", Map.of(SDK, status("Code?", true, 30))),
                live("x1", "arena", Map.of(SDK, status("Arena waits", true, 99))));
        ProjectWaits waits = new ProjectWaits(() -> registry, "farm", (id, value) -> { });
        waits.refresh();
        waits.told(new CoreEvent.RunStatus("r1", SDK, status("Stuck on a dialog", true, 40)));

        assertEquals(List.of("r1", "r2"), List.copyOf(waits.statuses().keySet()), "another bot's runs are not ours");
        assertEquals("Stuck on a dialog", waits.statuses().get("r1").get(SDK).headline());
        assertEquals(List.of("r1", "r2"), waits.waits().stream().map(ProjectWaits.Wait::runId).toList(),
                "the newest wait first: r1's told one at 40, then r2 at 30");
        assertEquals("Stuck on a dialog", waits.waits().getFirst().status().headline(), "a run's newest waiting status");

        waits.told(new CoreEvent.RunStatus("r1", SDK, CoreEvent.RunStatus.NONE));
        assertEquals("Farming", waits.statuses().get("r1").get(SDK).headline(), "none takes the told one back");
        assertEquals(List.of("r2", "r1"), waits.waits().stream().map(ProjectWaits.Wait::runId).toList(),
                "r1 waits only on Log in, at 20");
    }

    /** Review focus 1: the run's end clears what it told and asked; a run gone from the registry loses its ask. */
    @Test
    void anEndClearsTheWaitsAndAGoneRunLosesItsAsk() {
        List<LiveRun> registry = new ArrayList<>(List.of(live("r1", "farm", Map.of())));
        ProjectWaits waits = new ProjectWaits(() -> List.copyOf(registry), "farm", (id, value) -> { });
        waits.refresh();
        waits.asked(new CoreEvent.InputAsked(1, "text", "Code?", List.of(), 0, "r1", "", null));
        waits.told(new CoreEvent.RunStatus("", SDK, status("Waiting", true, 5)));
        assertEquals(2, waits.waits().size());

        registry.clear();
        waits.refresh();
        assertTrue(waits.askOf("r1").isEmpty(), "r1 is gone: nobody can answer it");
        assertEquals(1, waits.waits().size(), "the core's own run still waits");

        waits.ended();
        assertTrue(waits.waits().isEmpty());
        assertTrue(waits.statuses().isEmpty());
    }

    /** An ask may come before the registry lists its run; it stays. A registered run's end takes what it told. */
    @Test
    void anAskBeforeItsRunIsListedStaysAndAnEndedRunsToldStatusGoes() {
        List<LiveRun> registry = new ArrayList<>();
        ProjectWaits waits = new ProjectWaits(() -> List.copyOf(registry), "farm", (id, value) -> { });
        waits.asked(new CoreEvent.InputAsked(1, "text", "Code?", List.of(), 0, "r9", "", null));
        waits.told(new CoreEvent.RunStatus("r9", SDK, status("Waiting", true, 5)));
        waits.refresh();
        assertTrue(waits.askOf("r9").isPresent(), "r9 not listed yet: not ended");

        registry.add(live("r9", "farm", Map.of()));
        registry.add(live("r8", "farm", Map.of()));
        waits.refresh();
        waits.ended();
        assertTrue(waits.askOf("r9").isPresent(), "the core's own unregistered run ended, not r9");

        registry.removeFirst();
        waits.refresh();
        assertTrue(waits.askOf("r9").isEmpty());
        assertTrue(waits.waits().isEmpty(), "r9's told status went with it");
        assertEquals(List.of("r8"), List.copyOf(waits.statuses().keySet()));
    }
}
