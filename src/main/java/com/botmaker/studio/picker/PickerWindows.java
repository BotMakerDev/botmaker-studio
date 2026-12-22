// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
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
import javafx.util.Duration;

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
import java.util.List;
import java.util.Optional;

/**
 * A page and every window it opened as one picture, the size of a phone: a drop-down's list, a menu, a dialog. The
 * process shows nothing else, so every window that shows is the page's. All of it is the FX thread's.
 *
 * <p>Sizes and places are a phone's points; {@code scale} is how many of the picture's pixels make one.
 */
final class PickerWindows {

    /** How often what shows is compared with what was sent, when nobody touches it: a list that arrives late. */
    private static final Duration LOOK_AGAIN = Duration.millis(500);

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

    /** A point of a window's own scene. */
    record Hit(Window window, double x, double y) {}

    /** Where a window's content is in the picture, and its size there over the size it is laid out at. */
    private record Place(Window window, double x, double y, double shrink, double width, double height) {

        boolean holds(double px, double py) {
            return px >= x && py >= y && px < x + width * shrink && py < y + height * shrink;
        }
    }

    private final Stage page;
    private final double width;
    private final double height;
    private final double scale;
    /** What {@link #draw} last gave, for {@link #changed}; null before the first and while hidden. */
    private int[] sent;

    /** Over {@code page}, which {@link PickerPage} shows, for a phone {@code width} by {@code height}. */
    PickerWindows(Stage page, double width, double height, double scale) {
        this.page = page;
        this.width = width;
        this.height = height;
        this.scale = scale;
    }

    Picture draw() {
        List<Place> places = places();
        Optional<BufferedImage> image = compose(places);
        sent = image.map(PickerWindows::pixels).orElse(null);
        return new Picture(pixels(width), pixels(height), image.map(PickerWindows::jpeg).orElse(new byte[0]),
                title(places), image.isEmpty());
    }

    /** Whether what shows is no longer what {@link #draw} last gave. */
    boolean changed() {
        return !Arrays.equals(sent, compose(places()).map(PickerWindows::pixels).orElse(null));
    }

    /** Runs {@code again} whenever what shows changed with no touch, until the answer is stopped. */
    Animation watch(Runnable again) {
        Timeline watch = new Timeline(new KeyFrame(LOOK_AGAIN, tick -> {
            if (changed()) again.run();
        }));
        watch.setCycleCount(Animation.INDEFINITE);
        watch.play();
        return watch;
    }

    /** The topmost window under a point of the picture; empty behind a window that blocks. */
    Optional<Hit> at(double x, double y) {
        for (Place place : places().reversed()) {
            if (place.holds(x, y)) {
                return Optional.of(new Hit(place.window(), (x - place.x()) / place.shrink(),
                        (y - place.y()) / place.shrink()));
            }
            if (blocks(place.window())) return Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Closes the topmost window; false when only the page is left. A dialog is asked as its title bar's cross asks
     * it, so one that must be answered stays, as it does on the PC.
     */
    boolean back() {
        List<Window> windows = windows();
        if (windows.size() < 2) return false;
        if (windows.getLast() instanceof PopupWindow popup) popup.hide();
        else Event.fireEvent(windows.getLast(), new WindowEvent(windows.getLast(), WindowEvent.WINDOW_CLOSE_REQUEST));
        return true;
    }

    // --- where each window is ---------------------------------------------------------------------------------------

    /** The windows that show, the lowest first; the page is always the first. */
    private List<Window> windows() {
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
        if (places.stream().anyMatch(place -> showsPassword(place.window().getScene().getRoot()))) {
            return Optional.empty();
        }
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

    private static boolean showsPassword(Node node) {
        if (!node.isVisible()) return false;
        return node instanceof PasswordField || node instanceof Parent parent
                && parent.getChildrenUnmodifiable().stream().anyMatch(PickerWindows::showsPassword);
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
