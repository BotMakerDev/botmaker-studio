// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.ChainUpdate;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The update dialog asks nothing: it says what this bot gains for the new version (spec 2026-12-03). */
class UpdateBotDialogTest extends FxHeadlessTest {

    @Override
    public void start(Stage stage) {
        ChainUpdate.Update update = new ChainUpdate.Update(CalledBot.from("com.github.x:Picker"), "1.0.0", "2.0.0",
                List.of("Google.account"));
        stage.setScene(new Scene((Parent) UpdateBotDialog.body(update), 500, 300));
        stage.show();
    }

    @Test
    void sayWhatThisBotGains() {
        List<String> lines = lookup(".label").queryAllAs(Label.class).stream().map(Label::getText).toList();
        assertEquals(List.of("Picker 2.0.0 takes from this bot what it has none of, so it gains:",
                "Google.account — at its type's blank value; set it in Parameters"), lines);
    }
}
