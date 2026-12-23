// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.studio.picker.PickerWindows.Hit;
import com.botmaker.studio.picker.PickerWindows.Picture;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A page and what it opens as one picture the size of a phone, each window told by a colour of its own. */
class PickerWindowsTest extends PickerFxTest {

    private static final int RED = 0xff0000;
    private static final int GREEN = 0x00ff00;
    private static final int BLUE = 0x0000ff;
    /** Red beneath a window that blocks, which darkens what it covers. */
    private static final int UNDER = 0x8c0000;

    private Picture draw() {
        // Two rounds: a window's size is settled by the layout after it shows.
        fx(windows::draw);
        return fx(windows::draw);
    }

    /** The middle of where {@code colour} shows in the picture; fails when it does not. */
    private static double[] middleOf(Picture picture, int colour) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(picture.jpeg()));
        assertEquals(picture.width(), image.getWidth());
        assertEquals(picture.height(), image.getHeight());
        long count = 0;
        double x = 0;
        double y = 0;
        for (int row = 0; row < image.getHeight(); row++) {
            for (int column = 0; column < image.getWidth(); column++) {
                if (near(image.getRGB(column, row), colour)) {
                    count++;
                    x += column;
                    y += row;
                }
            }
        }
        assertTrue(count > 50, count + " pixels of " + Integer.toHexString(colour));
        return new double[] {x / count, y / count};
    }

    private static boolean near(int rgb, int colour) {
        for (int shift : new int[] {0, 8, 16}) {
            if (Math.abs((rgb >> shift & 255) - (colour >> shift & 255)) > 40) return false;
        }
        return true;
    }

    private static Region box(String colour, double width, double height) {
        Region box = new Region();
        box.setMinSize(width, height);
        box.setMaxSize(width, height);
        box.setStyle("-fx-background-color:" + colour + ";");
        return box;
    }

    private Hit hit(double[] at) {
        return fx(() -> windows.at(at[0], at[1])).orElseThrow();
    }

    private Dialog<Object> dialog(Window owner, String title, String colour, double size) {
        Dialog<Object> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.getDialogPane().setContent(box(colour, size, size));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        dialog.show();
        return dialog;
    }

    @Test
    void aComboBoxesListIsInThePicture() throws IOException {
        ComboBox<String> box = new ComboBox<>();
        box.getItems().addAll("one", "two", "three");
        show(box("lime", 40, 40), box);
        interact(() -> {
            box.setCellFactory(list -> new ListCell<>() {
                {
                    setStyle("-fx-background-color:red;");
                }
            });
            box.show();
        });
        Picture picture = draw();
        Hit hit = hit(middleOf(picture, RED));
        assertTrue(hit.window() instanceof PopupWindow);
        assertTrue(middleOf(picture, RED)[1] > 60, "below its box");
        assertEquals(page, hit(middleOf(picture, GREEN)).window());
    }

    @Test
    void aDatePickersCalendarIsInThePicture() throws IOException {
        DatePicker day = new DatePicker(LocalDate.of(2026, 12, 22));
        day.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                setStyle("-fx-background-color:red;");
            }
        });
        show(day);
        interact(day::show);
        assertTrue(hit(middleOf(draw(), RED)).window() instanceof PopupWindow);
    }

    /** A menu opened at the picture's corner is moved inside it. */
    @Test
    void aMenuIsInThePictureWhole() throws IOException {
        Region corner = box("lime", 360, 640);
        show(corner);
        interact(() -> {
            MenuItem item = new MenuItem("Copy");
            item.setGraphic(box("red", 30, 30));
            new ContextMenu(item).show(corner, page.getX() + 350, page.getY() + 630);
        });
        double[] at = middleOf(draw(), RED);
        assertTrue(at[0] < 345 && at[1] < 625, at[0] + ", " + at[1]);
        assertTrue(hit(at).window() instanceof PopupWindow);
    }

    @Test
    void behindAnAlertNothingIsTouched() throws IOException {
        show(box("lime", 360, 60));
        double[] behind = middleOf(draw(), GREEN);
        assertEquals(page, hit(behind).window());
        interact(() -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "");
            alert.initOwner(page);
            alert.setTitle("Remove it?");
            alert.setGraphic(box("red", 40, 40));
            alert.show();
        });
        Picture picture = draw();
        assertNotEquals(page, hit(middleOf(picture, RED)).window());
        assertEquals(Optional.of("Remove it?"), picture.title());
        assertEquals(Optional.empty(), fx(() -> windows.at(behind[0], behind[1])));
    }

    /** A dialog opened from a dialog; back closes each, the newest first, and stops at the page. */
    @Test
    void backClosesTheWindowsInOrder() throws IOException {
        show(box("lime", 360, 60));
        AtomicReference<Dialog<Object>> first = new AtomicReference<>();
        interact(() -> {
            first.set(dialog(page, "First", "red", 200));
            ContextMenu menu = new ContextMenu(new MenuItem("Copy"));
            dialog(first.get().getDialogPane().getScene().getWindow(), "Second", "blue", 80);
            menu.show(Window.getWindows().getLast(), 10, 10);
        });
        Picture both = draw();
        middleOf(both, UNDER);
        assertNotEquals(page, hit(middleOf(both, BLUE)).window());
        assertEquals(Optional.of("Second"), both.title());

        assertTrue(fx(windows::back), "the menu");
        assertEquals(Optional.of("Second"), draw().title());
        assertTrue(fx(windows::back), "the second");
        assertEquals(Optional.of("First"), draw().title());
        assertTrue(first.get().isShowing());
        assertTrue(fx(windows::back), "the first");
        assertEquals(Optional.empty(), draw().title());
        assertFalse(fx(windows::back), "the page stays");
        assertTrue(page.isShowing());
    }

    /** A row 900 wide with its edges is shrunk whole, and what is dropped down from it opens under it. */
    @Test
    void aWideRowIsShrunkWhole() throws IOException {
        ComboBox<String> last = new ComboBox<>();
        last.getItems().addAll("one", "two");
        last.setCellFactory(list -> new ListCell<>() {
            {
                setStyle("-fx-background-color:blue;");
            }
        });
        Region red = box("red", 100, 100);
        showRow(new VBox(new HBox(box("lime", 776, 100), red), last), 360, 640);
        Picture picture = draw();
        assertEquals(360, picture.width());
        assertEquals(640, picture.height());
        double[] at = middleOf(picture, RED);
        assertEquals((12 + 776 + 50) * 0.4, at[0], 3);
        assertEquals((12 + 50) * 0.4, at[1], 3);
        Hit hit = hit(at);
        assertTrue(red.contains(red.sceneToLocal(hit.x(), hit.y())));
        assertTrue(page.getWidth() <= 360 && page.getHeight() <= 640, "the window stays the phone's size");

        interact(last::show);
        double[] list = middleOf(draw(), BLUE);
        assertTrue(list[1] > 50 && list[1] < 140, "under its box: " + list[1]);
    }

    /** JavaFX's own screen is 1000 tall with no screen: a taller phone's page is smaller, and its picture is not. */
    @Test
    void aTallPhoneGetsItsWholePicture() throws IOException {
        Region red = box("red", 100, 100);
        showRow(red, 800, 1250);
        Picture picture = draw();
        assertEquals(800, picture.width());
        assertEquals(1250, picture.height());
        assertTrue(page.getHeight() <= 1000);
        double[] at = middleOf(picture, RED);
        assertEquals(62 * 1.25, at[0], 3);
        Hit hit = hit(at);
        assertTrue(red.contains(red.sceneToLocal(hit.x(), hit.y())));

        interact(() -> dialog(page, "As large as its page", "blue", 200));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(draw().jpeg()));
        long across = IntStream.range(0, 800).filter(x -> near(image.getRGB(x, 610), BLUE)).count();
        assertEquals(250, across, 4);
    }

    /** A dialog too large for the phone is shrunk too, and a point of it is a point of its own scene. */
    @Test
    void aWideDialogIsShrunkWhole() throws IOException {
        show(box("lime", 360, 60));
        interact(() -> dialog(page, "Wide", "red", 700));
        Hit hit = hit(middleOf(draw(), RED));
        assertNotEquals(page, hit.window());
        assertTrue(hit.x() > 340 && hit.x() < 400, "the middle of 700 and its edges: " + hit.x());
    }

    @Test
    void aPasswordFieldHidesThePicture() {
        PasswordField word = new PasswordField();
        show(new Label("Name"), word);
        Picture hidden = draw();
        assertTrue(hidden.hidden());
        assertEquals(0, hidden.jpeg().length);
        interact(() -> word.setVisible(false));
        assertFalse(draw().hidden());
        interact(() -> {
            Dialog<Object> dialog = new Dialog<>();
            dialog.initOwner(page);
            dialog.getDialogPane().setContent(new VBox(new PasswordField()));
            dialog.show();
        });
        assertTrue(draw().hidden(), "in a window over the page");
    }

    /** A pane added just now has no children yet, and drawing it is what would show them. */
    @Test
    void aPasswordFieldAddedJustNowHidesThePicture() {
        VBox late = new VBox();
        show(late);
        assertFalse(draw().hidden());
        assertTrue(fx(() -> {
            late.getChildren().add(new ScrollPane(new VBox(new PasswordField())));
            return windows.draw();
        }).hidden());
    }

    /** What arrives late is asked for again with no touch; a page that stays the same, its caret too, never is. */
    @Test
    void whatChangesByItselfIsSentAgain() {
        Label list = new Label("Looking...");
        TextField typed = new TextField("ada");
        show(list, typed);
        interact(typed::requestFocus);
        draw();
        for (int look = 0; look < 8; look++) {
            assertEquals(Optional.empty(), fx(windows::drawIfChanged), "nothing changed");
            WaitForAsyncUtils.sleep(150, TimeUnit.MILLISECONDS);
        }
        assertTrue(fx(typed::isFocused));

        interact(() -> list.setText("Three devices"));
        assertTrue(fx(windows::drawIfChanged).isPresent());
        assertEquals(Optional.empty(), fx(windows::drawIfChanged), "once for one change");
    }

    /** A turned phone: the open menu closes, the dialog under it stays and is in the middle of the new picture. */
    @Test
    void aTurnKeepsADialogAndClosesAMenu() throws IOException {
        show(box("lime", 360, 60));
        interact(() -> {
            Dialog<Object> dialog = dialog(page, "First", "red", 100);
            new ContextMenu(new MenuItem("Copy")).show(dialog.getDialogPane().getScene().getWindow(), 10, 10);
        });
        draw();
        interact(() -> windows.resize(640, 360, 1));
        Picture turned = draw();
        assertEquals(640, turned.width());
        assertEquals(360, turned.height());
        assertEquals(Optional.of("First"), turned.title());
        assertEquals(320, middleOf(turned, RED)[0], 30);
        assertTrue(Window.getWindows().stream().noneMatch(PopupWindow.class::isInstance), "the menu is open");
        assertEquals(640, page.getScene().getRoot().getLayoutBounds().getWidth(), 0.5);
    }

    /** The phone asks again after a lost line: nothing moved, so the open menu stays. */
    @Test
    void theSameSizeAgainKeepsAMenu() throws IOException {
        show(box("lime", 360, 60));
        interact(() -> new ContextMenu(new MenuItem("Copy")).show(page, 10, 10));
        draw();
        interact(() -> windows.resize(360, 640, 1));
        assertTrue(fx(windows::drawIfChanged).isPresent(), "the phone has no picture yet");
        assertTrue(Window.getWindows().stream().anyMatch(PopupWindow.class::isInstance), "the menu closed");
    }

    /** Two of the picture's pixels to a point: the same places, twice the picture. */
    @Test
    void aSharperPhoneGetsMorePixels() throws IOException {
        show(box("red", 100, 100));
        windows = new PickerWindows(page, 360, 640, 2);
        Picture picture = draw();
        assertEquals(720, picture.width());
        assertEquals(1280, picture.height());
        assertEquals(100, middleOf(picture, RED)[0], 2);
        Parent root = page.getScene().getRoot();
        assertEquals(360, root.getLayoutBounds().getWidth(), 0.5);
    }

    @Test
    void aTurnedPhoneKeepsADialogInTheMiddleAndClosesAMenu() throws IOException {
        show(box("lime", 60, 60));
        AtomicReference<Dialog<Object>> asked = new AtomicReference<>();
        interact(() -> {
            asked.set(dialog(page, "Which one?", "blue", 80));
            new ContextMenu(new MenuItem("Copy")).show(asked.get().getDialogPane().getScene().getWindow(), 10, 10);
        });
        draw();

        interact(() -> windows.resize(640, 360, 2));
        Picture picture = draw();
        assertEquals(1280, picture.width());
        assertEquals(720, picture.height());
        assertEquals(640, middleOf(picture, BLUE)[0], 4);
        assertTrue(asked.get().isShowing());
        assertTrue(Window.getWindows().stream().noneMatch(PopupWindow.class::isInstance));

        interact(() -> windows.resize(1200, 600, 1));
        assertEquals(1200, draw().width());
        assertEquals(1000, page.getScene().getRoot().getLayoutBounds().getWidth(), 0.5);
    }
}
