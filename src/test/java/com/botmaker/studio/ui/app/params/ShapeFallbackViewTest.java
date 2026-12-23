// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.event.ActionEvent;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** The field of a text no plugin draws: what confirming it writes. */
class ShapeFallbackViewTest extends FxHeadlessTest {

    @Test
    void a_text_confirmed_as_it_was_writes_nothing() {
        assertEquals(Optional.empty(), confirmed("\"gold\"", "gold"));
        // A field holds one line; the text has two, and is not made one by being looked at.
        assertEquals(Optional.empty(), confirmed("\"two\\nlines\"", null));
    }

    @Test
    void a_text_typed_is_written_as_typed() {
        assertEquals(Optional.of("\"silver\""), confirmed("\"gold\"", "silver"));
    }

    /** Whoever keeps the value may have refused it the first time. */
    @Test
    void a_text_confirmed_again_is_given_again() {
        List<String> given = new ArrayList<>();
        interact(() -> {
            ValueEditors.Editor editor = ShapeFallbackView.editor(ValueGrammar.empty(), String.class, "\"gold\"",
                    ValueEditors.Context.none(), value -> given.add(value.source()), 0);
            TextField field = assertInstanceOf(TextField.class, editor.node());
            field.setText("silver");
            field.fireEvent(new ActionEvent());
            field.fireEvent(new ActionEvent());
            field.setText("gold");
            field.fireEvent(new ActionEvent());
        });
        assertEquals(List.of("\"silver\"", "\"silver\"", "\"gold\""), given);
    }

    /** What is written once {@code typed}, or nothing when null, is in the field and Enter is pressed. */
    private Optional<String> confirmed(String source, String typed) {
        ValueEditors.Editor[] built = new ValueEditors.Editor[1];
        interact(() -> {
            built[0] = ShapeFallbackView.editor(ValueGrammar.empty(), String.class, source,
                    ValueEditors.Context.none(), null, 0);
            TextField field = assertInstanceOf(TextField.class, built[0].node());
            if (typed != null) field.setText(typed);
            field.fireEvent(new ActionEvent());
        });
        return built[0].read().get().map(JavaValue::source);
    }
}
