// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.services;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CallLinks;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.CalledInputs;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.edit.EditResult;
import com.botmaker.java.parse.JavaLevel;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The bots this project calls (spec {@code 2026-11-29-bot-contract-design.md} §5.2, §5.6, §9): what Plugins &amp;
 * Libraries' <i>Bots it calls</i> and the Parameters window read, read here off the project's files as Parameters reads
 * its own; what changes them goes to the core ({@link Writes}), which writes the pom and reloads.
 */
public final class BotCallsService {

    /** What changes the bots a project calls: the core's asks, or the files themselves in a test with no core. */
    public interface Writes {
        /** Links {@code bot}'s copy as {@code name}, blank for the default name. */
        EditResult link(CalledBot bot, String name);

        EditResult unlink(String name);

        EditResult apply(String name, String version);
    }

    /** One copy the project links: its constant's name, the bot and version, and where it was found on this PC. */
    public record Row(String name, CalledBot bot, CalledBots.Source source) {

        public String version() {
            return bot.version();
        }

        /** What the <i>From</i> column says: {@code release}, {@code (local folder) <path>}, or why it was not found. */
        public String from() {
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

    public BotCallsService(Path project, BooleanSupplier devMode, Writes writes) {
        this.project = project;
        this.devMode = devMode;
        this.writes = writes;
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

    /** Each copy the pom links, by name, found on this PC without the network; a library-bot is no row. */
    public List<Row> rows() {
        Map<CalledBot, CalledBots.Source> found = new HashMap<>();
        CalledBots.resolve(project, devMode.getAsBoolean(), CalledBots.Places.ofThisPcOffline()).links()
                .forEach(linked -> found.put(linked.bot(), linked.source()));
        return CalledBots.links(project).stream().filter(link -> found.containsKey(link.bot()))
                .map(link -> new Row(link.name(), link.bot(), found.get(link.bot()))).toList();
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
