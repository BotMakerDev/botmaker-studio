// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.events.EventBus;
import com.botmaker.core.plugin.PluginHost.PluginBar;
import com.botmaker.plugin.host.PluginCoordinate;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every button the toolbar shows takes a click over its whole face, at any window width (2026-12-22): in a window
 * that was not full screen some did not.
 */
class TopBarFxTest extends FxHeadlessTest {

    private VBox content;
    private TopBar bar;

    @Override
    public void start(Stage stage) {
        ToolbarManager toolbar = new ToolbarManager(new EventBus(false), null);
        HBox edit = toolbar.createEditGroup();
        edit.getChildren().addFirst(new Button("G GoogleSignIn ▾"));
        List<Button> own = new ArrayList<>();
        for (String name : List.of("🧩 Plugins", "🎚 Parameters", "▤ Reports", "⟲ Versions", "🤖 Assistant",
                "📱 Pilot")) own.add(button(name));
        OverflowBar studioRow = new OverflowBar(5, 5, 1, HPos.CENTER, own.toArray(Node[]::new));
        List<Button> plugins = new ArrayList<>();
        for (String name : List.of("🎮 com.google.android.gms#google-sign-in", "📱 Emulators", "🗺 Screens",
                "🎯 Goals", "🖼 Pictures")) plugins.add(button(name));
        List<PluginBar> bars = List.of(new PluginBar(new PluginCoordinate("com.example", "sdk"), "BotMaker SDK",
                Path.of("sdk.jar"), List.of()));
        PluginTabs row = new PluginTabs(bars, new OverflowBar(5, 5, 2, HPos.LEFT, plugins.toArray(Node[]::new)),
                plugin -> { });
        VBox centre = new VBox(6, studioRow, row);
        centre.setMinWidth(0);
        ComboBox<String> theme = new ComboBox<>();
        theme.getItems().add("Default");
        theme.setValue("Default");
        bar = new TopBar(edit, centre, toolbar.createExecutionGroup(), new HBox(6, theme, new Button("G")));
        Region canvas = new Region();
        canvas.setPrefHeight(4000);
        canvas.setMinHeight(0);
        VBox.setVgrow(canvas, Priority.ALWAYS);
        VBox root = new VBox(bar, canvas);
        root.setMinHeight(0);
        // The headless screen is 1280 wide: a pane that lays nothing out holds the window's content at any width.
        content = root;
        Scene scene = new Scene(new Pane(root), 1200, 700);
        ThemedWindows.addStylesheet(scene);
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void everyShownButtonTakesAClickAtEveryWidth() {
        List<String> dead = new ArrayList<>();
        // From BotMakerStudio.MIN_WINDOW_WIDTH up, narrowing then widening: a height asked at the old width is stale.
        for (int width = 1900; width >= 900; width -= 20) dead.addAll(deadAt(width));
        for (int width = 900; width <= 1900; width += 140) dead.addAll(deadAt(width));
        assertEquals(List.of(), dead);
    }

    private List<String> deadAt(int width) {
        List<String> dead = new ArrayList<>();
        interact(() -> {
            // One pass, as a drag of the window's edge gets.
            content.resize(width, 700);
            content.applyCss();
            content.layout();
            for (ButtonBase each : shown(bar, new ArrayList<>())) {
                Bounds in = each.localToScene(each.getLayoutBounds());
                for (double x : new double[] {0.1, 0.5, 0.9}) {
                    for (double y : new double[] {0.2, 0.5, 0.8}) {
                        Point2D at = new Point2D(in.getMinX() + in.getWidth() * x, in.getMinY() + in.getHeight() * y);
                        Node hit = hit(at);
                        if (!within(hit, each)) {
                            dead.add(width + ": " + each.getText() + " at " + x + "," + y + " hits " + hit);
                        }
                    }
                }
            }
        });
        return dead;
    }

    /** The node a press at {@code at} goes to. */
    private Node hit(Point2D at) {
        return hit(content, content.sceneToLocal(at));
    }

    /** As the scene picks: the last child drawn first, nothing outside a clip, a region by its bounds. */
    private static Node hit(Node node, Point2D at) {
        if (!node.isVisible() || node.isMouseTransparent()) return null;
        if (node.getClip() != null && !node.getClip().contains(at)) return null;
        if (node instanceof Parent parent) {
            List<Node> children = parent.getChildrenUnmodifiable();
            for (int i = children.size() - 1; i >= 0; i--) {
                Node found = hit(children.get(i), children.get(i).parentToLocal(at));
                if (found != null) return found;
            }
        }
        return node.contains(at) ? node : null;
    }

    private static boolean within(Node node, Node ancestor) {
        for (Node n = node; n != null; n = n.getParent()) if (n == ancestor) return true;
        return false;
    }

    private static List<ButtonBase> shown(Parent parent, List<ButtonBase> out) {
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (!child.isVisible()) continue;
            if (child instanceof ButtonBase button) out.add(button);
            else if (child instanceof Parent inner) shown(inner, out);
        }
        return out;
    }

    private static Button button(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("toolbar-btn");
        return button;
    }
}
