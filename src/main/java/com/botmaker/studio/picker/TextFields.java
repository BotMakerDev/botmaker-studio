// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.util.StringConverter;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * The text fields of the picture. The phone opens a text box of its own over one and sends the text whole, since keys
 * sent one by one arrive over a text the phone's keyboard already changed. All of it is the FX thread's.
 */
final class TextFields {

    /**
     * A field that shows, where it is in the picture.
     *
     * @param id    the same for as long as the field lives
     * @param lines whether it takes more than one line
     */
    record Field(int id, double x, double y, double width, double height, String text, boolean lines) {}

    /** What became of a typed text. */
    enum Taken {
        TAKEN,
        /** The field could not read it and holds what it held: nothing the phone would see changed. */
        PUT_BACK,
        GONE
    }

    private final PickerWindows windows;
    private final Map<TextInputControl, Integer> ids = new WeakHashMap<>();
    private final IntSupplier next;

    /** @param next an id never given before: a text on its way to a row drawn again must not reach another field */
    TextFields(PickerWindows windows, IntSupplier next) {
        this.windows = windows;
        this.next = next;
    }

    /** Those a tap would reach and that take a text; none while the picture is hidden. */
    List<Field> shown() {
        if (windows.hidden()) return List.of();
        return writable().flatMap(field -> windows.where(field).map(at -> new Field(
                ids.computeIfAbsent(field, added -> next.getAsInt()), at.getMinX(), at.getMinY(), at.getWidth(),
                at.getHeight(), field.getText() == null ? "" : field.getText(), field instanceof TextArea)).stream()).toList();
    }

    /**
     * Puts the whole text in the field, confirms it as Enter in that field would, and leaves the field, which is what
     * confirms a text area. No default button is pressed. A field only scrolled out of sight still takes it.
     */
    Taken type(int id, String text) {
        TextInputControl field = writable().filter(one -> Integer.valueOf(id).equals(ids.get(one)))
                .findFirst().orElse(null);
        if (field == null) return Taken.GONE;
        String before = field.getText();
        PickerWindows.focus(field.getScene().getWindow());
        field.requestFocus();
        field.setText(text);
        confirm(field);
        if (field.getScene() != null) field.getScene().getRoot().requestFocus();
        // Compared as the field spells them: 007 over a 7 changes nothing, and was read all the same.
        UnaryOperator<String> spelling = converter(field).map(TextFields::spelling).orElse(UnaryOperator.identity());
        String asked = spelling.apply(text);
        String was = spelling.apply(before);
        boolean kept = asked != null && (asked.equals(was) || !Objects.equals(was, spelling.apply(field.getText())));
        return kept ? Taken.TAKEN : Taken.PUT_BACK;
    }

    /** What the field, or the control it is the editor of, reads a text with; empty for one that takes any. */
    private static Optional<StringConverter<?>> converter(TextInputControl field) {
        if (field.getTextFormatter() != null) return Optional.ofNullable(field.getTextFormatter().getValueConverter());
        for (Node at = field.getParent(); at != null; at = at.getParent()) {
            if (at instanceof Spinner<?> spinner && spinner.getEditor() == field) {
                return Optional.ofNullable(spinner.getValueFactory()).map(SpinnerValueFactory::getConverter);
            }
            if (at instanceof ComboBox<?> box && box.getEditor() == field) return Optional.ofNullable(box.getConverter());
            if (at instanceof DatePicker day && day.getEditor() == field) return Optional.ofNullable(day.getConverter());
        }
        return Optional.empty();
    }

    /** How {@code converter} writes what it reads in a text; null for one it cannot read. */
    private static <T> UnaryOperator<String> spelling(StringConverter<T> converter) {
        return text -> {
            try {
                return Objects.toString(converter.toString(converter.fromString(text)), "");
            } catch (RuntimeException unreadable) {
                return null;
            }
        };
    }

    private Stream<TextInputControl> writable() {
        return windows.touchable().stream().flatMap(PickerWindows::showing)
                .filter(TextInputControl.class::isInstance).map(TextInputControl.class::cast)
                .filter(field -> field.isEditable() && !field.isDisabled() && !(field instanceof PasswordField));
    }

    private static void confirm(TextInputControl field) {
        field.commitValue();
        // A spinner reads its field on the field's own action; these two only on the Enter key.
        for (Node at = field.getParent(); at != null; at = at.getParent()) {
            if (at instanceof ComboBox<?> box && box.getEditor() == field) {
                read(box::commitValue, box::cancelEdit);
                break;
            }
            if (at instanceof DatePicker day && day.getEditor() == field) {
                read(day::commitValue, day::cancelEdit);
                break;
            }
        }
        if (field instanceof TextField) {
            // What a spinner's own converter refuses, leaving the field puts back.
            read(() -> field.fireEvent(new ActionEvent(field, field)), () -> { });
        }
    }

    /** {@code commit}, whose converter throws at a text it cannot read. */
    private static void read(Runnable commit, Runnable restore) {
        try {
            commit.run();
        } catch (RuntimeException unreadable) {
            restore.run();
        }
    }
}
