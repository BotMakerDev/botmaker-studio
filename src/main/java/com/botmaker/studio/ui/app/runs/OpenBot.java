// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.run.claims.SeveralRuns;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.plugin.api.run.PluginPool;
import com.botmaker.plugin.api.run.PoolOffer;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.studio.plugin.FxUi;
import com.botmaker.studio.services.ProjectWaits;
import javafx.stage.Window;

import java.util.function.Supplier;

/**
 * What a bot open in Studio lends its run page on Home (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 6): its
 * runs' asks and statuses as its editor hears them, its plugins' views of its runs, its project for the shared
 * parameters, and its plugins' pool offers, each run in the bot's own plugin set.
 */
public final class OpenBot {

    private final HostedViews.Here here;
    private final ProjectState state;

    private OpenBot(HostedViews.Here here, ProjectState state) {
        this.here = here;
        this.state = state;
    }

    /** The open bot of {@code config}, its plugins bound in {@code plugins}; {@code owner} owns what a plugin opens. */
    public static OpenBot of(ProjectWaits waits, ProjectConfig config, ProjectState state, PluginSet plugins,
                             Supplier<Window> owner) {
        return new OpenBot(new HostedViews.Here(waits, config, SeveralRuns.bot(config.projectPath()), owner, plugins),
                state);
    }

    HostedViews.Here here() {
        return here;
    }

    public ProjectConfig config() {
        return here.config();
    }

    public ProjectState state() {
        return state;
    }

    /** Runs the pool offer titled {@code title} as one of the bot's plugins gives it again; false when none does. */
    public boolean offer(String title, int asked, int missing) {
        return runOffer(here.config(), here.plugins(), here.owner(), title, asked, missing);
    }

    /**
     * Runs the offer titled {@code title} as a plugin of {@code plugins} gives it again for the same shortfall: the core
     * listed it by title only, and the action is the plugin's own, run on the user's click. False when none gives it.
     */
    public static boolean runOffer(ProjectConfig config, PluginSet plugins, Supplier<Window> owner, String title,
                                   int asked, int missing) {
        return PluginHost.in(plugins, () -> {
            StudioServices services = HostServices.forProject(config, FxUi.ownedBy(owner));
            PluginPool.Shortfall shortfall = new PluginPool.Shortfall() {
                @Override
                public int asked() {
                    return asked;
                }

                @Override
                public int missing() {
                    return Math.max(missing, 1);
                }
            };
            for (LoadedPlugin plugin : PluginHost.plugins()) {
                for (PluginPool<?> pool : plugin.plugin().pools()) {
                    // Offers are listed from parameter pools only: a type pool deals nothing yet.
                    if (pool.parameter().isEmpty()) continue;
                    try {
                        for (PoolOffer offer : pool.offers(shortfall, services)) {
                            if (offer.title().equals(title)) {
                                offer.run(services);
                                return true;
                            }
                        }
                    } catch (RuntimeException | LinkageError e) {
                        // That plugin offers nothing now; the next may still offer it.
                    }
                }
            }
            return false;
        });
    }
}
