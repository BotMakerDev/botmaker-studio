// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** A page as a phone 360 by 640 has it, and what it shows; every window is closed after each test. */
@Timeout(60)
abstract class PickerFxTest extends FxHeadlessTest {

    Stage page;
    PickerWindows windows;

    @Override
    public void start(Stage stage) {
    }

    /**
     * JavaFX loads its stylesheet when the first control is made, and a test making another meanwhile on its own thread
     * can wait for ever on a class that waits on its own.
     */
    @BeforeEach
    void loadControls() {
        interact(() -> {
            new TextField();
        });
    }

    @AfterEach
    void closeAll() {
        interact(() -> List.copyOf(Window.getWindows()).forEach(Window::hide));
    }

    /** Shows {@code content} as the page. */
    void show(Node... content) {
        interact(() -> {
            page = new Stage(StageStyle.UNDECORATED);
            page.setScene(new Scene(new VBox(content), 360, 640));
            page.show();
            windows = new PickerWindows(page, 360, 640, 1);
        });
    }

    /** Shows {@code row} as the page the program gives a parameter's row. */
    void showRow(Node row, double width, double height) {
        interact(() -> {
            page = PickerPage.show(row, width, height);
            windows = new PickerWindows(page, width, height, 1);
        });
    }

    <T> T fx(Supplier<T> asked) {
        AtomicReference<T> answer = new AtomicReference<>();
        interact(() -> answer.set(asked.get()));
        return answer.get();
    }

    /** The middle of what shows of {@code node} in the picture; fails when a finger cannot reach it. */
    double[] middle(Node node) {
        // Two rounds: a window's size is settled by the layout after it shows.
        fx(() -> windows.where(node));
        Rectangle2D at = fx(() -> windows.where(node)).orElseThrow();
        return new double[] {(at.getMinX() + at.getMaxX()) / 2, (at.getMinY() + at.getMaxY()) / 2};
    }
}
