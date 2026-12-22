// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.studio.picker.PickerWindows.Hit;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Cell;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One finger on the picture, as the mouse events JavaFX's controls know. Nothing is pressed when the finger comes down,
 * since it may be a swipe: a tap presses when the finger comes up, a swipe over what scrolls scrolls it, any other is a
 * drag, and a finger that rests asks for the menu, or presses when there is none. All of it is the FX thread's.
 *
 * <p>Two limits. A node that takes its drags by {@code addEventHandler} cannot be told from one that takes none: inside
 * what scrolls, a swipe on it scrolls, unless the finger rests first. And no drag-and-drop starts, which only the
 * platform can carry.
 */
final class Fingers {

    /** How far a finger goes before it is a swipe. */
    private static final double SLOP = 8;

    /** How near the last tap a second one is a double click, and how soon after it. */
    private static final double SAME_SPOT = 24;
    private static final long TWICE_NANOS = 500_000_000L;

    private static final Duration REST = Duration.millis(500);

    private final PickerWindows windows;
    /** Null while no finger is down, or when it came down on nothing. */
    private Touch touch;
    /** The tap just before; {@link #NO_TAP} after anything else a finger did, as what lies there may have changed. */
    private Tap last = NO_TAP;

    private static final Tap NO_TAP = new Tap(0, 0, 0, 0);

    /** @param count of taps in a row, this one included; 0 for none */
    private record Tap(double x, double y, long nanos, int count) {}

    Fingers(PickerWindows windows) {
        this.windows = windows;
    }

    void down(double x, double y) {
        cancel();
        if (windows.dismiss(x, y)) {
            last = NO_TAP;
            return;
        }
        windows.at(x, y).ifPresent(hit -> hit.node().ifPresent(node -> {
            touch = new Touch(node, hit, x, y);
            touch.rest.playFromStart();
        }));
    }

    void move(double x, double y) {
        if (touch != null) touch.move(x, y);
    }

    void up(double x, double y) {
        if (touch == null) return;
        // Where it comes up may be all that is known of a swipe.
        touch.move(x, y);
        if (touch != null) touch.up();
    }

    /** The finger is lost, or a second one came: what it pressed is let go, and nothing is clicked. */
    void cancel() {
        if (touch != null) touch.cancel();
    }

    /** {@code ASKING} while a menu is asked for: whoever answers may wait on a dialog, and the finger come up. */
    private enum Doing { WAITING, ASKING, PRESSING, SCROLLING }

    /**
     * One finger from down to up. A handler may wait on a dialog it shows, and the next finger comes before that
     * handler is back; so each finger has its own, which is over before the last events of it are fired.
     */
    private final class Touch {

        final PauseTransition rest = new PauseTransition(REST);
        final Node held;
        final double fromX;
        final double fromY;
        final Optional<Cell<?>> row;
        final Object item;
        /** What the finger is over, of {@link #held} and what holds it. */
        final Set<Node> over = new HashSet<>();
        Doing doing = Doing.WAITING;
        Hit at;
        boolean still = true;
        int count = 1;
        Node scrolled;
        boolean sideways;

        Touch(Node held, Hit hit, double x, double y) {
            this.held = held;
            this.at = hit;
            this.fromX = x;
            this.fromY = y;
            this.row = row(held);
            this.item = row.map(Cell::getItem).orElse(null);
            // Not from the animation itself, where no dialog may be waited on.
            rest.setOnFinished(rested -> Platform.runLater(this::rested));
        }

        void move(double x, double y) {
            // The window may be gone: then it is where it last was.
            Hit now = windows.in(at.window(), x, y).orElse(at);
            still &= Math.hypot(x - fromX, y - fromY) < SLOP;
            if (!still) last = NO_TAP;
            if (doing == Doing.ASKING) return;
            if (doing == Doing.WAITING) {
                if (still) return;
                rest.stop();
                Optional<Node> scroller = scroller(held);
                if (scroller.isPresent()) {
                    doing = Doing.SCROLLING;
                    scrolled = scroller.get();
                    sideways = Math.abs(x - fromX) > Math.abs(y - fromY);
                } else if (!press()) {
                    return;
                }
            }
            if (now.equals(at)) return;
            Hit was = at;
            at = now;
            if (doing == Doing.SCROLLING) {
                scroll(was);
            } else {
                cross();
                mouse(held, MouseEvent.MOUSE_DRAGGED, MouseButton.PRIMARY);
            }
        }

        void up() {
            if (doing == Doing.WAITING) {
                long now = System.nanoTime();
                boolean again = now - last.nanos() < TWICE_NANOS
                        && Math.hypot(fromX - last.x(), fromY - last.y()) < SAME_SPOT;
                count = again ? last.count() + 1 : 1;
                last = new Tap(fromX, fromY, now, count);
                if (!press()) return;
            }
            boolean pressed = doing == Doing.PRESSING;
            end();
            if (!pressed) return;
            boolean click = over.contains(held) && held.getScene() != null;
            mouse(held, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY);
            if (click) mouse(held, MouseEvent.MOUSE_CLICKED, MouseButton.PRIMARY);
            leave();
        }

        /** Left before it is let go, which is what tells a button not to act. */
        void cancel() {
            boolean pressed = doing == Doing.PRESSING;
            end();
            last = NO_TAP;
            if (!pressed) return;
            leave();
            List<Window> before = windows.windows();
            mouse(held, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY);
            // A drop-down's box opens its list on any release.
            windows.windows().reversed().stream().filter(window -> !before.contains(window))
                    .filter(PopupWindow.class::isInstance).map(PopupWindow.class::cast).forEach(PickerWindows::close);
        }

        private void rested() {
            if (touch != this || doing != Doing.WAITING) return;
            last = NO_TAP;
            if (gone()) {
                end();
                return;
            }
            if (hasMenu()) {
                doing = Doing.ASKING;
                if (menu()) end();
            }
            if (touch == this) press();
        }

        /** Not JavaFX's own menu of a text, to cut and paste: the phone has a text box of its own for that. */
        private boolean hasMenu() {
            for (Node at = held; at != null; at = at.getParent()) {
                if (at instanceof TextInputControl text) {
                    return text.getContextMenu() != null || text.getOnContextMenuRequested() != null;
                }
            }
            return true;
        }

        /**
         * Asks for the menu here; true when a window opened. Only a row is pressed by the right button first, since
         * its menu acts on the row selected: anything else would take that press, and the one that follows, as two.
         */
        private boolean menu() {
            PickerWindows.focus(at.window());
            List<Window> before = windows.windows();
            if (row.isPresent()) mouse(held, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY);
            Scene scene = at.window().getScene();
            Event.fireEvent(held, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, at.x(), at.y(),
                    at.window().getX() + scene.getX() + at.x(), at.window().getY() + scene.getY() + at.y(), false, null));
            if (row.isPresent()) mouse(held, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY);
            return !before.containsAll(windows.windows());
        }

        /** False when what the finger came down on is no longer there, so that it presses nothing. */
        private boolean press() {
            if (gone()) {
                end();
                return false;
            }
            doing = Doing.PRESSING;
            PickerWindows.focus(at.window());
            cross();
            mouse(held, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY);
            // The press may have waited on a dialog, and the finger come up meanwhile.
            return touch == this;
        }

        /** Whether it left the page, its window closed, or a list that changed gave its line to another item. */
        private boolean gone() {
            return held.getScene() == null || !at.window().isShowing()
                    || row.isPresent() && !Objects.equals(item, row.get().getItem());
        }

        private void end() {
            rest.stop();
            if (touch == this) touch = null;
        }

        /** Tells what is held, and what holds it, that the finger came over it or left it. */
        private void cross() {
            if (held.getScene() == null) return;
            boolean inside = false;
            for (Node node = held; node != null; node = node.getParent()) {
                inside |= node.contains(node.sceneToLocal(at.x(), at.y()));
                if (inside && over.add(node)) mouse(node, MouseEvent.MOUSE_ENTERED_TARGET, MouseButton.NONE);
                if (!inside && over.remove(node)) mouse(node, MouseEvent.MOUSE_EXITED_TARGET, MouseButton.NONE);
            }
        }

        private void leave() {
            List<Node> left = List.copyOf(over);
            over.clear();
            left.forEach(node -> mouse(node, MouseEvent.MOUSE_EXITED_TARGET, MouseButton.NONE));
        }

        private void mouse(Node node, EventType<MouseEvent> type, MouseButton button) {
            boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
            Scene scene = at.window().getScene();
            Event.fireEvent(node, new MouseEvent(type, at.x(), at.y(), at.window().getX() + scene.getX() + at.x(),
                    at.window().getY() + scene.getY() + at.y(), button, button == MouseButton.NONE ? 0 : count,
                    false, false, false, false, down && button == MouseButton.PRIMARY, false,
                    down && button == MouseButton.SECONDARY, false, button == MouseButton.SECONDARY, still, null));
        }

        /** By how far the finger went over what scrolls, which may be drawn smaller than it is laid out. */
        private void scroll(Hit was) {
            Point2D from = scrolled.sceneToLocal(was.x(), was.y());
            Point2D to = scrolled.sceneToLocal(at.x(), at.y());
            double dx = sideways ? to.getX() - from.getX() : 0;
            double dy = sideways ? 0 : to.getY() - from.getY();
            Scene scene = at.window().getScene();
            Event.fireEvent(scrolled, new ScrollEvent(ScrollEvent.SCROLL, at.x(), at.y(),
                    at.window().getX() + scene.getX() + at.x(), at.window().getY() + scene.getY() + at.y(),
                    false, false, false, false, true, false, dx, dy, dx, dy,
                    ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        }
    }

    private static Optional<Cell<?>> row(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof Cell<?> cell) return Optional.of(cell);
        }
        return Optional.empty();
    }

    /**
     * What a swipe from {@code node} scrolls; empty when it is a drag. The nearest that takes one or the other decides.
     * A list's flow or a pane's viewport is what is told, never the row pressed: a list that scrolls hands it on.
     */
    private static Optional<Node> scroller(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof VirtualFlow<?>) return Optional.of(at);
            // Before its drag handler is asked for: it has one, for panning with a mouse.
            if (at.getParent() instanceof ScrollPane && at.getStyleClass().contains("viewport")) return Optional.of(at);
            if (at instanceof Slider || at instanceof ScrollBar || at instanceof TextInputControl
                    || at.getOnMouseDragged() != null) return Optional.empty();
        }
        return Optional.empty();
    }
}
