// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.studio.ui.app.params.chains.Route;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chain's call rows drawn (plan {@code 2026-12-12-chain-call-rows.md} phase 3). */
class CallRowsViewTest extends FxHeadlessTest {

    private static final ValueGrammar GRAMMAR = ValueGrammar.empty();

    @Test
    void a_removed_row_is_written_without_its_call() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").via(Stop.of(\"x\")).wait(3)");
        assertEquals(3, rows(editor).size());
        assertTrue(editor.read().get().isEmpty(), "nothing is written before an edit");

        interact(() -> remove(editor, 2).fire());

        String written = editor.read().get().map(JavaValue::source).orElseThrow();
        assertTrue(written.contains("via("), written);
        assertFalse(written.contains("wait("), written);
        assertEquals(2, rows(editor).size());
    }

    @Test
    void an_edit_keeps_the_authors_comments_and_lines() {
        ValueEditors.Editor editor = editor("Route.start(\"a\")\n        // the long way\n        .via(Stop.of(\"x\"))\n        .wait(3)");

        interact(() -> remove(editor, 2).fire());

        String written = editor.read().get().map(JavaValue::source).orElseThrow();
        assertTrue(written.contains("// the long way"), written);
        assertFalse(written.contains("wait("), written);
    }

    @Test
    void the_first_row_has_no_remove() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").wait(3)");

        assertTrue(rows(editor).getFirst().lookupAll(".call-row-remove").isEmpty());
        assertNotNull(remove(editor, 1));
    }

    @Test
    void a_closed_row_is_locked_and_kept() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").check(Facts::ready).wait(3)");
        Node closed = rows(editor).get(1);

        assertTrue(closed.getStyleClass().contains("call-row--closed"));
        assertTrue(labels(closed).contains("check(Facts::ready)"), labels(closed).toString());
        assertTrue(labels(closed).contains("🔒"));

        interact(() -> remove(editor, 2).fire());
        String written = editor.read().get().map(JavaValue::source).orElseThrow();
        assertTrue(written.contains("check(Facts::ready)"), written);
    }

    @Test
    void a_folded_row_shows_its_summary_and_unfolds_to_its_words() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").wait(3)");
        Node wait = rows(editor).get(1);
        assertTrue(labels(wait).contains("3"), labels(wait).toString());

        interact(() -> unfold(editor, 1));

        assertTrue(labels(rows(editor).get(1)).contains("Waits this long first."), labels(rows(editor).get(1)).toString());
    }

    @Test
    void a_refused_argument_says_why_under_its_row() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").wait(3)");
        interact(() -> unfold(editor, 1));
        TextField field = assertInstanceOf(TextField.class,
                rows(editor).get(1).lookupAll(".text-field").stream().findFirst().orElseThrow());

        interact(() -> {
            field.setText("-1");
            field.fireEvent(new javafx.event.ActionEvent());
        });

        assertTrue(editor.read().get().isEmpty(), "a refused edit writes nothing");
        assertTrue(labels(rows(editor).get(1)).contains("A wait cannot be negative"),
                labels(rows(editor).get(1)).toString());
    }

    @Test
    void a_changed_argument_is_written() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").wait(3)");
        interact(() -> unfold(editor, 1));
        TextField field = assertInstanceOf(TextField.class,
                rows(editor).get(1).lookupAll(".text-field").stream().findFirst().orElseThrow());

        interact(() -> {
            field.setText("7");
            field.fireEvent(new javafx.event.ActionEvent());
        });

        String written = editor.read().get().map(JavaValue::source).orElseThrow();
        assertTrue(written.contains("wait(7)"), written);
    }

    /** The writer drops a call that changes nothing: its row goes with it, and the rows left still edit. */
    @Test
    void a_call_emptied_to_nothing_goes_with_its_row() {
        ValueEditors.Editor editor = editor("Route.start(\"a\").via(Stop.of(\"x\")).wait(3)");
        interact(() -> unfold(editor, 1));

        interact(() -> ((Button) rows(editor).get(1).lookup(".call-chip-remove")).fire());

        String written = editor.read().get().map(JavaValue::source).orElseThrow();
        assertFalse(written.contains("via("), written);
        assertEquals(2, rows(editor).size());
        interact(() -> remove(editor, 1).fire());
        assertFalse(editor.read().get().map(JavaValue::source).orElseThrow().contains("wait("));
    }

    private ValueEditors.Editor editor(String source) {
        FallbackShape.Calls calls = assertInstanceOf(FallbackShape.Calls.class,
                FallbackShape.of(GRAMMAR, Route.class, source, 0));
        ValueEditors.Editor[] built = new ValueEditors.Editor[1];
        interact(() -> built[0] = CallRowsView.editor(GRAMMAR, calls, ValueEditors.Context.none(), null, 0));
        return built[0];
    }

    private static List<Node> rows(ValueEditors.Editor editor) {
        return List.copyOf(editor.node().lookupAll(".call-row")).stream()
                .filter(node -> node.getParent() != null && node.getParent().getStyleClass().contains("call-rows-list"))
                .filter(node -> isOwn(editor, node))
                .toList();
    }

    /** A row of this editor, not of a chain nested in one of its arguments. */
    private static boolean isOwn(ValueEditors.Editor editor, Node row) {
        for (Node up = row.getParent(); up != null; up = up.getParent()) {
            if (up.getStyleClass().contains("call-rows")) return up == editor.node();
        }
        return false;
    }

    private static Button remove(ValueEditors.Editor editor, int row) {
        return (Button) rows(editor).get(row).lookupAll(".call-row-remove").stream().findFirst().orElseThrow();
    }

    private static void unfold(ValueEditors.Editor editor, int row) {
        Node toggle = rows(editor).get(row).lookup(".call-row-toggle");
        toggle.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, false, null));
    }

    private static List<String> labels(Node node) {
        List<String> texts = new ArrayList<>();
        for (Node label : node.lookupAll(".label")) {
            Optional.ofNullable(((Label) label).getText()).ifPresent(texts::add);
        }
        return texts;
    }
}
