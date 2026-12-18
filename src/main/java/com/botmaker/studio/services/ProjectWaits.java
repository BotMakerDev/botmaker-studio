// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.services;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.AskAnswers;
import com.botmaker.core.run.claims.RunRegistry.LiveRun;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.ask.Question;
import com.botmaker.plugin.api.run.AskKind;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * How the open project's runs go and which of them wait on its user (spec {@code 2026-11-29-run-waits-on-you-design.md}
 * § Studio): each run's status per plugin, read from the PC's run registry every two seconds and overlaid by what the
 * core's own run tells as it happens, and the asks open now. The editor's bar, the status bar's chip, the bot's run
 * page on Home and a plugin's status view all read this one record, and an ask is answered here, once, wherever it was typed: the
 * first answer is sent, any other is refused, and every surface drops it.
 *
 * <p>Thread-safe: the core's events arrive on its own thread, the registry is read on this one's, the surfaces read on
 * the FX thread. Listeners are told on the thread of the change.
 */
public final class ProjectWaits implements AutoCloseable {

    /** How often the registry is read: as the core's desktop notices read it. */
    public static final long POLL_MILLIS = 2_000;
    /** The key of a run held in no registry: the core's own, whose events name no run id. */
    public static final String THIS_RUN = "this-run";

    /**
     * An ask open now.
     *
     * @param runId  the asking run's id; {@link #THIS_RUN} for a run held in no registry
     * @param plugin the coordinate of the plugin whose card it shows; empty for an ask with no card
     * @param card   that card; its headline the prompt for an ask with none
     * @param asked  the core's ask itself, which says what answers it
     */
    public record Ask(long id, AskKind kind, String prompt, List<String> choices, String runId, String plugin,
                      StoredStatus card, CoreEvent.InputAsked asked) {
        public Ask {
            choices = List.copyOf(choices);
        }

        /**
         * Whether Studio answers it: a value no line of text answers is answered only by tool (2026-12-18), so
         * Studio says so instead.
         */
        public boolean here() {
            return AskAnswers.drawnAs(asked).isPresent();
        }

        /** Whether it asks several choices in order, ranked by a click each (2026-12-18). */
        public boolean ordered() {
            return AskAnswers.question(asked).map(Question::kind).orElse(Question.Kind.UNKNOWN)
                    == Question.Kind.ORDERED;
        }

        /** Whether {@code answer}, a label or the text typed, answers it; the core refuses one that does not. */
        public boolean fits(String answer) {
            return AskAnswers.wire(asked, answer).isPresent();
        }
    }

    /**
     * One run that waits on its user: its plugin's waiting status, and its open ask if it has one.
     *
     * @param plugin the coordinate of the plugin that waits; empty for an ask with no card
     */
    public record Wait(String runId, String plugin, StoredStatus status, Optional<Ask> ask) {
    }

    private final Supplier<List<LiveRun>> live;
    private final String bot;
    private final BiConsumer<Long, String> answerer;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    // Guarded by this.
    private final Map<String, Map<String, StoredStatus>> read = new LinkedHashMap<>();
    private final Map<String, Map<String, StoredStatus>> told = new LinkedHashMap<>();
    private final Map<Long, Ask> asks = new LinkedHashMap<>();
    /** The runs the registry held at the last read and the one before: a run in it and not in the read now ended. */
    private final Set<String> seen = new HashSet<>();
    private ScheduledExecutorService poll;

    /**
     * @param live     the registry's live runs, read on each {@link #refresh}
     * @param bot      what the project's runs are held under ({@code SeveralRuns.bot})
     * @param answerer sends an ask's answer to the core: the ask's id, then the answer
     */
    public ProjectWaits(Supplier<List<LiveRun>> live, String bot, BiConsumer<Long, String> answerer) {
        this.live = live;
        this.bot = bot;
        this.answerer = answerer;
    }

    /** Reads the registry every {@link #POLL_MILLIS} from now on, on a thread of its own; once. */
    public synchronized ProjectWaits polling() {
        if (poll == null) {
            poll = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "studio-project-waits");
                thread.setDaemon(true);
                return thread;
            });
            poll.scheduleWithFixedDelay(this::refresh, 0, POLL_MILLIS, TimeUnit.MILLISECONDS);
        }
        return this;
    }

    /** {@code listener} is told after each change, on the thread that made it, until the answer is run. */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** What the core's own run told: kept until it says none or the run ends. */
    public void told(CoreEvent.RunStatus status) {
        synchronized (this) {
            String run = key(status.runId());
            if (status.isNone()) {
                Map<String, StoredStatus> of = told.get(run);
                if (of != null) {
                    of.remove(status.plugin());
                    if (of.isEmpty()) told.remove(run);
                }
            } else {
                told.computeIfAbsent(run, k -> new LinkedHashMap<>()).put(status.plugin(), status.status());
            }
        }
        changed();
    }

    /** The core's own run asks its user: open until answered here, or the run ends. */
    public void asked(CoreEvent.InputAsked ask) {
        StoredStatus card = ask.carded() ? ask.card()
                : new StoredStatus(ask.prompt(), 0, 0, List.of(), List.of(), true, System.currentTimeMillis());
        synchronized (this) {
            // A newer kind is drawn as the older one it is answered by, label or text (the core sends what it reads).
            Optional<String> drawn = AskAnswers.drawnAs(ask);
            asks.put(ask.id(), new Ask(ask.id(), AskKind.fromId(drawn.orElse("")), ask.prompt(), ask.choices(),
                    key(ask.runId()), ask.carded() ? ask.plugin() : "", card, ask));
        }
        changed();
    }

    /**
     * The core's own run ended. Its event names no run, so only what the run held in no registry ({@link #THIS_RUN})
     * goes here; a registered run's told statuses and asks go once the registry no longer holds it ({@link #refresh}).
     */
    public void ended() {
        synchronized (this) {
            told.remove(THIS_RUN);
            asks.values().removeIf(ask -> ask.runId().equals(THIS_RUN));
        }
        refresh();
    }

    /**
     * Reads the registry again. A run it held before and holds no more has ended: what it told and its asks go. A run
     * not yet seen there keeps them (an ask may come before the registry lists its run).
     */
    public void refresh() {
        Map<String, Map<String, StoredStatus>> now = new LinkedHashMap<>();
        try {
            // Read outside the lock: the FX thread reads this record under it.
            for (LiveRun run : live.get()) {
                if (run.bot().equals(bot)) now.put(run.runId(), new LinkedHashMap<>(run.statuses()));
            }
        } catch (UncheckedIOException | IllegalStateException unreadable) {
            // The registry unread this time: what was read before still shows.
            return;
        }
        boolean changed;
        synchronized (this) {
            changed = !now.equals(read);
            read.clear();
            read.putAll(now);
            seen.addAll(now.keySet());
            changed |= told.keySet().removeIf(this::gone);
            changed |= asks.values().removeIf(ask -> gone(ask.runId()));
            seen.retainAll(now.keySet());
        }
        if (changed) changed();
    }

    /** Whether run {@code runId} was in the registry and is no more; under the lock, before {@link #seen} is trimmed. */
    private boolean gone(String runId) {
        return !runId.equals(THIS_RUN) && seen.contains(runId) && !read.containsKey(runId);
    }

    /**
     * Answers ask {@code id} with {@code answer}, as typed in any surface.
     *
     * @return whether the ask was open and took it; false when another surface answered it first, the run ended, or
     *         the answer does not fit it ({@link Ask#fits}), which keeps it open
     */
    public boolean answer(long id, String answer) {
        synchronized (this) {
            Ask open = asks.get(id);
            if (open == null || answer != null && !open.fits(answer)) return false;
            asks.remove(id);
        }
        answerer.accept(id, answer);
        changed();
        return true;
    }

    /** Ask {@code id} was answered elsewhere (the Remote Pilot's phone) or here: it is open no more. */
    public void closed(long id) {
        boolean was;
        synchronized (this) {
            was = asks.remove(id) != null;
        }
        if (was) changed();
    }

    /** Each run's status per plugin, the registry's overlaid by what the core's own run told; runs in order. */
    public synchronized Map<String, Map<String, StoredStatus>> statuses() {
        Map<String, Map<String, StoredStatus>> all = new LinkedHashMap<>();
        read.forEach((run, of) -> all.put(run, new LinkedHashMap<>(of)));
        told.forEach((run, of) -> all.computeIfAbsent(run, k -> new LinkedHashMap<>()).putAll(of));
        all.replaceAll((run, of) -> Map.copyOf(of));
        return all;
    }

    /** The open ask of run {@code runId}, the first if several. */
    public synchronized Optional<Ask> askOf(String runId) {
        return asks.values().stream().filter(ask -> ask.runId().equals(runId)).findFirst();
    }

    /** The asks open now, oldest first. */
    public synchronized List<Ask> asks() {
        return List.copyOf(asks.values());
    }

    /**
     * Every run that waits on its user, newest first: a run's newest waiting status, with its open ask; an ask whose
     * run tells no waiting status waits with its own card.
     */
    public List<Wait> waits() {
        Map<String, Map<String, StoredStatus>> statuses = statuses();
        List<Wait> waits = new ArrayList<>();
        Set<String> waiting = new HashSet<>();
        synchronized (this) {
            statuses.forEach((run, of) -> of.entrySet().stream().filter(e -> e.getValue().waits())
                    .max(Comparator.comparingLong(e -> e.getValue().atMillis()))
                    .ifPresent(e -> {
                        waiting.add(run);
                        waits.add(new Wait(run, e.getKey(), e.getValue(), askOf(run)));
                    }));
            for (Ask ask : asks.values()) {
                if (waiting.add(ask.runId())) waits.add(new Wait(ask.runId(), ask.plugin(), ask.card(), Optional.of(ask)));
            }
        }
        waits.sort(Comparator.comparingLong((Wait wait) -> wait.status().atMillis()).reversed());
        return List.copyOf(waits);
    }

    /** Stops reading the registry; the asks still open stay unanswered. */
    @Override
    public synchronized void close() {
        if (poll != null) poll.shutdownNow();
        listeners.clear();
    }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    private static String key(String runId) {
        return runId == null || runId.isEmpty() ? THIS_RUN : runId;
    }
}
