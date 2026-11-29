// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio;

import com.botmaker.studio.plugin.FxWindows;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

/**
 * The windows of one open bot hidden while it is left for another bot or Home (plan
 * {@code 2026-11-29-run-page-and-open-bots.md} phase 4): every showing stage but the shell (a plugin's, Versions, Runs),
 * hidden through {@link FxWindows#park} so a plugin's kept window stays kept, and shown again on the way back unless
 * something closed it meanwhile (a rebind of its plugin). Popups are not stages and close themselves. FX thread only.
 */
final class ParkedWindows {

    private final Stage shell;
    private final List<Stage> parked = new ArrayList<>();

    ParkedWindows(Stage shell) {
        this.shell = shell;
    }

    /** Hides every other showing stage, to show again by {@link #back}. */
    void leave() {
        for (Window other : List.copyOf(Window.getWindows())) {
            // A modal one is a question waiting on its answer (and blocks the switcher besides): never hidden.
            if (other != shell && other.isShowing() && other instanceof Stage left
                    && left.getModality() == Modality.NONE) {
                parked.add(left);
                FxWindows.OPEN.park(left);
            }
        }
    }

    /** Shows again each window {@link #leave} hid that nothing closed since. */
    void back() {
        for (Stage other : parked) if (FxWindows.OPEN.unpark(other)) other.show();
        parked.clear();
    }

    /** Forgets them, the bot closing: a window hidden with it is not shown again. */
    void forget() {
        for (Stage other : parked) FxWindows.OPEN.unpark(other);
        parked.clear();
    }
}
