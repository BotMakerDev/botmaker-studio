// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.ChainUpdate;
import com.botmaker.core.calls.ChainUpdate.Change;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TitledPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The update dialog asks only of gone parameters (pick 3B); new and renamed ones fold into one line. */
class UpdateBotDialogTest extends FxHeadlessTest {

    private UpdateBotDialog.Form form;

    @Override
    public void start(Stage stage) {
        ChainUpdate.Update update = new ChainUpdate.Update(CalledBot.from("com.github.x:Picker"), "1.0.0", "2.0.0",
                List.of(new Change.Added("Picker.limit"), new Change.Carried("Picker.who", "Picker.account"),
                        new Change.Gone("Picker.speed", List.of("Picker.pace")), new Change.Gone("Picker.old", List.of())));
        form = new UpdateBotDialog.Form(update);
        stage.setScene(new Scene((Parent) form.node(), 500, 500));
        stage.show();
    }

    @Test
    void goneParameterOffersBecomesAndDrop() {
        assertEquals("1 new, 1 renamed (your value moves)", lookup(".titled-pane").queryAs(TitledPane.class).getText());
        assertEquals(Map.of(), form.choices(), "every question starts on leave it while my code names it");

        Node speed = question("Picker.speed");
        Node old = question("Picker.old");
        assertTrue(radio(old, "It became:").isDisabled(), "nothing to become without a candidate");
        interact(() -> {
            radio(speed, "It became:").fire();
            radio(old, "nothing — drop it and its value").fire();
        });

        assertEquals(Map.of("Picker.speed", new ChainUpdate.Choice.Becomes("Picker.pace"),
                "Picker.old", new ChainUpdate.Choice.Drop()), form.choices());
    }

    private Node question(String parameter) {
        return lookup(".update-question").queryAll().stream().filter(n -> parameter.equals(n.getUserData()))
                .findFirst().orElseThrow();
    }

    private static RadioButton radio(Node question, String text) {
        return question.lookupAll(".radio-button").stream().map(RadioButton.class::cast)
                .filter(r -> r.getText().equals(text)).findFirst().orElseThrow();
    }
}
