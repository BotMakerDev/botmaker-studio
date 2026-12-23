// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * The page one parameter is on: its row, or the sentence that says why it has none, as wide as the phone. A row that
 * needs more is laid out at what it needs and shrunk inside the page, so the window is never larger than the phone.
 */
final class PickerPage {

    /** JavaFX's screen when there is none, fixed: a window past its edge fails to paint, and its drop-downs move. */
    private static final double SCREEN = 1000;

    private static final double EDGE = 12;

    private PickerPage() {}

    /** Shows {@code drawn}; on the FX thread. */
    static Stage show(BotRow.Drawn drawn, double width, double height) {
        return show(drawn.refusal().<Node>map(PickerPage::sentence).orElse(drawn.node()), width, height);
    }

    /** Shows {@code row}; a tablet taller than the screen gets a smaller page of its shape, drawn larger. */
    static Stage show(Node row, double width, double height) {
        double fits = fits(width, height);
        Stage stage = new Stage(StageStyle.UNDECORATED);
        stage.setScene(new Scene(new Shrunk(new Page(row)), width * fits, height * fits));
        stage.setX(0);
        stage.setY(0);
        stage.show();
        return stage;
    }

    /** Lays the page {@code stage} shows out at another size, everything in it kept as it is. */
    static void resize(Stage stage, double width, double height) {
        double fits = fits(width, height);
        stage.setWidth(width * fits);
        stage.setHeight(height * fits);
    }

    private static double fits(double width, double height) {
        return Math.min(1, SCREEN / Math.max(width, height));
    }

    private static Label sentence(String why) {
        Label label = new Label(why);
        label.setWrapText(true);
        label.setMinWidth(0);
        return label;
    }

    /** Lays its page out as wide as the page needs, and scales it to fill what there is. */
    private static final class Shrunk extends Region {

        private final Region page;
        private final Scale scale = new Scale(1, 1, 0, 0);

        Shrunk(Region page) {
            this.page = page;
            page.getTransforms().add(scale);
            getChildren().add(page);
        }

        @Override
        protected void layoutChildren() {
            double fits = Math.min(1, getWidth() / Math.max(1, Math.ceil(page.minWidth(-1))));
            scale.setX(fits);
            scale.setY(fits);
            page.resizeRelocate(0, 0, getWidth() / fits, getHeight() / fits);
        }
    }

    /** Scrolls down only, and says what width its row needs: a scroll pane by itself says it needs none. */
    private static final class Page extends ScrollPane {

        private final StackPane inside;

        Page(Node row) {
            inside = new StackPane(row);
            inside.setPadding(new Insets(EDGE));
            StackPane.setAlignment(row, Pos.TOP_LEFT);
            setContent(inside);
            // The phone's own page is around it: no frame of its own.
            setStyle("-fx-padding:0;-fx-background-insets:0;");
            setFitToWidth(true);
            setHbarPolicy(ScrollBarPolicy.NEVER);
        }

        @Override
        protected double computeMinWidth(double height) {
            return inside.minWidth(-1) + snappedLeftInset() + snappedRightInset();
        }
    }
}
