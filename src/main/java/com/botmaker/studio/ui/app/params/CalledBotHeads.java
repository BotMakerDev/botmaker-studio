// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.ChainParams.CopyNote;
import com.botmaker.plugin.api.PluginState;
import com.botmaker.studio.services.BotCallsService;
import com.botmaker.studio.ui.app.params.ParamCards.From;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The bots this one calls, as the Parameters window heads their sections (spec {@code 2026-11-29-bot-contract-design.md}
 * §9, pick A): a called bot's copy of its values sits in {@code params/<group>/<artifact>/}, so its section is found by
 * that folder's dotted segment, named after the bot and its version, and carries the notes the copy left (a parameter
 * whose type the caller cannot set, a bot whose sources were missing).
 *
 * @param bySegment each called bot, by the dotted folder under {@code params/} its copy lives in
 * @param notes     what each copy noted, {@code Group.method} or {@code *} for the whole bot
 */
public record CalledBotHeads(Map<String, BotCallsService.Row> bySegment, List<CopyNote> notes) {

    /** Nothing called: the window as it was. */
    public static final CalledBotHeads NONE = new CalledBotHeads(Map.of(), List.of());

    public CalledBotHeads {
        bySegment = Map.copyOf(bySegment);
        notes = List.copyOf(notes);
    }

    /** Reads the links and the copies' notes; a project with no links reads {@link #NONE}. */
    public static CalledBotHeads read(BotCallsService service) {
        List<BotCallsService.Row> rows = service.rows();
        if (rows.isEmpty()) return NONE;
        Map<String, BotCallsService.Row> by = new HashMap<>();
        for (BotCallsService.Row row : rows) by.put(segment(row.bot()), row);
        return new CalledBotHeads(by, service.notes());
    }

    /** The dotted folder under {@code params/} a called bot's copy lives in, as the window's sections key it. */
    public static String segment(CalledBot bot) {
        return PluginState.part(bot.groupId()) + "." + PluginState.part(bot.artifactId());
    }

    /** The called bot whose copy is in {@code segment}'s folder. */
    public Optional<BotCallsService.Row> row(String segment) {
        return Optional.ofNullable(bySegment.get(segment));
    }

    /** {@code row}'s section: the bot's name and the version this bot calls. */
    public static From from(String segment, BotCallsService.Row row) {
        return new From(segment, row.bot().artifactId() + " " + row.version());
    }

    /** The folder of the bot's own code, which <i>Edit its code ↗</i> opens; empty for a release or a missing bot. */
    public static Optional<Path> folder(BotCallsService.Row row) {
        return row.source() instanceof CalledBots.Source.Folder(Path dir) ? Optional.of(dir) : Optional.empty();
    }

    /** What the copy noted of the whole bot ({@code *}), joined; empty when nothing. */
    public Optional<String> botNote(CalledBot bot) {
        List<String> whys = notes.stream().filter(n -> n.bot().equals(bot) && n.parameter().equals("*"))
                .map(CopyNote::why).distinct().toList();
        return whys.isEmpty() ? Optional.empty() : Optional.of(String.join(" ", whys));
    }

    /** What the copy noted of one parameter, {@code className} simple or qualified; empty when nothing. */
    public Optional<String> note(CalledBot bot, String className, String name) {
        String simple = className.substring(className.lastIndexOf('.') + 1);
        String key = simple + "." + name;
        return notes.stream().filter(n -> n.bot().equals(bot) && n.parameter().equals(key)).map(CopyNote::why)
                .findFirst();
    }
}
