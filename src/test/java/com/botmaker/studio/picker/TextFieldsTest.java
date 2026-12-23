// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.studio.picker.TextFields.Field;
import com.botmaker.studio.picker.TextFields.Taken;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.converter.IntegerStringConverter;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the phone types, in JavaFX's own fields. */
class TextFieldsTest extends PickerFxTest {

    private static final String TEXT = "Été à 18 h";

    private final List<String> confirmed = new ArrayList<>();
    private final AtomicInteger ids = new AtomicInteger();
    private TextFields fields;

    private void showFields(Node... content) {
        show(content);
        fields = new TextFields(windows, ids::incrementAndGet);
        // What a spinner or an editable box shows is there from its first layout.
        fx(fields::shown);
    }

    private List<Field> shown() {
        return fx(fields::shown);
    }

    private Taken take(int id, String text) {
        return fx(() -> fields.type(id, text));
    }

    /** Whether the field took {@code text}. */
    private boolean type(int id, String text) {
        return take(id, text) == Taken.TAKEN;
    }

    private static Spinner<String> spinner() {
        Spinner<String> spinner = new Spinner<>(new SpinnerValueFactory.ListSpinnerValueFactory<>(
                FXCollections.observableArrayList("Hiver", TEXT)));
        spinner.setEditable(true);
        return spinner;
    }

    @Test
    void aTextArrivesWholeAndEachControlTakesIt() {
        TextField line = new TextField("before");
        line.setOnAction(event -> confirmed.add(line.getText()));
        TextArea lines = new TextArea();
        lines.setMaxHeight(80);
        Spinner<String> spinner = spinner();
        ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList("Hiver"));
        box.setEditable(true);
        showFields(line, lines, spinner, box);

        List<Field> shown = shown();
        assertEquals(4, shown.size());
        assertEquals(List.of(false, true, false, false), shown.stream().map(Field::lines).toList());
        assertEquals("before", shown.getFirst().text());
        for (Field field : shown) assertTrue(type(field.id(), TEXT));

        assertEquals(TEXT, line.getText());
        assertEquals(List.of(TEXT), confirmed);
        assertEquals(TEXT, lines.getText());
        assertEquals(TEXT, spinner.getValue());
        assertEquals(TEXT, box.getValue());
        assertEquals(shown.stream().map(Field::id).toList(), shown().stream().map(Field::id).toList());
        assertEquals(List.of(TEXT, TEXT, TEXT, TEXT), shown().stream().map(Field::text).toList());
    }

    @Test
    void whatTheFieldCannotReadGoesBack() {
        Spinner<Integer> number = new Spinner<>(0, 100, 7);
        number.setEditable(true);
        DatePicker day = new DatePicker(LocalDate.of(2026, 12, 22));
        showFields(number, day);
        List<Field> shown = shown();
        String written = shown.getLast().text();
        assertEquals(Taken.PUT_BACK, take(shown.getFirst().id(), "douze"));
        assertEquals(Taken.PUT_BACK, take(shown.getLast().id(), "demain"));
        assertEquals(7, number.getValue());
        assertEquals("7", number.getEditor().getText());
        assertEquals(LocalDate.of(2026, 12, 22), day.getValue());
        assertEquals(written, day.getEditor().getText());

        assertTrue(type(shown.getFirst().id(), "12"));
        assertEquals(12, number.getValue());
        assertTrue(type(shown.getFirst().id(), "12"), "the same again");
    }

    /** Another spelling of what the field holds was read, though the field shows nothing new. */
    @Test
    void theSameValueSpelledOtherwiseIsTaken() {
        Spinner<Integer> number = new Spinner<>(0, 100, 7);
        number.setEditable(true);
        TextField formatted = new TextField();
        formatted.setTextFormatter(new TextFormatter<>(new IntegerStringConverter(), 7));
        showFields(number, formatted);
        for (Field field : shown()) {
            assertTrue(type(field.id(), "007"));
            assertEquals(Taken.PUT_BACK, take(field.id(), "sept"));
        }
        assertEquals("7", number.getEditor().getText());
        assertEquals("7", formatted.getText());
    }

    /** A field that lets only some characters in throws nothing: the text just never arrives. */
    @Test
    void whatAFilterKeepsOutIsPutBack() {
        TextField digits = new TextField("12");
        digits.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().chars().allMatch(Character::isDigit) ? change : null));
        showFields(digits);
        assertEquals(Taken.PUT_BACK, take(shown().getFirst().id(), "abc"));
        assertEquals("12", digits.getText());
    }

    /** A field a plugin's own listener corrects has read the text, and holds another. */
    @Test
    void whatTheFieldCorrectsIsTaken() {
        TextField upper = new TextField("NORTH");
        upper.textProperty().addListener((seen, was, is) -> upper.setText(is.toUpperCase(Locale.ROOT)));
        showFields(upper);
        assertTrue(type(shown().getFirst().id(), "south"));
        assertEquals("SOUTH", upper.getText());
    }

    @Test
    void aFieldThatSavesWhenItIsLeftIsLeft() {
        TextArea lines = new TextArea();
        lines.focusedProperty().addListener((seen, was, is) -> {
            if (!is) confirmed.add(lines.getText());
        });
        showFields(lines);
        assertTrue(type(shown().getFirst().id(), TEXT));
        assertEquals(List.of(TEXT), confirmed);
    }

    @Test
    void aFieldInAPopupIsConfirmed() {
        showFields(new Region());
        TextArea lines = new TextArea();
        lines.setMaxSize(200, 80);
        lines.focusedProperty().addListener((seen, was, is) -> {
            if (!is) confirmed.add(lines.getText());
        });
        Popup popup = fx(Popup::new);
        interact(() -> {
            popup.getContent().add(lines);
            popup.show(page, 20, 20);
        });
        fx(fields::shown);
        assertTrue(type(shown().getFirst().id(), TEXT));
        assertEquals(List.of(TEXT), confirmed);
        assertTrue(popup.isShowing());
    }

    @Test
    void aDialogWhoseDefaultButtonIsOkStaysOpen() {
        showFields(new Region());
        TextField name = new TextField();
        name.setOnAction(event -> confirmed.add(name.getText()));
        Dialog<ButtonType> dialog = fx(Dialog::new);
        interact(() -> {
            dialog.initOwner(page);
            dialog.getDialogPane().setContent(name);
            dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
            dialog.show();
        });
        assertTrue(((Button) dialog.getDialogPane().lookupButton(ButtonType.OK)).isDefaultButton());
        fx(fields::shown);
        assertTrue(type(shown().getFirst().id(), TEXT));
        assertEquals(TEXT, name.getText());
        assertEquals(List.of(TEXT), confirmed);
        assertTrue(dialog.isShowing());
    }

    @Test
    void aFieldThatCannotBeWrittenIsNotListed() {
        TextField disabled = new TextField();
        disabled.setDisable(true);
        VBox off = new VBox(new TextField());
        off.setDisable(true);
        TextField read = new TextField("read only");
        read.setEditable(false);
        TextField gone = new TextField();
        gone.setVisible(false);
        TextField usual = new TextField("usual");
        showFields(disabled, off, read, gone, usual);
        List<Field> shown = shown();
        assertEquals(List.of("usual"), shown.stream().map(Field::text).toList());

        Alert alert = fx(() -> new Alert(Alert.AlertType.INFORMATION, "Read this first", ButtonType.OK));
        interact(() -> {
            alert.initOwner(page);
            alert.show();
        });
        assertEquals(List.of(), shown());
        assertFalse(type(shown.getFirst().id(), TEXT));
        assertEquals("usual", usual.getText());
    }

    @Test
    void aFieldScrolledOutOfSightIsNotListedButStillTakesItsText() {
        TextField top = new TextField();
        Region space = new Region();
        space.setMinSize(200, 2000);
        ScrollPane pane = new ScrollPane(new VBox(top, space, new TextField()));
        pane.setMinHeight(300);
        pane.setMaxHeight(300);
        showFields(pane);
        List<Field> shown = shown();
        assertEquals(1, shown.size());
        interact(() -> pane.setVvalue(0.5));
        assertEquals(List.of(), shown());
        assertTrue(type(shown.getFirst().id(), TEXT));
        assertEquals(TEXT, top.getText());
    }

    @Test
    void aFieldIsWhereThePictureShowsIt() {
        Region space = new Region();
        space.setMinSize(720, 100);
        TextField wide = new TextField();
        wide.setMinSize(400, 40);
        wide.setMaxSize(400, 40);
        showRow(new VBox(space, wide), 372, 640);
        fields = new TextFields(windows, ids::incrementAndGet);
        fx(fields::shown);
        Field field = shown().getFirst();
        // The row and its two edges are 744 wide, so all of it is drawn at half its size.
        assertEquals(6, field.x(), 1);
        assertEquals(56, field.y(), 1);
        assertEquals(200, field.width(), 1);
        assertEquals(20, field.height(), 1);
    }

    @Test
    void aFieldThatIsGoneAnswersFalse() {
        TextField field = new TextField();
        VBox around = new VBox(field);
        showFields(around);
        int id = shown().getFirst().id();
        assertFalse(type(id + 1, TEXT));
        interact(() -> around.getChildren().clear());
        assertFalse(type(id, TEXT));
        assertEquals("", field.getText());
    }

    @Test
    void nothingIsReadNearAPassword() {
        PasswordField password = new PasswordField();
        TextField name = new TextField("someone");
        showFields(name, password);
        assertEquals(List.of(), shown());
        interact(() -> password.setVisible(false));
        assertEquals(List.of("someone"), shown().stream().map(Field::text).toList());
    }
}
