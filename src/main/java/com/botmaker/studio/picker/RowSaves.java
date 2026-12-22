// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.studio.ui.app.params.ValueEditors;
import javafx.animation.PauseTransition;

import java.time.Duration;
import java.util.Optional;

/**
 * Keeps what is picked in one row: a while after the last touch, and when the row is left. Only a value the touches
 * changed is written, since an editor may spell what it was given otherwise and nobody picked that. All of it is the
 * FX thread's.
 */
final class RowSaves {

    /** How long nothing is touched before what is picked is written: a drag or a word is one change, not many. */
    static final Duration QUIET = Duration.ofMillis(400);

    /** Runs work later. */
    @FunctionalInterface
    interface Clock {

        /** On the FX thread. */
        Clock FX = (wait, work) -> {
            PauseTransition pause = new PauseTransition(javafx.util.Duration.millis(wait.toMillis()));
            pause.setOnFinished(done -> work.run());
            pause.play();
            return pause::stop;
        };

        /** Runs {@code work} once {@code wait} is over, unless the answer is run before. */
        Runnable after(Duration wait, Runnable work);
    }

    /** Told what became of a pick. */
    interface Told {

        void saved();

        /** @param why a sentence; what was picked is not kept */
        void refused(String why);

        /** The row was drawn again, since its value is not the one it showed: {@code row} takes its place. */
        void redrawn(BotRow.Drawn row);
    }

    private final BotRow bot;
    private final ParamKey parameter;
    private final Clock clock;
    private final Told told;
    private Optional<ValueEditors.Editor> editor;
    /** What the editor says with nothing picked since the value was drawn or written. */
    private Optional<JavaValue> kept;
    private boolean touched;
    private Runnable forget = () -> { };

    /** Over {@code row}, which {@code bot} has just drawn for {@code parameter} and nobody has touched. */
    RowSaves(BotRow bot, ParamKey parameter, BotRow.Drawn row, Clock clock, Told told) {
        this.bot = bot;
        this.parameter = parameter;
        this.clock = clock;
        this.told = told;
        show(row);
    }

    /** A finger or a typed text reached the row, or a window it opened. */
    void touched() {
        touched = true;
        forget.run();
        forget = clock.after(QUIET, () -> save().ifPresent(why -> {
            told.refused(why);
            // Kept as it is when only the write failed: the next touch, or leaving, tries again.
            if (!bot.current(parameter)) {
                BotRow.Drawn row = bot.draw(parameter);
                show(row);
                told.redrawn(row);
            }
        }));
    }

    /** Writes what was picked and not written yet; the row is not touched after. */
    void leave() {
        forget.run();
        save().ifPresent(told::refused);
        editor = Optional.empty();
        bot.left(parameter);
    }

    private void show(BotRow.Drawn row) {
        editor = row.editor();
        kept = read();
        touched = false;
    }

    /** Why what is picked could not be written; empty when it was, and when there is nothing to write. */
    private Optional<String> save() {
        if (!touched) return Optional.empty();
        Optional<JavaValue> picked = read();
        // An editor that says nothing holds what it cannot spell, such as a half-typed number.
        if (picked.isEmpty() || kept.filter(picked.get()::sameJava).isPresent()) return Optional.empty();
        Optional<String> refused = bot.save(parameter, picked.get());
        if (refused.isEmpty()) {
            kept = picked;
            told.saved();
        }
        return refused;
    }

    private Optional<JavaValue> read() {
        return editor.flatMap(shown -> shown.read().get());
    }
}
