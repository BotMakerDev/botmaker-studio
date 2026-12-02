// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.edit.LinksFile.Entry;
import com.botmaker.java.edit.LinksFile.Ref;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParamLinkViewsTest {

    private static final String PARAMS = "com.farm.params";
    private static final Ref MINE = new Ref(PARAMS + ".bot.Google", "account");
    private static final Ref IN = new Ref(PARAMS + ".com_x.signin.Google", "account");
    private static final Ref OUT = new Ref(PARAMS + ".com_x.signout.Google", "account");
    private static final Ref OUT_SPARE = new Ref(PARAMS + ".com_x.signout.Google", "spare");
    private static final Function<Ref, String> BOT = ref -> Map.of("com_x.signin", "signin", "com_x.signout", "signout")
            .getOrDefault(ParamLinkViews.segmentOf(PARAMS, ref), "?");

    @Test
    void aRefIsThePackageOfItsFolderAndItsClass() {
        assertEquals(MINE, ParamLinkViews.refOf(PARAMS, "bot", "Google", "account"));
        assertEquals(new Ref(PARAMS + ".Settings", "tries"), ParamLinkViews.refOf(PARAMS, null, "Settings", "tries"));
        assertEquals("com_x.signin", ParamLinkViews.segmentOf(PARAMS, IN));
        assertEquals("bot", ParamLinkViews.segmentOf(PARAMS, MINE));
    }

    @Test
    void theTickListIsTheLinkedThenTheCandidates() {
        List<Entry> links = List.of(new Entry(MINE, List.of(OUT)));
        assertEquals(List.of(new ParamLinkViews.Box(OUT, "signout · account", true),
                        new ParamLinkViews.Box(IN, "signin · account", false)),
                ParamLinkViews.boxes(MINE, links, List.of(IN), BOT));
        assertEquals(List.of(OUT), List.copyOf(ParamLinkViews.linked(links)));
    }

    @Test
    void aCardWithLinksSaysHowManyCalledBotsUseIt() {
        assertEquals(Optional.empty(), ParamLinkViews.usedBy(MINE, List.of(), BOT));
        assertEquals(Optional.of("used by 1 called bot ▾"),
                ParamLinkViews.usedBy(MINE, List.of(new Entry(MINE, List.of(OUT, OUT_SPARE))), BOT));
        assertEquals(Optional.of("used by 2 called bots ▾"),
                ParamLinkViews.usedBy(MINE, List.of(new Entry(MINE, List.of(OUT, IN))), BOT));
    }

    @Test
    void aGroupsFolderIsItsPathUnderParams() {
        Path params = Path.of("/b/src/main/java/com/farm/params");
        assertEquals("bot", ParamLinkViews.folderOf(params, params.resolve("bot/Google.java")));
        assertEquals("com_x.signout", ParamLinkViews.folderOf(params, params.resolve("com_x/signout/Google.java")));
        assertNull(ParamLinkViews.folderOf(params, params.resolve("Settings.java")));
        assertNull(ParamLinkViews.folderOf(params, Path.of("/b/src/main/java/com/farm/Farm.java")));
    }

    @Test
    void aCalledParameterIsNamedByItsBotItsClassAndItsName() {
        assertEquals(new ParamLinkViews.Called("GoogleSignOut", "Google", "account"),
                ParamLinkViews.called(" GoogleSignOut:Google.account "));
        assertThrows(IllegalArgumentException.class, () -> ParamLinkViews.called("Google.account"));
        assertThrows(IllegalArgumentException.class, () -> ParamLinkViews.called("GoogleSignOut:account"));
        assertThrows(IllegalArgumentException.class, () -> ParamLinkViews.called(null));
    }
}
