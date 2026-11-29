// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.studio.services.ProjectWaits;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor's waits bar and the status bar's chip, as words (2026-11-29, the user's pick S2). */
class WaitBarTest {

    private static ProjectWaits.Wait wait(String runId, String headline) {
        return new ProjectWaits.Wait(runId, "g:a",
                new StoredStatus(headline, 0, 0, List.of(), List.of(), true, 1), Optional.empty());
    }

    @Test
    void theBarShowsTheNewestWaitAndCountsTheOthers() {
        assertTrue(WaitBar.shown(List.of()).isEmpty());
        assertEquals("", WaitBar.chip(List.of()));

        List<ProjectWaits.Wait> one = List.of(wait("r1", "Tap 64 on your phone"));
        assertEquals("⏳ Tap 64 on your phone", WaitBar.shown(one).orElseThrow().line());
        assertEquals("⏳ 1 · Tap 64 on your phone", WaitBar.chip(one));

        List<ProjectWaits.Wait> three = List.of(wait("r1", "Newest"), wait("r2", "b"), wait("r3", "c"));
        assertEquals("⏳ Newest · 2 more wait", WaitBar.shown(three).orElseThrow().line());
        assertEquals("⏳ Newest · 1 more waits", WaitBar.shown(three.subList(0, 2)).orElseThrow().line());
        assertEquals("⏳ 3 · Newest", WaitBar.chip(three));
    }
}
