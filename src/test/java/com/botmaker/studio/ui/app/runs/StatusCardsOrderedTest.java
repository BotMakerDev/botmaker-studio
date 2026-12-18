// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.runs;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.StoredStatus;
import com.botmaker.plugin.api.run.AskKind;
import com.botmaker.studio.services.ProjectWaits;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An ordered question's card ranks its choices by a click each, as the run's window does (2026-12-18). */
class StatusCardsOrderedTest extends FxHeadlessTest {

    @Test
    void clicksInOrderRankAndAClickAgainTakesOneOut() {
        StoredStatus card = new StoredStatus("Which device?", 0, 0, List.of(), List.of(), true, 0);
        CoreEvent.InputAsked asked = new CoreEvent.InputAsked(3, "ordered", "Which device?",
                List.of("Pixel", "Galaxy", "iPad"), -1, "", "", card, "", "");
        ProjectWaits.Ask ask = new ProjectWaits.Ask(3, AskKind.CHOICE, "Which device?", asked.choices(),
                ProjectWaits.THIS_RUN, "", card, asked);
        List<String> sent = new ArrayList<>();
        interact(() -> {
            Node drawn = StatusCards.answer(ask, sent::add);
            assertTrue(button(drawn, "Answer").orElseThrow().isDisabled(), "nothing ranked yet");
            button(drawn, "iPad").orElseThrow().fire();
            button(drawn, "Galaxy").orElseThrow().fire();
            button(drawn, "Pixel").orElseThrow().fire();
            button(drawn, "3  Pixel").orElseThrow().fire();
            assertTrue(button(drawn, "Pixel").isPresent(), "a numbered choice clicked again leaves");
            button(drawn, "Answer").orElseThrow().fire();
        });
        assertEquals(List.of("iPad\nGalaxy"), sent);
    }

    private static Optional<Button> button(Node node, String text) {
        return all(node).filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getText().equals(text)).findFirst();
    }

    private static Stream<Node> all(Node node) {
        return node instanceof Parent parent
                ? Stream.concat(Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(StatusCardsOrderedTest::all))
                : Stream.of(node);
    }
}
