// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.StoredStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The table of a bot's dealing, on its run page since 2026-11-30 (plan phase 14, the user's pick P-A): this bot's live runs, then the rows a
 * count dealt for the runs asked for, then a row per run that could not be dealt, then the other bots' runs holding a
 * plugin's element this bot's rows need, greyed. One column per pooled parameter. What a row picks is the core's;
 * this only lays it out, and keeps the pins the user clicked.
 */
public final class RunsRows {

    /** What a row of the table is. */
    public enum Kind { LIVE, READY, MISSING, OTHER }

    /**
     * One row.
     *
     * @param index for a ready row, its row in the count from 0, which a pin names; -1 otherwise
     * @param picks by column key, the elements as the grammar writes them
     * @param notes what the pools' owners said about a ready row, shown after its status with ⚠; none for most
     */
    public record Row(Kind kind, int index, Map<String, List<String>> picks, String status, List<String> notes,
                      String runId, boolean waits, int depth) {
        public Row {
            picks = Map.copyOf(picks);
            notes = List.copyOf(notes);
            runId = runId == null ? "" : runId;
        }

        /** A row no run called. */
        public Row(Kind kind, int index, Map<String, List<String>> picks, String status, List<String> notes,
                   String runId, boolean waits) {
            this(kind, index, picks, status, notes, runId, waits, 0);
        }

        /** A row of no live run. */
        public Row(Kind kind, int index, Map<String, List<String>> picks, String status, List<String> notes) {
            this(kind, index, picks, status, notes, "", false);
        }

        /** A row with no note. */
        public Row(Kind kind, int index, Map<String, List<String>> picks, String status) {
            this(kind, index, picks, status, List.of());
        }

        /** Its status as the table shows it: {@code Ready ⚠ MEmu_1 last read other@gmail.com}. */
        public String shownStatus() {
            return status + CoreEvent.RunsStarted.Started.marked(notes);
        }
    }

    /**
     * What a start says once its runs went: its words, then each started run's notes, which its live row, read from
     * the registry, no longer carries: {@code 2 of 2 started · run 1 ⚠ MEmu_1 last read other@gmail.com}.
     */
    public static String said(CoreEvent.RunsStarted started) {
        StringBuilder out = new StringBuilder(started.words());
        for (CoreEvent.RunsStarted.Started run : started.runs()) {
            if (!run.notes().isEmpty()) {
                out.append(" · run ").append(run.row()).append(CoreEvent.RunsStarted.Started.marked(run.notes()));
            }
        }
        return out.toString();
    }

    private final List<String> columns;
    private final List<Row> rows;

    private RunsRows(List<String> columns, List<Row> rows) {
        this.columns = List.copyOf(columns);
        this.rows = List.copyOf(rows);
    }

    /**
     * The table of {@code mine} (empty when none of this bot's runs is live), {@code counted} (empty before a count)
     * for {@code asked} more runs, and {@code others}' runs.
     */
    public static RunsRows of(Optional<LiveRunsView.Group> mine, Optional<CoreEvent.RunsStarted> counted, int asked,
                              List<LiveRunsView.Group> others, long nowMillis) {
        return of(mine, Map.of(), counted, asked, others, nowMillis);
    }

    /**
     * As {@link #of(Optional, Optional, int, List, long)}, each live run's status the registry's overlaid by
     * {@code told} (by run id, then plugin: what the core's own run told since): a live row says its first plugin's
     * headline, and one that waits on its user comes first, ⏳.
     */
    public static RunsRows of(Optional<LiveRunsView.Group> mine, Map<String, Map<String, StoredStatus>> told,
                              Optional<CoreEvent.RunsStarted> counted, int asked, List<LiveRunsView.Group> others,
                              long nowMillis) {
        Set<String> columns = new LinkedHashSet<>();
        List<Row> rows = new ArrayList<>();
        List<Row> fine = new ArrayList<>();
        // A run another called (spec 2026-11-29 §9, pick A): its row sits under its caller's, which waits on it.
        Map<String, List<Called>> calledBy = new LinkedHashMap<>();
        for (LiveRunsView.Group other : others) {
            for (LiveRunsView.Live run : other.runs()) {
                if (!run.parent().isEmpty()) {
                    calledBy.computeIfAbsent(run.parent(), p -> new ArrayList<>()).add(new Called(other.name(), run));
                }
            }
        }
        Set<String> nested = new LinkedHashSet<>();
        for (LiveRunsView.Live run : mine.map(LiveRunsView.Group::runs).orElse(List.of())) {
            columns.addAll(run.picks().keySet());
            List<Card> cards = cards(run, told);
            Optional<Card> waiting = cards.stream().filter(Card::waits).findFirst();
            String since = since(run.startedMillis(), nowMillis);
            List<Called> called = calledBy.getOrDefault(run.runId(), List.of());
            List<Row> block = new ArrayList<>();
            if (waiting.isPresent()) {
                block.add(new Row(Kind.LIVE, -1, run.picks(), "⏳ " + waiting.get().status().headline() + " · " + since,
                        List.of(), run.runId(), true));
            } else if (!called.isEmpty()) {
                block.add(new Row(Kind.LIVE, -1, run.picks(), "⏳ waiting on " + called.getFirst().bot() + " · "
                        + since(called.getFirst().run().startedMillis(), nowMillis), List.of(), run.runId(), false));
            } else {
                String headline = cards.isEmpty() ? "" : cards.getFirst().status().headline();
                block.add(new Row(Kind.LIVE, -1, run.picks(), "Running · " + since
                        + (headline.isEmpty() ? "" : " · " + headline), List.of(), run.runId(), false));
            }
            for (Called child : called) nest(child, 1, calledBy, told, columns, nested, block);
            (waiting.isPresent() ? rows : fine).addAll(block);
        }
        rows.addAll(fine);
        if (counted.isPresent()) {
            List<CoreEvent.RunsStarted.Started> ready = counted.get().runs();
            for (CoreEvent.RunsStarted.Started row : ready) {
                columns.addAll(row.picks().keySet());
                rows.add(new Row(Kind.READY, row.row() - 1, row.picks(), "Ready", row.notes()));
            }
            for (int missing = ready.size(); missing < asked; missing++) {
                rows.add(new Row(Kind.MISSING, -1, Map.of(), "Not dealt"));
            }
        }
        for (LiveRunsView.Group other : others) {
            for (LiveRunsView.Live run : other.runs()) {
                if (nested.contains(run.runId())) continue;
                Map<String, List<String>> held = new LinkedHashMap<>();
                for (String column : columns) {
                    if (run.holdsPluginElement(column)) held.put(column, run.picks().get(column));
                }
                if (!held.isEmpty()) rows.add(new Row(Kind.OTHER, -1, held, "Held by " + other.name()));
            }
        }
        return new RunsRows(List.copyOf(columns), rows);
    }

    /**
     * {@code child}'s row at {@code depth}, then the runs it called in turn, one deeper: a chain A → B → C shows C
     * under B. Its row carries the pooled picks it holds (a desktop, an account), which its caller's row does not, so
     * a claim a called bot holds stays in the table. A run already nested is skipped, so a loop ends.
     */
    private static void nest(Called child, int depth, Map<String, List<Called>> calledBy,
                             Map<String, Map<String, StoredStatus>> told, Set<String> columns, Set<String> nested,
                             List<Row> block) {
        LiveRunsView.Live run = child.run();
        if (!nested.add(run.runId())) return;
        List<Card> childCards = cards(run, told);
        Optional<Card> childWaits = childCards.stream().filter(Card::waits).findFirst();
        String headline = childWaits.or(() -> childCards.stream().findFirst())
                .map(card -> card.status().headline()).orElse("");
        List<Called> called = calledBy.getOrDefault(run.runId(), List.of());
        String doing = !called.isEmpty() && childWaits.isEmpty() ? " · waiting on " + called.getFirst().bot()
                : headline.isEmpty() ? " · running" : " · " + headline;
        Map<String, List<String>> held = new LinkedHashMap<>();
        run.picks().forEach((column, picked) -> {
            if (run.holdsPluginElement(column)) held.put(column, picked);
        });
        columns.addAll(held.keySet());
        block.add(new Row(Kind.LIVE, -1, held, (childWaits.isPresent() ? "⏳ " : "") + child.bot() + doing, List.of(),
                run.runId(), childWaits.isPresent(), depth));
        for (Called next : called) nest(next, depth + 1, calledBy, told, columns, nested, block);
    }

    /** A run another called, and the name of its bot's group. */
    private record Called(String bot, LiveRunsView.Live run) {}

    /** The pooled parameters, as the picks name them, in the order they first come. */
    public List<String> columns() {
        return columns;
    }

    public List<Row> rows() {
        return rows;
    }

    /** How many rows the count dealt. */
    public int ready() {
        return (int) rows.stream().filter(row -> row.kind() == Kind.READY).count();
    }

    /** What a column is headed: {@code account()} for {@code com.acme.params.bot.Farm#account}. */
    public static String heading(String column) {
        int hash = column.lastIndexOf('#');
        if (hash >= 0) return column.substring(hash + 1) + "()";
        int dot = column.lastIndexOf('.');
        return dot >= 0 ? column.substring(dot + 1) : column;
    }

    /** {@code Farm} for {@code com.acme.params.bot.Farm#account}; empty for a column that names no class. */
    public static Optional<String> owner(String column) {
        int hash = column.lastIndexOf('#');
        if (hash < 0) return Optional.empty();
        String owner = column.substring(0, hash);
        return Optional.of(owner.substring(owner.lastIndexOf('.') + 1));
    }

    private static final Pattern ONE_STRING = Pattern.compile("^[^\"]*\"((?:[^\"\\\\]|\\\\.)*)\"[^\"]*$");

    /** An element as the table shows it: the one string it names, {@code LDPlayer-1} for {@code Instance.of("LDPlayer-1")}. */
    public static String shown(String element) {
        Matcher one = ONE_STRING.matcher(element);
        return one.matches() ? one.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : element;
    }

    /**
     * What the live runs of {@code view} hold: each run's id, row, run-time claims and locks, never what it prints. A
     * bot's page counts again when this changes, so a run that ended stops being named as a holder (2026-12-02).
     */
    public static Set<String> holdings(LiveRunsView view) {
        return view.groups().stream().flatMap(group -> group.runs().stream())
                .map(run -> run.runId() + " " + run.holds() + " " + run.claims())
                .collect(Collectors.toUnmodifiableSet());
    }

    // --- Every run as cards (spec 2026-11-29-run-waits-on-you-design.md § Studio) ---

    /** How much of each run the window shows; remembered. */
    public enum Density {
        /** One line a run; a bot whose runs are all fine folds to one line. */
        COMPACT("compact", "Compact"),
        /** A card a run and plugin: still, headline, progress, facts. */
        CARDS("cards", "Cards"),
        /** The cards, and each plugin's own view of its run inline. */
        FULL("full", "Full");

        private final String id;
        private final String displayName;

        Density(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        /** The density {@code id} names; {@link #CARDS}, the window's first, for one it does not know. */
        public static Density fromId(String id) {
            for (Density density : values()) {
                if (density.id.equals(id)) return density;
            }
            return CARDS;
        }
    }

    /** One plugin's status of a run: its coordinate, as the registry keys it. */
    public record Card(String plugin, StoredStatus status) {

        public boolean waits() {
            return status.waits();
        }

        /** What the card is headed: the coordinate's artifact, {@code botmaker-sdk}. */
        public String pluginName() {
            int colon = plugin.lastIndexOf(':');
            return colon >= 0 ? plugin.substring(colon + 1) : plugin;
        }

        /** {@code 3 of 7}, empty with no progress. */
        public String progress() {
            return status.total() > 0 ? status.done() + " of " + status.total() : "";
        }
    }

    /** One live run as the window draws it: its cards, a waiting one first. */
    public record RunLine(LiveRunsView.Live run, String name, List<Card> cards, boolean waits) {
        public RunLine {
            cards = List.copyOf(cards);
        }

        /** The line Compact shows: the waiting card's headline, else the first card's, else the last line printed. */
        public String headline() {
            return cards.isEmpty() ? run.lastLine() : cards.getFirst().status().headline();
        }
    }

    /**
     * One bot's runs.
     *
     * @param waits  how many of its runs wait on their user
     * @param folded drawn as its name line only; never while one of its runs waits
     */
    public record Bot(LiveRunsView.Group group, List<RunLine> runs, int waits, boolean folded) {
        public Bot {
            runs = List.copyOf(runs);
        }
    }

    /**
     * Every bot of {@code view} as {@code density} draws it: each run's statuses, the registry's overlaid by
     * {@code told} (by run id, then plugin coordinate); in a bot the runs that wait first, in order. A bot whose runs
     * are all fine folds in Compact unless the user unfolded it, and in the others only when the user folded it:
     * {@code toggled} holds the bots ({@link LiveRunsView.Group#bot()}) whose name the user clicked.
     */
    public static List<Bot> board(LiveRunsView view, Map<String, Map<String, StoredStatus>> told, Density density,
                                  Set<String> toggled) {
        List<Bot> bots = new ArrayList<>();
        for (LiveRunsView.Group group : view.groups()) {
            List<RunLine> waiting = new ArrayList<>();
            List<RunLine> fine = new ArrayList<>();
            for (LiveRunsView.Live run : group.runs()) {
                List<Card> cards = cards(run, told);
                boolean waits = cards.stream().anyMatch(Card::waits);
                (waits ? waiting : fine).add(new RunLine(run, name(run), cards, waits));
            }
            List<RunLine> runs = new ArrayList<>(waiting);
            runs.addAll(fine);
            boolean clicked = toggled.contains(group.bot());
            boolean folded = waiting.isEmpty() && (density == Density.COMPACT) != clicked;
            bots.add(new Bot(group, runs, waiting.size(), folded));
        }
        return List.copyOf(bots);
    }

    /** How many runs of {@code bots} wait on their user. */
    public static int waits(List<Bot> bots) {
        return bots.stream().mapToInt(Bot::waits).sum();
    }

    /** {@code ⏳ 2 wait on you}; empty for none. */
    public static String waitsChip(int waits) {
        if (waits <= 0) return "";
        return "⏳ " + waits + (waits == 1 ? " waits on you" : " wait on you");
    }

    /** A run's cards, one per plugin, the registry's overlaid by {@code told}; a waiting one first. */
    static List<Card> cards(LiveRunsView.Live run, Map<String, Map<String, StoredStatus>> told) {
        Map<String, StoredStatus> statuses = new LinkedHashMap<>(run.statuses());
        statuses.putAll(told.getOrDefault(run.runId(), Map.of()));
        List<Card> cards = new ArrayList<>();
        statuses.forEach((plugin, status) -> {
            if (!status.headline().isEmpty()) cards.add(new Card(plugin, status));
        });
        cards.sort(Comparator.comparing((Card card) -> !card.waits()));
        return cards;
    }

    /** A run as a line names it: the elements it was dealt, else its id. */
    public static String name(LiveRunsView.Live run) {
        String picks = run.picks().values().stream().flatMap(List::stream).map(RunsRows::shown)
                .collect(Collectors.joining("  "));
        return picks.isEmpty() ? run.runId() : picks;
    }

    /** {@code 42 min}, {@code 1 h 05}: how long a run has run. */
    public static String since(long startedMillis, long nowMillis) {
        if (startedMillis <= 0) return "—";
        long minutes = Math.max(0, (nowMillis - startedMillis) / 60_000);
        if (minutes < 1) return "under a minute";
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + " h " + String.format("%02d", minutes % 60);
    }
}
