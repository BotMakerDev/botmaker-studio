// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.services;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CallCandidates;
import com.botmaker.core.calls.CallLinks;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.CalledInputs;
import com.botmaker.core.calls.LinkNames;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.project.ProjectInfo;
import com.botmaker.core.project.ProjectManager;
import com.botmaker.core.sharing.CatalogClient;
import com.botmaker.core.sharing.CatalogIndex;
import com.botmaker.java.parse.JavaLevel;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * The bots this project calls (spec {@code 2026-11-29-bot-contract-design.md} §5.2, §5.6, §9; copies,
 * {@code 2026-12-09-called-bot-copies-design.md}): what Plugins &amp; Libraries' <i>Bots it calls</i>, its picker and
 * the Parameters window read, read here off the project's files as Parameters reads its own; what changes them goes to
 * the core ({@link Writes}), which writes the pom and reloads.
 */
public final class BotCallsService {

    /** How long the picker waits for the catalog before it lists this PC's bots only. */
    private static final Duration CATALOG_WAIT = Duration.ofSeconds(15);

    /** What a link's row says when the chain did not call it. */
    static final String NOT_CALLED = "not called: its copy is a library-bot, or this bot itself";

    /** What changes the bots a project calls: the core's asks, or the files themselves in a test with no core. */
    public interface Writes {
        /** Links {@code bot}'s copy as {@code name}, blank for the default name. */
        EditResult link(CalledBot bot, String name);

        EditResult unlink(String name);

        EditResult apply(String name, String version);
    }

    /** Where the picker finds the bots it offers: this PC's projects and the catalog, empty when not reached. */
    public interface Sources {
        List<ProjectInfo> projects();

        Optional<CatalogIndex> catalog();

        /** BotMaker's projects folder and the catalog asked again, verified from GitHub now or not at all. */
        static Sources ofThisPc() {
            return new Sources() {
                @Override
                public List<ProjectInfo> projects() {
                    return new ProjectManager().listProjects();
                }

                @Override
                public Optional<CatalogIndex> catalog() {
                    try {
                        CatalogClient.Reply reply = CatalogClient.session().refresh()
                                .get(CATALOG_WAIT.toMillis(), TimeUnit.MILLISECONDS);
                        return reply.fresh() ? Optional.of(reply.index()) : Optional.empty();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return Optional.empty();
                    } catch (Exception unreached) {
                        return Optional.empty();
                    }
                }
            };
        }
    }

    /**
     * One copy the project links: its constant's name, the bot and version, where it was found on this PC, and
     * {@code note}, what <i>From</i> says instead when not blank (a library-bot, a link the chain does not call).
     */
    public record Row(String name, CalledBot bot, CalledBots.Source source, String note) {

        public Row(String name, CalledBot bot, CalledBots.Source source) {
            this(name, bot, source, "");
        }

        public String version() {
            return bot.version();
        }

        /** What the <i>From</i> column says: {@code release}, {@code (local folder) <path>}, or why it was not found. */
        public String from() {
            if (!note.isBlank()) return note;
            return switch (source) {
                case CalledBots.Source.Folder folder -> "(local folder) " + folder.dir();
                case CalledBots.Source.RunCopy ignored -> "release";
                case CalledBots.Source.Bmk ignored -> "release";
                case CalledBots.Source.Missing missing -> "not found: " + missing.why();
            };
        }
    }

    private final Path project;
    private final BooleanSupplier devMode;
    private final Writes writes;
    private final Sources sources;

    public BotCallsService(Path project, BooleanSupplier devMode, Writes writes) {
        this(project, devMode, writes, Sources.ofThisPc());
    }

    public BotCallsService(Path project, BooleanSupplier devMode, Writes writes, Sources sources) {
        this.project = project;
        this.devMode = devMode;
        this.writes = writes;
        this.sources = sources;
    }

    /** Over the project's files, with no core: a test's. */
    public static BotCallsService inProcess(Path project, BooleanSupplier devMode) {
        return new BotCallsService(project, devMode, new Writes() {
            @Override
            public EditResult link(CalledBot bot, String name) {
                return outcome(() -> CallLinks.link(project, bot, Optional.of(name).filter(n -> !n.isBlank()),
                        devMode.getAsBoolean()));
            }

            @Override
            public EditResult unlink(String name) {
                return outcome(() -> CallLinks.unlink(project, name)
                        ? new CallLinks.Outcome.Linked(true)
                        : new CallLinks.Outcome.Refused(name + " is no link of this bot."));
            }

            @Override
            public EditResult apply(String name, String version) {
                return outcome(() -> CallLinks.update(project, name, version, devMode.getAsBoolean()));
            }
        });
    }

    public boolean devMode() {
        return devMode.getAsBoolean();
    }

    /**
     * Each copy the pom links, by name, found on this PC without the network: the call links in pom order, then the
     * library-bots, which are on the bot's classpath and never called.
     */
    public List<Row> rows() {
        Map<CalledBot, CalledBots.Source> found = new HashMap<>();
        CalledBots.resolve(project, devMode.getAsBoolean(), CalledBots.Places.ofThisPcOffline()).links()
                .forEach(linked -> found.put(linked.bot(), linked.source()));
        List<Row> rows = new ArrayList<>();
        for (CalledBots.Link link : CalledBots.links(project)) {
            CalledBots.Source source = found.get(link.bot());
            rows.add(source != null ? new Row(link.name(), link.bot(), source)
                    : new Row(link.name(), link.bot(), new CalledBots.Source.Missing(NOT_CALLED), NOT_CALLED));
        }
        for (CalledBots.Link library : CalledBots.libraryLinks(project)) {
            String note = "library-bot: on this bot's classpath, never called";
            rows.add(new Row(library.name(), library.bot(), new CalledBots.Source.Missing(note), note));
        }
        return rows;
    }

    /** Every copy the pom links, call links and library-bots alike. */
    public Set<CalledBot> linked() {
        Set<CalledBot> linked = new LinkedHashSet<>();
        allLinks().forEach(link -> linked.add(link.bot()));
        return linked;
    }

    /** The copy this project itself is, which it cannot call; empty when its pom names none. */
    public Optional<CalledBot> self() {
        return CalledBots.ownCopy(project);
    }

    /** The bots this project could link, this PC's and the catalog's; asks the catalog, so never on the FX thread. */
    public CallCandidates.Found candidates(String query) {
        return CallCandidates.of(project, sources.projects(), sources.catalog(), query);
    }

    /** The constant {@code bot}'s copy has in {@code Bots}, or would have were it linked now. */
    public String constantFor(CalledBot bot) {
        List<CalledBots.Link> links = CalledBots.links(project);
        return allLinks().stream().filter(link -> link.bot().equals(bot)).map(CalledBots.Link::name).findFirst()
                .orElseGet(() -> LinkNames.next(bot, links));
    }

    /**
     * What {@code row}'s bot can be given by a call, a line each, from its {@code calls/Takes.java}:
     * {@code account(GoogleAccount)}. Empty when it was not found or has none.
     */
    public List<String> canBeGiven(Row row) {
        try {
            return CalledInputs.linked(JavaLevel.LATEST, project, devMode.getAsBoolean(), PluginHost.grammar()).stream()
                    .filter(pinned -> pinned.bot().equals(row.bot()))
                    .flatMap(pinned -> pinned.takes().stream())
                    .map(setter -> setter.name() + "(" + simple(setter.type()) + ")").toList();
        } catch (RuntimeException unreadable) {
            return List.of();
        }
    }

    private static String simple(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    /** Links {@code bot}'s copy under its default name. */
    public EditResult link(CalledBot bot) {
        return writes.link(bot, "");
    }

    public EditResult unlink(Row row) {
        return writes.unlink(row.name());
    }

    /** Moves {@code row}'s pin to {@code version}; this bot gains nothing by it. */
    public EditResult update(Row row, String version) {
        return writes.apply(row.name(), version);
    }

    /**
     * Makes the pom link exactly {@code ticked}: unlinks each linked copy not ticked, then links each ticked copy not
     * linked, in {@code ticked}'s order (unlinks first, so a library-bot, one version only, can swap its version). The
     * first refusal stops it and puts the pom's links back as they were, read again from the pom: the core may refuse
     * after it wrote the pom. It answers that refusal, with whatever could not be put back.
     */
    public EditResult apply(Set<CalledBot> ticked) {
        List<CalledBots.Link> before = allLinks();
        Set<CalledBot> had = new LinkedHashSet<>();
        before.forEach(link -> had.add(link.bot()));
        for (CalledBots.Link link : before) {
            if (ticked.contains(link.bot())) continue;
            EditResult unlinked = writes.unlink(link.name());
            if (unlinked instanceof EditResult.Refused refused) return putBack(before, refused);
        }
        for (CalledBot bot : ticked) {
            if (had.contains(bot)) continue;
            EditResult linked = writes.link(bot, "");
            if (linked instanceof EditResult.Refused refused) return putBack(before, refused);
        }
        return new EditResult.Accepted(List.of());
    }

    /** Unlinks each link {@code before} lacked and links again each it had, by its name; says what failed. */
    private EditResult putBack(List<CalledBots.Link> before, EditResult.Refused refused) {
        List<String> failed = new ArrayList<>();
        for (CalledBots.Link now : allLinks()) {
            if (before.contains(now)) continue;
            if (writes.unlink(now.name()) instanceof EditResult.Refused(String why)) failed.add(now.name() + ": " + why);
        }
        List<CalledBots.Link> after = allLinks();
        for (CalledBots.Link was : before) {
            if (after.contains(was)) continue;
            if (writes.link(was.bot(), was.name()) instanceof EditResult.Refused(String why))
                failed.add(was.name() + ": " + why);
        }
        return failed.isEmpty() ? refused : new EditResult.Refused(refused.reason()
                + " What it changed could not all be put back: " + String.join("; ", failed) + ".");
    }

    private List<CalledBots.Link> allLinks() {
        List<CalledBots.Link> all = new ArrayList<>(CalledBots.links(project));
        all.addAll(CalledBots.libraryLinks(project));
        return all;
    }

    @FunctionalInterface
    private interface Change {
        CallLinks.Outcome make() throws IOException;
    }

    private static EditResult outcome(Change change) {
        try {
            return change.make() instanceof CallLinks.Outcome.Refused(String why) ? new EditResult.Refused(why)
                    : new EditResult.Accepted(List.of());
        } catch (IOException | IllegalArgumentException e) {
            return new EditResult.Refused(e.getMessage());
        }
    }
}
