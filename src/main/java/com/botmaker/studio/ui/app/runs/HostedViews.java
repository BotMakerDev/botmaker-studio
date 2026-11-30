// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.plugin.api.run.AskKind;
import com.botmaker.plugin.api.run.RunStatus;
import com.botmaker.plugin.api.run.StatusView;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.studio.plugin.FxUi;
import com.botmaker.studio.services.ProjectWaits;
import javafx.scene.Node;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The plugins' own views of the open project's runs (contract {@code run.StatusView}), as {@link RunsBoard} shows them
 * in a run's pane and in Full: each asked of the run's plugin when first shown, kept while it stays shown, told each
 * new status, and closed as soon as it is not shown, so a live capture runs only while somebody sees it. Only the open
 * project's runs get one: a view is given that project's services. FX thread only.
 */
final class HostedViews {

    /**
     * The open project the views serve.
     *
     * @param bot     what its runs are held under ({@code SeveralRuns.bot})
     * @param plugins its plugin set: each plugin call runs in it, Home showing no bot's (phase 6)
     */
    record Here(ProjectWaits waits, ProjectConfig config, String bot, Supplier<Window> owner, PluginSet plugins) {
    }

    private final Optional<Here> here;
    private final Path folder;
    private final Map<String, Hosted> shown = new HashMap<>();

    HostedViews(Optional<Here> here, Path folder) {
        this.here = here;
        this.folder = folder;
    }

    /**
     * The view of {@code line}'s run at {@code slot} (the pane, Full, a window of its own), built the first time and
     * told the run's status after; empty for another bot's run, or when none of its plugins gives a view.
     */
    Optional<Node> node(String slot, String bot, RunsRows.RunLine line) {
        if (here.isEmpty() || !here.get().bot().equals(bot)) return Optional.empty();
        String key = slot + "|" + line.run().runId();
        Hosted hosted = shown.get(key);
        if (hosted == null) {
            Here at = here.get();
            hosted = PluginHost.in(at.plugins(), () -> host(at, line)).orElse(null);
            if (hosted == null) return Optional.empty();
            shown.put(key, hosted);
        } else {
            hosted.told(line);
        }
        return Optional.of(hosted.node);
    }

    /** Whether one of {@code line}'s plugins gives a view, as {@link #node} would build. */
    boolean offers(String bot, RunsRows.RunLine line) {
        return here.isPresent() && here.get().bot().equals(bot)
                && line.cards().stream().anyMatch(card -> plugin(here.get(), card.plugin()).isPresent());
    }

    /** Closes every view whose key ({@code slot|runId}) is not in {@code keep}. */
    void retain(Set<String> keep) {
        shown.entrySet().removeIf(entry -> {
            if (keep.contains(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
    }

    /** Closes the view at {@code slot} of run {@code runId}, if one shows. */
    void close(String slot, String runId) {
        Hosted hosted = shown.remove(slot + "|" + runId);
        if (hosted != null) hosted.close();
    }

    /** Closes every view: the window hid. */
    void closeAll() {
        shown.values().forEach(Hosted::close);
        shown.clear();
    }

    static String key(String slot, String runId) {
        return slot + "|" + runId;
    }

    private Optional<Hosted> host(Here here, RunsRows.RunLine line) {
        for (RunsRows.Card card : line.cards()) {
            Optional<LoadedPlugin> plugin = plugin(here, card.plugin());
            if (plugin.isEmpty()) continue;
            Hosted hosted = null;
            try {
                List<StatusView> views = plugin.get().plugin().statusViews();
                if (views.isEmpty()) continue;
                hosted = new Hosted(here, card.plugin(), line, views.getFirst());
                hosted.node = Objects.requireNonNull(hosted.view.node(hosted), "a status view's node");
                return Optional.of(hosted);
            } catch (RuntimeException | LinkageError broken) {
                // That plugin's view does not build now: its card shows instead, and what it started stops.
                if (hosted != null) hosted.close();
            }
        }
        return Optional.empty();
    }

    private static Optional<LoadedPlugin> plugin(Here here, String coordinate) {
        try {
            return PluginHost.in(here.plugins(), PluginHost::plugins).stream()
                    .filter(plugin -> plugin.coordinate().toString().equals(coordinate))
                    .filter(plugin -> !plugin.plugin().statusViews().isEmpty())
                    .findFirst();
        } catch (RuntimeException | LinkageError broken) {
            return Optional.empty();
        }
    }

    /** One shown view and what the host hands it. */
    private final class Hosted implements StatusView.Context {
        private final Here here;
        private final String plugin;
        private final String runId;
        private final StatusView view;
        private Node node;
        /** The card's status as stored, compared on each draw; {@link #status} is built from it only on a change. */
        private Optional<StoredStatus> stored;
        private RunStatus status;
        private Optional<ProjectWaits.Ask> ask;

        Hosted(Here here, String plugin, RunsRows.RunLine line, StatusView view) {
            this.here = here;
            this.plugin = plugin;
            this.runId = line.run().runId();
            this.view = view;
            this.stored = storedOf(line);
            this.status = statusOf(stored);
            this.ask = here.waits().askOf(runId);
        }

        void told(RunsRows.RunLine line) {
            Optional<StoredStatus> now = storedOf(line);
            Optional<ProjectWaits.Ask> asked = here.waits().askOf(runId);
            if (now.equals(stored) && asked.map(ProjectWaits.Ask::id).equals(ask.map(ProjectWaits.Ask::id))) return;
            stored = now;
            status = statusOf(now);
            ask = asked;
            try {
                PluginHost.in(here.plugins(), () -> view.update(status));
            } catch (RuntimeException | LinkageError broken) {
                // The view keeps what it showed.
            }
        }

        void close() {
            try {
                PluginHost.in(here.plugins(), view::close);
            } catch (RuntimeException | LinkageError broken) {
                // Closed as far as the host goes.
            }
        }

        private Optional<StoredStatus> storedOf(RunsRows.RunLine line) {
            return line.cards().stream().filter(card -> card.plugin().equals(plugin)).findFirst()
                    .map(RunsRows.Card::status);
        }

        /** The contract's status, its pictures read from the registry's folder. */
        private RunStatus statusOf(Optional<StoredStatus> of) {
            return of.map(status -> StatusCards.toRunStatus(status, folder)).orElse(RunStatus.none());
        }

        @Override
        public String runId() {
            return runId;
        }

        @Override
        public RunStatus status() {
            return status;
        }

        @Override
        public Optional<AskKind> asked() {
            return here.waits().askOf(runId).map(ProjectWaits.Ask::kind);
        }

        @Override
        public List<String> choices() {
            return here.waits().askOf(runId).map(ProjectWaits.Ask::choices).orElse(List.of());
        }

        @Override
        public boolean answer(String answer) {
            return here.waits().askOf(runId).map(open -> here.waits().answer(open.id(), answer)).orElse(false);
        }

        @Override
        public StudioServices services() {
            return PluginHost.in(here.plugins(),
                    () -> HostServices.forProject(here.config(), FxUi.ownedBy(here.owner())));
        }
    }
}
