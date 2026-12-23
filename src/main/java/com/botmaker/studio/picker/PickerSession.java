// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.CoreJson;
import com.botmaker.core.pilot.picker.PickerMessage;
import com.botmaker.core.pilot.picker.PickerMessage.Back;
import com.botmaker.core.pilot.picker.PickerMessage.Closed;
import com.botmaker.core.pilot.picker.PickerMessage.Finger;
import com.botmaker.core.pilot.picker.PickerMessage.FromProgram;
import com.botmaker.core.pilot.picker.PickerMessage.Leave;
import com.botmaker.core.pilot.picker.PickerMessage.Next;
import com.botmaker.core.pilot.picker.PickerMessage.Open;
import com.botmaker.core.pilot.picker.PickerMessage.Opened;
import com.botmaker.core.pilot.picker.PickerMessage.Page;
import com.botmaker.core.pilot.picker.PickerMessage.Picture;
import com.botmaker.core.pilot.picker.PickerMessage.Ping;
import com.botmaker.core.pilot.picker.PickerMessage.Pong;
import com.botmaker.core.pilot.picker.PickerMessage.Refused;
import com.botmaker.core.pilot.picker.PickerMessage.Said;
import com.botmaker.core.pilot.picker.PickerMessage.Saved;
import com.botmaker.core.pilot.picker.PickerMessage.Typed;
import com.botmaker.studio.ui.render.theme.BlockTheme;
import com.botmaker.studio.ui.render.theme.BlockTheme.ThemeType;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * One phone at one bot's parameters, a row at a time: what the core carries from it is done, and what shows is sent
 * when it is another picture and the phone has shown the last. All of it is the FX thread's.
 */
final class PickerSession {

    /** How often what shows is compared with what was sent, for a while after a touch and at any other time. */
    private static final Duration LOOK = Duration.millis(50);
    private static final int SELDOM = 10;
    private static final long LIVELY_NANOS = 1_000_000_000L;
    /** How much of a text that was not taken is said back: a phone shows it on a line or two. */
    private static final int SAID_LENGTH = 40;

    /** What the phone knows of a picture besides its pixels, in its points. */
    private record Facts(int picture, double width, double height, String title, boolean hidden,
                         List<TextFields.Field> fields) {}

    /** The row that shows and what a finger or a text does in it; replaced whole when the row is drawn again. */
    private record Shown(Stage page, PickerWindows windows, Fingers fingers, TextFields fields) {}

    private final BotRow bot;
    private final Consumer<FromProgram> out;
    private final Timeline looks = new Timeline(new KeyFrame(LOOK, tick -> tick()));
    private Page page;
    private ParamKey parameter;
    /** Null while no row shows. */
    private Shown shown;
    private RowSaves saves;
    private boolean wanted;
    private List<TextFields.Field> sent = List.of();
    private int pictures;
    /** The last id given to a field, from anywhere: the phone must not take another program's field for one it knew. */
    private int fields = ThreadLocalRandom.current().nextInt(1 << 30);
    private int ticks;
    private long touchedAt;

    PickerSession(BotRow bot, Consumer<FromProgram> out) {
        this.bot = bot;
        this.out = out;
        looks.setCycleCount(Animation.INDEFINITE);
    }

    void heard(PickerMessage message) {
        switch (message) {
            case Ping ignored -> out.accept(new Pong());
            case Open open -> open(open);
            default -> {
                if (shown != null) inRow(message);
            }
        }
    }

    private void inRow(PickerMessage message) {
        switch (message) {
            case Finger finger -> finger(finger);
            case Typed typed -> type(typed);
            case Back ignored -> {
                lively();
                if (!shown.windows().back()) closed();
            }
            case Leave ignored -> closed();
            case Next ignored -> {
                wanted = true;
                look();
            }
            default -> { }
        }
    }

    /** A text that went nowhere is told in words: the field shows what it did, so no new picture says it. */
    private void type(Typed typed) {
        touched();
        TextFields.Taken taken = shown.fields().type(typed.field(), typed.text());
        if (taken == TextFields.Taken.TAKEN) return;
        String text = typed.text();
        String start = text.length() > SAID_LENGTH ? text.substring(0, SAID_LENGTH) + "…" : text;
        out.accept(new Said("“" + start + "” was not " + (taken == TextFields.Taken.GONE
                ? "put in: its field is gone." : "accepted here.")));
    }

    private void open(Open open) {
        if (shown != null && open.parameter().equals(parameter) && open.page().dark() == page.dark()) {
            turn(open);
            return;
        }
        leave();
        out.accept(new Opened(open.number()));
        page = open.page();
        parameter = open.parameter();
        try {
            BlockTheme.showTheme(page.dark() ? ThemeType.DARK : ThemeType.DEFAULT);
            BotRow.Drawn row = bot.draw(parameter);
            show(row);
            saves = new RowSaves(bot, parameter, row, RowSaves.Clock.FX, told());
        } catch (RuntimeException | LinkageError e) {
            // A plugin's editor may throw; the phone has nothing to show then.
            e.printStackTrace();
            close();
            out.accept(new Refused("The computer could not draw it: " + PickerMain.sentence(e)));
            out.accept(new Closed());
            return;
        }
        wanted = true;
        lively();
        looks.play();
        look();
    }

    /** The same row at another size: it is not drawn again, which would lose a search, a scroll or an open dialog. */
    private void turn(Open open) {
        out.accept(new Opened(open.number()));
        page = open.page();
        shown.fingers().cancel();
        shown.windows().resize(page.width(), page.height(), page.scale());
        wanted = true;
        lively();   // the next looks find it at its new size
    }

    private RowSaves.Told told() {
        return new RowSaves.Told() {
            @Override
            public void saved() {
                out.accept(new Saved());
            }

            @Override
            public void refused(String why) {
                out.accept(new Refused(why));
            }

            @Override
            public void redrawn(BotRow.Drawn row) {
                close();
                show(row);
                lively();
            }
        };
    }

    private void show(BotRow.Drawn row) {
        Stage stage = PickerPage.show(row, page.width(), page.height());
        PickerWindows windows = new PickerWindows(stage, page.width(), page.height(), page.scale());
        shown = new Shown(stage, windows, new Fingers(windows), new TextFields(windows, () -> ++fields));
    }

    private void finger(Finger finger) {
        // Before the touch is done: a dialog it opens is waited for inside it, and other touches come meanwhile.
        touched();
        Fingers fingers = shown.fingers();
        switch (finger.move()) {
            case DOWN -> fingers.down(finger.x(), finger.y());
            case MOVE -> fingers.move(finger.x(), finger.y());
            case UP -> fingers.up(finger.x(), finger.y());
            case CANCEL -> fingers.cancel();
        }
    }

    private void touched() {
        lively();
        saves.touched();
        Platform.runLater(this::look);
    }

    private void lively() {
        touchedAt = System.nanoTime();
    }

    private void tick() {
        ticks++;
        if (ticks % SELDOM == 0 || System.nanoTime() - touchedAt < LIVELY_NANOS) look();
    }

    /** Sends what shows, when the phone waits for a picture and it is not the one it has. */
    private void look() {
        if (!wanted || shown == null || shown.windows().turning()) return;
        Optional<PickerWindows.Picture> changed = shown.windows().drawIfChanged();
        List<TextFields.Field> now = shown.fields().shown();
        // A text may change past what its field shows of it: the phone edits the text, not the pixels.
        if (changed.isEmpty() && now.equals(sent)) return;
        PickerWindows.Picture picture = changed.orElseGet(shown.windows()::draw);
        wanted = false;
        sent = now;
        Facts facts = new Facts(++pictures, page.width(), page.height(), picture.title().orElse(""),
                picture.hidden(), now);
        out.accept(new Picture(CoreJson.write(facts).getBytes(StandardCharsets.UTF_8), picture.jpeg()));
    }

    private void closed() {
        leave();
        out.accept(new Closed());
    }

    /** Writes what was picked, if anything was, and shows no row. A failure in it never keeps the next from opening. */
    void leave() {
        if (shown == null) return;
        looks.stop();
        wanted = false;
        try {
            saves.leave();
        } catch (RuntimeException | LinkageError e) {
            // A plugin's editor may throw when it is read.
            e.printStackTrace();
            out.accept(new Refused("What was picked was not saved: " + PickerMain.sentence(e)));
        }
        close();
    }

    /** The page and every window it opened, the topmost first: a dialog waited for ends before the one below. */
    private void close() {
        if (shown == null) return;
        shown.fingers().cancel();
        shown = null;
        List.copyOf(Window.getWindows()).reversed().forEach(Window::hide);
    }
}
