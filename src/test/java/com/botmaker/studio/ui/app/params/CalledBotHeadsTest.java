// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CalledBots;
import com.botmaker.core.calls.ChainParams.CopyNote;
import com.botmaker.studio.services.BotCallsService;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A called bot's section in Parameters: its folder's segment, its name, Edit its code ↗ and its notes. */
class CalledBotHeadsTest {

    private static final CalledBot PICKER = CalledBot.from("com.github.BotMakerDev:GoogleChooseAccount");

    @Test
    void readOnlyWithEditItsCode() {
        Path dir = Path.of("/home/me/BotMakerProjects/GoogleChooseAccount");
        BotCallsService.Row local = new BotCallsService.Row(PICKER, "1.1.0-SNAPSHOT", new CalledBots.Source.Folder(dir));
        BotCallsService.Row release = new BotCallsService.Row(PICKER, "1.0.0", new CalledBots.Source.RunCopy(dir));
        String segment = CalledBotHeads.segment(PICKER);

        assertEquals("com_github_botmakerdev.googlechooseaccount", segment, "the folder params/ holds its copy in");
        assertEquals(new ParamCards.From(segment, "GoogleChooseAccount 1.1.0-SNAPSHOT"),
                CalledBotHeads.from(segment, local));
        assertEquals(Optional.of(dir), CalledBotHeads.folder(local), "a folder on this PC opens");
        assertEquals(Optional.empty(), CalledBotHeads.folder(release), "a release has no code to open");
    }

    @Test
    void notesMatchTheirParameterAndTheWholeBot() {
        CalledBotHeads heads = new CalledBotHeads(Map.of(), List.of(
                new CopyNote(PICKER, "Picker.account", "its type is the picker's own: kept at its starting value"),
                new CopyNote(PICKER, "*", "its sources were missing at the last copy")));

        assertEquals(Optional.of("its type is the picker's own: kept at its starting value"),
                heads.note(PICKER, "params.com_github_botmakerdev.googlechooseaccount.Picker", "account"));
        assertEquals(Optional.empty(), heads.note(PICKER, "Picker", "other"));
        assertEquals(Optional.empty(), heads.note(CalledBot.from("com.github.x:Other"), "Picker", "account"));
        assertEquals(Optional.of("its sources were missing at the last copy"), heads.botNote(PICKER));
    }
}
