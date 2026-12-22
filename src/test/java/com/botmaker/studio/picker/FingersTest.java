// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One finger on the picture, on JavaFX's own controls. */
class FingersTest extends PickerFxTest {

    private final AtomicInteger presses = new AtomicInteger();
    private final List<String> seen = new ArrayList<>();
    private Fingers fingers;

    private void ready() {
        fingers = new Fingers(windows);
    }

    private Button button(String text) {
        Button button = new Button(text);
        button.setMinSize(200, 60);
        button.setOnAction(pressed -> presses.incrementAndGet());
        return button;
    }

    private static ListView<String> list() {
        ListView<String> list = new ListView<>(FXCollections.observableArrayList(
                IntStream.range(0, 100).mapToObj(i -> "Line " + i).toList()));
        list.setMinHeight(300);
        list.setMaxHeight(300);
        return list;
    }

    private static Region box(double width, double height) {
        Region box = new Region();
        box.setMinSize(width, height);
        box.setMaxSize(width, height);
        return box;
    }

    private void tap(double[] at) {
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> fingers.up(at[0], at[1]));
    }

    /** Ten moves, as a phone sends them, and the finger still down. */
    private void drag(double[] from, double dx, double dy) {
        interact(() -> fingers.down(from[0], from[1]));
        for (int i = 1; i <= 10; i++) {
            double part = i / 10.0;
            interact(() -> fingers.move(from[0] + dx * part, from[1] + dy * part));
        }
    }

    private void swipe(double[] from, double dx, double dy) {
        drag(from, dx, dy);
        interact(() -> fingers.up(from[0] + dx, from[1] + dy));
    }

    private void rest(double[] at) {
        interact(() -> fingers.down(at[0], at[1]));
        WaitForAsyncUtils.sleep(800, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static int first(ListView<?> list) {
        return ((VirtualFlow<?>) list.lookup(".virtual-flow")).getFirstVisibleCell().getIndex();
    }

    private void records(Node node) {
        node.setOnMousePressed(event -> seen.add("press"));
        node.setOnMouseReleased(event -> seen.add("release"));
        node.setOnMouseClicked(event -> seen.add("click " + event.getClickCount()));
    }

    @Test
    void aTapPressesAButtonOnce() {
        Button button = button("Press");
        show(button);
        ready();
        tap(middle(button));
        assertEquals(1, presses.get());
        assertFalse(button.isArmed());
        assertFalse(button.isHover());
    }

    @Test
    void twoQuickTapsAreADoubleClickAndTwoFarApartAreNot() {
        Region box = box(300, 200);
        records(box);
        show(box);
        ready();
        double[] at = middle(box);
        tap(at);
        tap(at);
        tap(new double[] {at[0] + 100, at[1]});
        assertEquals(List.of("press", "release", "click 1", "press", "release", "click 2",
                "press", "release", "click 1"), seen);

        // Nor two with a swipe between them, which may have brought something else there.
        seen.clear();
        interact(() -> {
            fingers.down(at[0], at[1]);
            fingers.up(at[0], at[1]);
            fingers.down(at[0], at[1]);
            fingers.move(at[0], at[1] - 50);
            fingers.move(at[0], at[1]);
            fingers.up(at[0], at[1]);
            fingers.down(at[0], at[1]);
            fingers.up(at[0], at[1]);
        });
        assertEquals("click 1", seen.getLast());
    }

    @Test
    void aSwipeOnAListScrollsItAndSelectsNothing() {
        ListView<String> list = list();
        show(list);
        ready();
        swipe(middle(list), 0, -120);
        assertTrue(first(list) > 0, "first line " + first(list));
        assertEquals(-1, list.getSelectionModel().getSelectedIndex());
        tap(middle(list));
        assertTrue(list.getSelectionModel().getSelectedIndex() > 0);
    }

    @Test
    void aSwipeWhoseMovesWereLostStillScrolls() {
        ListView<String> list = list();
        show(list);
        ready();
        double[] at = middle(list);
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> fingers.up(at[0], at[1] - 120));
        assertTrue(first(list) > 0);
        assertEquals(-1, list.getSelectionModel().getSelectedIndex());
    }

    @Test
    void aSwipeOnASliderInAPageThatScrollsMovesTheSlider() {
        Slider slider = new Slider(0, 100, 50);
        slider.setMinWidth(300);
        ScrollPane pane = new ScrollPane(new VBox(slider, box(300, 2000)));
        pane.setMinHeight(400);
        show(pane);
        ready();
        swipe(middle(slider), 90, 40);
        assertTrue(slider.getValue() > 65, "slider " + slider.getValue());
        assertEquals(0, pane.getVvalue());
    }

    @Test
    void aNodeWithItsOwnDragHandlerGetsTheDrag() {
        Region map = box(300, 200);
        map.setOnMouseDragged(event -> seen.add("drag"));
        ScrollPane pane = new ScrollPane(new VBox(map, box(300, 2000)));
        pane.setMinHeight(400);
        show(pane);
        ready();
        swipe(middle(map), 0, -80);
        assertFalse(seen.isEmpty());
        assertEquals(0, pane.getVvalue());
    }

    @Test
    void thePageScrollsUnderAButtonAndTheButtonIsNotPressed() {
        Button button = button("Press");
        ScrollPane pane = new ScrollPane(new VBox(button, box(300, 2000)));
        pane.setMinHeight(400);
        show(pane);
        ready();
        swipe(middle(button), 0, -25);
        assertTrue(pane.getVvalue() > 0);
        assertEquals(0, presses.get());
    }

    @Test
    void aListAtItsEndHandsTheSwipeToThePage() {
        ListView<String> list = list();
        ScrollPane pane = new ScrollPane(new VBox(list, box(300, 2000)));
        pane.setMinHeight(400);
        show(pane);
        ready();
        interact(() -> list.scrollTo(99));
        swipe(middle(list), 0, -100);
        assertTrue(pane.getVvalue() > 0);
    }

    @Test
    void aRowDrawnSmallerScrollsAsFarAsTheFinger() {
        Region tall = box(700, 3000);
        ScrollPane pane = new ScrollPane(tall);
        pane.setMinSize(720, 600);
        pane.setMaxSize(720, 600);
        showRow(pane, 360, 640);
        ready();
        double[] at = middle(pane);
        double before = fx(() -> tall.localToScene(0, 0).getY());
        swipe(at, 0, -100);
        assertEquals(-100, fx(() -> tall.localToScene(0, 0).getY()) - before, 2);
    }

    @Test
    void aFingerThatLeavesAButtonDoesNotPressIt() {
        Button button = button("Press");
        show(button);
        ready();
        swipe(middle(button), 0, 200);
        assertEquals(0, presses.get());
        assertFalse(button.isArmed());

        // Back over it, it is.
        double[] at = middle(button);
        drag(at, 0, 200);
        interact(() -> fingers.move(at[0], at[1]));
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(1, presses.get());
    }

    @Test
    void aFingerThatRestsOpensTheMenuAndThenClicksNothing() {
        Button button = button("Press");
        ContextMenu menu = new ContextMenu(new MenuItem("One"), new MenuItem("Two"));
        button.setContextMenu(menu);
        show(button);
        ready();
        double[] at = middle(button);
        rest(at);
        assertTrue(menu.isShowing());
        interact(() -> fingers.up(at[0], at[1]));
        assertTrue(menu.isShowing());
        assertEquals(0, presses.get());
    }

    @Test
    void theMenuOfALineIsForThatLine() {
        ListView<String> list = list();
        list.setContextMenu(new ContextMenu(new MenuItem("Remove")));
        show(list);
        ready();
        double[] at = middle(list);
        rest(at);
        interact(() -> fingers.up(at[0], at[1]));
        assertTrue(list.getContextMenu().isShowing());
        assertTrue(list.getSelectionModel().getSelectedIndex() > 0);
    }

    @Test
    void aFingerThatRestsWhereThereIsNoMenuPressesAndCanThenDrag() {
        Region handle = box(300, 100);
        handle.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> seen.add("drag"));
        handle.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> seen.add("press"));
        ScrollPane pane = new ScrollPane(new VBox(handle, box(300, 2000)));
        pane.setMinHeight(400);
        show(pane);
        ready();
        double[] at = middle(handle);
        rest(at);
        assertEquals(List.of("press"), seen);
        interact(() -> fingers.move(at[0], at[1] + 40));
        interact(() -> fingers.up(at[0], at[1] + 40));
        assertEquals(List.of("press", "drag"), seen);
        assertEquals(0, pane.getVvalue());
    }

    @Test
    void aTapOutsideADropDownClosesItAndReachesNothingUnderIt() {
        ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList("One", "Two", "Three"));
        Button button = button("Press");
        VBox.setMargin(button, new Insets(300, 0, 0, 0));
        show(box, button);
        ready();
        double[] on = middle(box);
        double[] under = middle(button);
        tap(on);
        assertTrue(box.isShowing());
        tap(under);
        assertFalse(box.isShowing());
        assertEquals(0, presses.get());
        tap(under);
        assertEquals(1, presses.get());

        // On its own box too, and it opens again.
        tap(on);
        tap(on);
        assertFalse(box.isShowing());
        tap(on);
        assertTrue(box.isShowing());
        interact(() -> windows.back());
        assertFalse(box.isShowing());
    }

    @Test
    void aTapInAPopupClosesTheListOpenedFromIt() {
        ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList("One", "Two", "Three"));
        Region below = box(200, 200);
        records(below);
        Popup popup = fx(Popup::new);
        show(new Region());
        ready();
        interact(() -> {
            popup.setAutoHide(true);
            popup.getContent().add(new VBox(box, below));
            popup.show(page, 20, 20);
        });
        double[] under = middle(below);
        tap(middle(box));
        assertTrue(box.isShowing());
        tap(new double[] {under[0], under[1] + 80});
        assertFalse(box.isShowing());
        assertTrue(popup.isShowing());
        assertEquals(List.of(), seen);
    }

    @Test
    void aTapInAWindowClosedMeanwhileDoesNothing() {
        Button button = button("Press");
        show(new Region());
        ready();
        Popup popup = fx(Popup::new);
        interact(() -> {
            popup.getContent().add(button);
            popup.show(page, 20, 20);
        });
        double[] at = middle(button);
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> windows.back());
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(0, presses.get());
    }

    @Test
    void aFingerThatRestsOnATextOpensNoMenuOfJavaFx() {
        TextField text = new TextField("some text");
        show(text);
        ready();
        double[] at = middle(text);
        rest(at);
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(List.of(page), fx(windows::windows));
    }

    @Test
    void aMenuThatWaitsOnADialogIsNotAlsoATap() {
        Button button = button("Press");
        Alert alert = fx(() -> new Alert(Alert.AlertType.CONFIRMATION, "Sure?", ButtonType.OK));
        button.setOnContextMenuRequested(asked -> alert.showAndWait().ifPresent(answer -> seen.add("answered")));
        show(button);
        ready();
        interact(() -> alert.initOwner(page));
        double[] at = middle(button);
        rest(at);
        assertTrue(alert.isShowing());
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(0, presses.get());
        tap(middle(alert.getDialogPane().lookupButton(ButtonType.OK)));
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(List.of("answered"), seen);
        assertEquals(0, presses.get());
    }

    @Test
    void aTapOnALineOfADropDownPicksIt() {
        List<ListCell<String>> cells = new ArrayList<>();
        ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList("One", "Two", "Three"));
        box.setCellFactory(list -> {
            ListCell<String> cell = new ListCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(item);
                }
            };
            cells.add(cell);
            return cell;
        });
        show(box);
        ready();
        tap(middle(box));
        tap(middle(cells.stream().filter(cell -> "Two".equals(cell.getItem()) && cell.isVisible()
                && cell.getScene() != null).findFirst().orElseThrow()));
        assertEquals("Two", box.getValue());
        assertFalse(box.isShowing());
    }

    @Test
    void aTapBehindAnAlertDoesNothing() {
        Button button = button("Press");
        show(button);
        ready();
        double[] at = middle(button);
        Alert alert = fx(() -> new Alert(Alert.AlertType.CONFIRMATION, "Sure?", ButtonType.OK));
        interact(() -> {
            alert.initOwner(page);
            alert.show();
        });
        tap(at);
        assertEquals(0, presses.get());
        assertTrue(alert.isShowing());
        tap(middle(alert.getDialogPane().lookupButton(ButtonType.OK)));
        assertFalse(alert.isShowing());
    }

    @Test
    void aFingerDownWhileThePageIsReplacedIsReleasedWhereItPressed() {
        Region first = box(300, 100);
        records(first);
        Region second = box(300, 100);
        second.setOnMouseReleased(event -> seen.add("other"));
        second.setOnMouseClicked(event -> seen.add("other"));
        show(first);
        ready();
        double[] at = middle(first);
        rest(at);
        interact(() -> page.getScene().setRoot(new VBox(second)));
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(List.of("press", "release"), seen);

        // Replaced before the finger pressed anything, nothing is pressed.
        interact(() -> page.getScene().setRoot(new VBox(first)));
        seen.clear();
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> page.getScene().setRoot(new VBox(second)));
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(List.of(), seen);
    }

    @Test
    void aTapOnALineThatChangedMeanwhileSelectsNothing() {
        ListView<String> list = list();
        show(list);
        ready();
        double[] at = middle(list);
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> list.getItems().addFirst("A late line"));
        interact(() -> page.getScene().getRoot().layout());
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(-1, list.getSelectionModel().getSelectedIndex());
    }

    @Test
    void aLostFingerLetsGoWithoutAClick() {
        Button button = button("Press");
        ComboBox<String> box = new ComboBox<>(FXCollections.observableArrayList("One", "Two"));
        show(button, box);
        ready();
        rest(middle(button));
        assertTrue(button.isArmed());
        interact(() -> fingers.cancel());
        assertFalse(button.isArmed());
        assertFalse(button.isPressed());
        assertEquals(0, presses.get());

        rest(middle(box));
        interact(() -> fingers.cancel());
        assertFalse(box.isShowing());

        // Nor before it pressed anything.
        double[] at = middle(button);
        interact(() -> fingers.down(at[0], at[1]));
        interact(() -> fingers.cancel());
        interact(() -> fingers.up(at[0], at[1]));
        assertEquals(0, presses.get());
    }

    @Test
    void aSecondFingerLetsTheFirstGo() {
        Button button = button("Press");
        Region other = box(300, 100);
        records(other);
        show(button, other);
        ready();
        rest(middle(button));
        tap(middle(other));
        assertEquals(0, presses.get());
        assertFalse(button.isArmed());
        assertEquals(List.of("press", "release", "click 1"), seen);
    }

    @Test
    void aHandlerThatWaitsOnADialogLeavesTheFingersToIt() {
        Button button = new Button("Ask");
        button.setMinSize(200, 60);
        Alert alert = fx(() -> new Alert(Alert.AlertType.CONFIRMATION, "Sure?", ButtonType.OK));
        button.setOnAction(pressed -> alert.showAndWait().ifPresent(answer -> presses.incrementAndGet()));
        show(button);
        ready();
        interact(() -> alert.initOwner(page));
        double[] at = middle(button);
        // Not waited for: it is back only once the dialog is answered.
        Platform.runLater(() -> {
            fingers.down(at[0], at[1]);
            fingers.up(at[0], at[1]);
        });
        WaitForAsyncUtils.sleep(300, TimeUnit.MILLISECONDS);
        assertTrue(alert.isShowing());
        tap(middle(alert.getDialogPane().lookupButton(ButtonType.OK)));
        WaitForAsyncUtils.waitForFxEvents();
        assertFalse(alert.isShowing());
        assertEquals(1, presses.get());
    }

    @Test
    void whatIsClippedAwayOrLetsTheMouseThroughIsNotPressed() {
        Button button = button("Press");
        ListView<String> list = list();
        VBox column = new VBox(button, list);
        Rectangle glass = new Rectangle(360, 640, Color.TRANSPARENT);
        glass.setMouseTransparent(true);
        glass.setManaged(false);
        show(column, glass);
        ready();
        // The first line is now half out of the list, over the lower edge of the button.
        swipe(middle(list), 0, -12);
        double[] at = middle(button);
        tap(new double[] {at[0], at[1] + 26});
        assertEquals(1, presses.get());
        assertEquals(-1, list.getSelectionModel().getSelectedIndex());
    }

    @Test
    void aSwipeOnALongTextScrollsIt() {
        TextArea text = new TextArea("line\n".repeat(200));
        text.setMinHeight(200);
        show(text);
        ready();
        swipe(middle(text), 0, -80);
        assertTrue(text.getScrollTop() > 0);
        assertEquals("", text.getSelectedText());
    }
}
