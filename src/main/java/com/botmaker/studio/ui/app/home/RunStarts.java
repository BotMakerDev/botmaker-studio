// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.config.AppVersion;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.server.CoreLauncher;
import com.botmaker.core.server.CoreLink;
import com.botmaker.studio.services.CoreEdits;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Starts runs of a bot from Home, opening nothing (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 5): a card's
 * ▶ and a run page's <i>▶ Start N</i>. The core starts them, the bot open or not ({@code Request.StartRuns}). Asked
 * off the FX thread: a start compiles first.
 */
@FunctionalInterface
public interface RunStarts {

    /**
     * Counts or starts the runs {@code ask} asks for of the bot in {@code bot}, as its pins say (phase 6: the run page
     * deals before it starts).
     *
     * @throws IllegalArgumentException with why none started
     */
    CoreEvent.RunsStarted ask(Path bot, SeveralAsk ask) throws IOException;

    /**
     * Starts {@code runs} runs of the bot in {@code bot}.
     *
     * @throws IllegalArgumentException with why none started
     */
    default CoreEvent.RunsStarted start(Path bot, int runs) throws IOException {
        return ask(bot, SeveralAsk.of(runs));
    }

    /** The core's, over Home's own tie to it, made at the first start. */
    static RunStarts core() {
        return Core.INSTANCE;
    }

    /** Home's tie to the core: a channel attached to no bot, kept for the process. */
    final class Core implements RunStarts {

        private static final Core INSTANCE = new Core();
        private static final Duration WAIT = Duration.ofSeconds(30);

        private CoreLink link;

        private Core() {
        }

        @Override
        public CoreEvent.RunsStarted ask(Path bot, SeveralAsk ask) throws IOException {
            return link().current(WAIT).startRuns(bot, ask);
        }

        private synchronized CoreLink link() throws IOException {
            if (link == null) {
                link = CoreLink.connect(CoreEdits.coreDir(), AppVersion.label(), CoreLauncher.process(), event -> { },
                        call -> { }, new CoreLink.Listener() {
                            @Override
                            public void stopped() {
                                // A new core is started by the link; the next start goes to it.
                            }

                            @Override
                            public void restarted() {
                                // Nothing to rejoin: Home's channel is on no bot.
                            }

                            @Override
                            public void lost(IOException why) {
                                CoreLink gone;
                                synchronized (Core.this) {
                                    gone = link;
                                    link = null;
                                }
                                // Its reader and socket end with it; the next start ties again.
                                if (gone != null) gone.close();
                            }
                        });
            }
            return link;
        }
    }
}
