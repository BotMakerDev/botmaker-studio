// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.services;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CallLinks;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.ChainParams;
import com.botmaker.core.calls.ChainUpdate;
import com.botmaker.core.calls.ParamLinks;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.java.edit.LinksFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * The bots this project calls (spec {@code 2026-11-29-bot-contract-design.md} §5.2, §5.6, §9): what Plugins &amp;
 * Libraries' <i>Bots it calls</i> and the Parameters window read, read here off the project's files as Parameters reads
 * its own; what changes them goes to the core ({@link Writes}), which writes the pom and reloads.
 */
public final class BotCallsService {

    /** What changes the bots a project calls: the core's asks, or the files themselves in a test with no core. */
    public interface Writes {
        EditResult link(String bot, String version);

        EditResult unlink(String bot);

        EditResult apply(String bot, String version, Map<String, ChainUpdate.Choice> choices);

        /** Links a called bot's parameter to one of the bot's own (spec 2026-11-30-linked-parameters). */
        default EditResult linkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
            return new EditResult.Refused("Links are written by the core.");
        }

        default EditResult unlinkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
            return new EditResult.Refused("Links are written by the core.");
        }
    }

    /** One bot the project links: its coordinate, its pin, and where it was found on this PC. */
    public record Row(CalledBot bot, String version, CalledBots.Source source) {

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
            public EditResult link(String bot, String version) {
                return outcome(() -> CallLinks.link(project, CalledBot.from(bot), version, devMode.getAsBoolean()));
            }

            @Override
            public EditResult unlink(String bot) {
                return outcome(() -> CallLinks.unlink(project, CalledBot.from(bot))
                        ? new CallLinks.Outcome.Linked(true)
                        : new CallLinks.Outcome.Refused(bot + " is not a bot this one calls."));
            }

            @Override
            public EditResult apply(String bot, String version, Map<String, ChainUpdate.Choice> choices) {
                return outcome(() -> {
                    ChainUpdate.Update update = ChainUpdate.plan(project, CalledBot.from(bot), version,
                            devMode.getAsBoolean());
                    return ChainUpdate.apply(project, update, choices, devMode.getAsBoolean());
                });
            }

            @Override
            public EditResult linkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
                return outcome(() -> {
                    ParamLinks.link(project, mine, theirs, PluginHost.classLoader());
                    return new CallLinks.Outcome.Linked(false);
                });
            }

            @Override
            public EditResult unlinkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
                return outcome(() -> {
                    ParamLinks.unlink(project, mine, theirs);
                    return new CallLinks.Outcome.Linked(false);
                });
            }
        });
    }

    public boolean devMode() {
        return devMode.getAsBoolean();
    }

    /** Each bot the pom links, found on this PC without the network. */
    public List<Row> rows() {
        return CalledBots.resolve(project, devMode.getAsBoolean(), CalledBots.Places.ofThisPcOffline()).links()
                .stream().map(linked -> new Row(linked.bot(), linked.version(), linked.source())).toList();
    }

    /** What the caller's copy keeps that a called bot no longer has, each a note on its card. */
    public List<ChainParams.CopyNote> notes() {
        try {
            return ChainParams.notes(project);
        } catch (IOException e) {
            return List.of();
        }
    }

    /** The links {@code calls/Links.java} holds; none without it or when it cannot be read. */
    public List<LinksFile.Entry> paramLinks() {
        try {
            return ParamLinks.read(project);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /**
     * The called bots' parameters each of {@code mine} may take, not linked yet, the sources read once; none when
     * they cannot be read.
     */
    public Map<LinksFile.Ref, List<LinksFile.Ref>> linkCandidates(Collection<LinksFile.Ref> mine) {
        try {
            return ParamLinks.candidates(project, mine, PluginHost.classLoader());
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    public EditResult linkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
        return writes.linkParam(mine, theirs);
    }

    public EditResult unlinkParam(LinksFile.Ref mine, LinksFile.Ref theirs) {
        return writes.unlinkParam(mine, theirs);
    }

    public EditResult link(CalledBot bot, String version) {
        return writes.link(bot.coordinate(), version);
    }

    public EditResult unlink(CalledBot bot) {
        return writes.unlink(bot.coordinate());
    }

    /** What updating {@code bot} to {@code version} does to the copy; thrown with why when it cannot be planned. */
    public ChainUpdate.Update plan(CalledBot bot, String version) throws IOException {
        return ChainUpdate.plan(project, bot, version, devMode.getAsBoolean());
    }

    public EditResult apply(ChainUpdate.Update update, Map<String, ChainUpdate.Choice> choices) {
        return writes.apply(update.bot().coordinate(), update.toVersion(), choices);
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
