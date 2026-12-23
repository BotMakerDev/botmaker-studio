// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.PasswordField;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.transform.Scale;
import javafx.stage.Modality;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A page and every window it opened as one picture, the size of a phone: a drop-down's list, a menu, a dialog. The
 * process shows nothing else, so every window that shows is the page's. All of it is the FX thread's.
 *
 * <p>Sizes and places are a phone's points; {@code scale} is how many of the picture's pixels make one.
 */
final class PickerWindows {

    private static final float QUALITY = 0.88f;

    /** A caret blinks for ever, so each blink would be a new picture; where typing goes is the phone's to show. */
    private static final String STILL = "data:text/css,.text-input%7B-fx-display-caret:false;%7D";

    /**
     * What is shown now.
     *
     * @param jpeg   empty while hidden
     * @param title  of the topmost dialog, whose title bar is not in the picture
     * @param hidden a password field shows, so there is no picture
     */
    record Picture(int width, int height, byte[] jpeg, Optional<String> title, boolean hidden) {}

    /** The picture last given; {@code pixels} null while hidden. */
    private record Given(int[] pixels, Optional<String> title) {}

    /** A point of a window's own scene. */
    record Hit(Window window, double x, double y) {

        /** What a mouse there would press. */
        Optional<Node> node() {
            return under(window.getScene().getRoot(), x, y);
        }
    }

    /** Where a window's content is in the picture, and its size there over the size it is laid out at. */
    private record Place(Window window, double x, double y, double shrink, double width, double height) {

        boolean holds(double px, double py) {
            return px >= x && py >= y && px < x + width * shrink && py < y + height * shrink;
        }

        Hit hit(double px, double py) {
            return new Hit(window, (px - x) / shrink, (py - y) / shrink);
        }
    }

    private final Stage page;
    private double width;
    private double height;
    private double scale;
    private boolean turning;
    /** Null before the first. */
    private Given given;

    /** Over {@code page}, which {@link PickerPage} shows, for a phone {@code width} by {@code height}. */
    PickerWindows(Stage page, double width, double height, double scale) {
        this.page = page;
        this.width = width;
        this.height = height;
        this.scale = scale;
    }

    /**
     * The phone was turned, or asks again after a lost line. In a turn a drop-down or a menu closes, since what it hangs
     * from moves; a dialog stays.
     */
    void resize(double width, double height, double scale) {
        if (width != this.width || height != this.height) {
            for (Window window : windows().reversed()) {
                if (window instanceof PopupWindow popup) close(popup);
            }
        }
        this.width = width;
        this.height = height;
        this.scale = scale;
        given = null;
        turning = true;
        Scene scene = page.getScene();
        scene.addPostLayoutPulseListener(new Runnable() {
            @Override
            public void run() {
                scene.removePostLayoutPulseListener(this);
                turning = false;
            }
        });
        PickerPage.resize(page, width, height);
        Platform.requestNextPulse();
    }

    /** Whether the page is still laid out at the size it had: a window takes a new one at the next pulse. */
    boolean turning() {
        return turning;
    }

    Picture draw() {
        given = null;
        return drawIfChanged().orElseThrow();
    }

    /** What shows, or nothing when it is what was last given. */
    Optional<Picture> drawIfChanged() {
        List<Place> places = places();
        Optional<BufferedImage> image = compose(places);
        Given now = new Given(image.map(PickerWindows::pixels).orElse(null), title(places));
        if (given != null && Arrays.equals(given.pixels(), now.pixels()) && given.title().equals(now.title())) {
            return Optional.empty();
        }
        given = now;
        return Optional.of(new Picture(pixels(width), pixels(height),
                image.map(PickerWindows::jpeg).orElse(new byte[0]), now.title(), image.isEmpty()));
    }

    /** The topmost window under a point of the picture; empty behind a window that blocks. */
    Optional<Hit> at(double x, double y) {
        for (Place place : places().reversed()) {
            if (place.holds(x, y)) return Optional.of(place.hit(x, y));
            if (blocks(place.window())) return Optional.empty();
        }
        return Optional.empty();
    }

    /** The same point in {@code window}'s scene, wherever it is: a finger may leave the window it pressed. */
    Optional<Hit> in(Window window, double x, double y) {
        return places().stream().filter(place -> place.window() == window).findFirst().map(place -> place.hit(x, y));
    }

    /**
     * Closes the drop-downs and menus that a press at a point lands outside of; false when there is none. A menu sees
     * to its own submenus: a press on another of its lines is for that line.
     */
    boolean dismiss(double x, double y) {
        List<PopupWindow> over = new ArrayList<>();
        for (Place place : places().reversed()) {
            if (place.holds(x, y)) {
                if (place.window() instanceof ContextMenu) return false;
                break;
            }
            if (place.window() instanceof PopupWindow popup && popup.isAutoHide()) over.add(popup);
            if (blocks(place.window())) break;
        }
        over.forEach(PickerWindows::close);
        return !over.isEmpty();
    }

    /** The roots of the windows a finger can reach: none under one that blocks. */
    List<Parent> touchable() {
        List<Parent> roots = new ArrayList<>();
        for (Place place : places().reversed()) {
            roots.addFirst(place.window().getScene().getRoot());
            if (blocks(place.window())) break;
        }
        return roots;
    }

    /**
     * Where the part of {@code node} that shows is in the picture; empty when none does, or when something else is in
     * front of its middle.
     */
    Optional<Rectangle2D> where(Node node) {
        for (Place place : places()) {
            if (node.getScene() != place.window().getScene()) continue;
            Bounds in = node.localToScene(node.getLayoutBounds());
            double left = Math.max(0, in.getMinX());
            double top = Math.max(0, in.getMinY());
            double right = Math.min(place.width(), in.getMaxX());
            double bottom = Math.min(place.height(), in.getMaxY());
            for (Node over = node.getParent(); over != null; over = over.getParent()) {
                if (over.getClip() == null) continue;
                Bounds clip = over.localToScene(over.getClip().getBoundsInParent());
                left = Math.max(left, clip.getMinX());
                top = Math.max(top, clip.getMinY());
                right = Math.min(right, clip.getMaxX());
                bottom = Math.min(bottom, clip.getMaxY());
            }
            if (right <= left || bottom <= top) return Optional.empty();
            Rectangle2D shown = new Rectangle2D(place.x() + left * place.shrink(), place.y() + top * place.shrink(),
                    (right - left) * place.shrink(), (bottom - top) * place.shrink());
            return at((shown.getMinX() + shown.getMaxX()) / 2, (shown.getMinY() + shown.getMaxY()) / 2)
                    .flatMap(Hit::node).filter(hit -> holds(node, hit)).map(hit -> shown);
        }
        return Optional.empty();
    }

    /** Whether a password field shows, so that nothing of these windows leaves the PC. */
    boolean hidden() {
        return hidden(places());
    }

    private static boolean hidden(List<Place> places) {
        return places.stream().anyMatch(place -> showing(place.window().getScene().getRoot())
                .anyMatch(PasswordField.class::isInstance));
    }

    /**
     * Closes the topmost window; false when only the page is left. A dialog is asked as its title bar's cross asks
     * it, so one that must be answered stays, as it does on the PC.
     */
    boolean back() {
        List<Window> windows = windows();
        if (windows.size() < 2) return false;
        if (windows.getLast() instanceof PopupWindow popup) close(popup);
        else Event.fireEvent(windows.getLast(), new WindowEvent(windows.getLast(), WindowEvent.WINDOW_CLOSE_REQUEST));
        return true;
    }

    /** Hidden and its opener told, as JavaFX does by itself: a drop-down's box would else still count as open. */
    static void close(PopupWindow popup) {
        popup.hide();
        if (popup.getOnAutoHide() != null) popup.getOnAutoHide().handle(new Event(popup, popup, Event.ANY));
    }

    /** Gives {@code window} the keyboard, without which its fields never hear that they got the focus or lost it. */
    static void focus(Window window) {
        Window stage = window;
        // A popup has the keyboard when the window it opened from has it.
        while (stage instanceof PopupWindow popup && popup.getOwnerWindow() != null) stage = popup.getOwnerWindow();
        if (!stage.isFocused()) stage.requestFocus();
    }

    // --- what is in a window ----------------------------------------------------------------------------------------

    /** The topmost node at a point of its scene, or nothing. */
    private static Optional<Node> under(Node node, double x, double y) {
        if (!node.isVisible() || node.isMouseTransparent() || node.isDisabled()) return Optional.empty();
        // A row scrolled out of sight still lies over what is above its list.
        Node clip = node.getClip();
        if (clip != null && !clip.contains(clip.parentToLocal(node.sceneToLocal(x, y)))) return Optional.empty();
        if (node instanceof Parent parent) {
            List<Node> topmostFirst = parent.getChildrenUnmodifiable().reversed().stream()
                    .sorted(Comparator.comparingDouble(Node::getViewOrder)).toList();
            for (Node child : topmostFirst) {
                Optional<Node> hit = under(child, x, y);
                if (hit.isPresent()) return hit;
            }
        }
        return node.contains(node.sceneToLocal(x, y)) ? Optional.of(node) : Optional.empty();
    }

    /** {@code node} and everything in it that is visible. */
    static Stream<Node> showing(Node node) {
        if (!node.isVisible()) return Stream.empty();
        return node instanceof Parent parent ? Stream.concat(Stream.of(node),
                parent.getChildrenUnmodifiable().stream().flatMap(PickerWindows::showing)) : Stream.of(node);
    }

    private static boolean holds(Node node, Node inside) {
        for (Node at = inside; at != null; at = at.getParent()) {
            if (at == node) return true;
        }
        return false;
    }

    // --- where each window is ---------------------------------------------------------------------------------------

    /** The windows that show, the lowest first; the page is always the first. */
    List<Window> windows() {
        List<Window> windows = new ArrayList<>(List.of(page));
        for (Window window : Window.getWindows()) {
            if (window != page && window.isShowing() && window.getScene() != null) windows.add(window);
        }
        return windows;
    }

    private List<Place> places() {
        List<Place> places = new ArrayList<>();
        for (Window window : windows()) {
            still(window.getScene());
            // What a pane holds is not among its children until it is laid out, and a password field must be seen.
            window.getScene().getRoot().applyCss();
            window.getScene().getRoot().layout();
            places.add(place(window, places));
        }
        return places;
    }

    private Place place(Window window, List<Place> under) {
        Scene scene = window.getScene();
        if (window == page) {
            return new Place(page, 0, 0, enlarged(), page.getWidth(), page.getHeight());
        }
        if (window instanceof PopupWindow popup) {
            // Its scene says 0 by 0 the first time it opens, so its content is asked.
            Bounds size = scene.getRoot().getBoundsInParent();
            Place owner = under.stream().filter(place -> place.window() == popup.getOwnerWindow()).findFirst()
                    .orElse(under.getFirst());
            Window over = owner.window();
            double shrink = Math.min(owner.shrink(), shrink(size.getWidth(), size.getHeight()));
            double x = owner.x() + (popup.getX() + scene.getX() - over.getX() - over.getScene().getX()) * owner.shrink();
            double y = owner.y() + (popup.getY() + scene.getY() - over.getY() - over.getScene().getY()) * owner.shrink();
            return new Place(popup, inside(x, width - size.getWidth() * shrink),
                    inside(y, height - size.getHeight() * shrink), shrink, size.getWidth(), size.getHeight());
        }
        // A dialog's place on the PC's screen means nothing here: it is in the middle.
        double shrink = shrink(scene.getWidth(), scene.getHeight());
        return new Place(window, (width - scene.getWidth() * shrink) / 2, (height - scene.getHeight() * shrink) / 2,
                shrink, scene.getWidth(), scene.getHeight());
    }

    /** How much larger than laid out everything is drawn: 1 but on a tablet, whose page is laid out smaller. */
    private double enlarged() {
        return width / page.getWidth();
    }

    private double shrink(double wide, double tall) {
        return Math.min(enlarged(),Math.min(width / Math.max(1, wide), height / Math.max(1, tall)));
    }

    private static double inside(double at, double most) {
        return Math.max(0, Math.min(at, most));
    }

    private static boolean blocks(Window window) {
        return window instanceof Stage stage && stage.getModality() != Modality.NONE;
    }

    private Optional<String> title(List<Place> places) {
        return places.reversed().stream().map(Place::window)
                .filter(window -> window instanceof Stage).findFirst()
                .filter(window -> window != page)
                .map(window -> ((Stage) window).getTitle()).filter(title -> !title.isBlank());
    }

    // --- the picture ------------------------------------------------------------------------------------------------

    /** Every window drawn over the one below, or empty while one shows a password field. */
    private Optional<BufferedImage> compose(List<Place> places) {
        if (hidden(places)) return Optional.empty();
        BufferedImage picture = new BufferedImage(pixels(width), pixels(height), BufferedImage.TYPE_INT_RGB);
        Graphics2D ink = picture.createGraphics();
        try {
            for (Place place : places) {
                // A window with no title bar over one of the same colour has no edge: what it blocks is darker.
                if (blocks(place.window())) {
                    ink.setComposite(AlphaComposite.SrcOver.derive(0.45f));
                    ink.setColor(java.awt.Color.BLACK);
                    ink.fillRect(0, 0, picture.getWidth(), picture.getHeight());
                    ink.setComposite(AlphaComposite.SrcOver);
                }
                BufferedImage window = snapshot(place);
                if (window != null) ink.drawImage(window, pixels(place.x()), pixels(place.y()), null);
            }
        } finally {
            ink.dispose();
        }
        return Optional.of(picture);
    }

    private BufferedImage snapshot(Place place) {
        double drawn = scale * place.shrink();
        int wide = (int) Math.ceil(place.width() * drawn);
        int tall = (int) Math.ceil(place.height() * drawn);
        if (wide < 1 || tall < 1) return null;
        SnapshotParameters how = new SnapshotParameters();
        how.setTransform(new Scale(drawn, drawn));
        how.setFill(place.window() == page && page.getScene().getFill() instanceof Color fill
                ? fill : Color.TRANSPARENT);
        how.setViewport(new Rectangle2D(0, 0, wide, tall));
        WritableImage image = place.window().getScene().getRoot().snapshot(how, null);
        BufferedImage copy = new BufferedImage(wide, tall, BufferedImage.TYPE_INT_ARGB);
        image.getPixelReader().getPixels(0, 0, Math.min(wide, (int) image.getWidth()),
                Math.min(tall, (int) image.getHeight()), PixelFormat.getIntArgbInstance(),
                pixels(copy), 0, wide);
        return copy;
    }

    private static void still(Scene scene) {
        if (!scene.getStylesheets().contains(STILL)) scene.getStylesheets().add(STILL);
    }

    private int pixels(double points) {
        return (int) Math.round(points * scale);
    }

    private static int[] pixels(BufferedImage image) {
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    private static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1 << 16);
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            ImageWriteParam how = writer.getDefaultWriteParam();
            how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            how.setCompressionQuality(QUALITY);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), how);
        } catch (IOException e) {
            throw new UncheckedIOException("The picture could not be written", e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
