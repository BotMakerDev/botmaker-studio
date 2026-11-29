// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio;

import com.botmaker.studio.plugin.FxWindows;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bot's windows hide with it and come back with it (plan 2026-11-29 phase 4); how a bot ends keeps its run. */
class ParkedWindowsTest extends FxHeadlessTest {

    private Stage shell;

    @Override
    public void start(Stage stage) {
        shell = stage;
        stage.setScene(new Scene(new Pane(), 200, 100));
        stage.show();
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(work.call());
            } catch (Exception e) {
                done.completeExceptionally(e);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }

    @Test
    void aPluginWindowHidesWithItsBot() throws Exception {
        Stage window = onFx(() -> {
            Stage other = new Stage();
            other.setScene(new Scene(new Pane(), 50, 50));
            other.show();
            return other;
        });
        ParkedWindows parked = onFx(() -> new ParkedWindows(shell));

        onFx(() -> {
            parked.leave();
            return null;
        });
        assertFalse(window.isShowing(), "left with its bot");
        assertTrue(shell.isShowing(), "the shell stays");

        onFx(() -> {
            parked.back();
            return null;
        });
        assertTrue(window.isShowing(), "back with its bot");
        onFx(() -> {
            window.close();
            return null;
        });
    }

    @Test
    void aWindowClosedWhileItsBotIsLeftStaysClosed() throws Exception {
        Stage window = onFx(() -> {
            Stage other = new Stage();
            other.setScene(new Scene(new Pane(), 50, 50));
            other.show();
            return other;
        });
        ParkedWindows parked = onFx(() -> new ParkedWindows(shell));
        onFx(() -> {
            parked.leave();
            // A rebind of its plugin closes it meanwhile: FxWindows forgets it is parked.
            FxWindows.OPEN.unpark(window);
            parked.back();
            return null;
        });

        assertFalse(window.isShowing());
    }

    @Test
    void aModalQuestionIsNeverHidden() throws Exception {
        Stage question = onFx(() -> {
            Stage other = new Stage();
            other.initModality(Modality.APPLICATION_MODAL);
            other.setScene(new Scene(new Pane(), 50, 50));
            other.show();
            return other;
        });
        ParkedWindows parked = onFx(() -> new ParkedWindows(shell));
        onFx(() -> {
            parked.leave();
            return null;
        });

        assertTrue(question.isShowing());
        onFx(() -> {
            question.close();
            return null;
        });
    }

    @Test
    void closingABotWhoseRunGoesKeepsTheRun() {
        List<String> steps = new ArrayList<>();
        ShellBot.end(() -> true, () -> steps.add("keep"), () -> steps.add("dispose"), () -> steps.add("close"));
        assertEquals(List.of("keep", "dispose", "close"), steps);

        steps.clear();
        ShellBot.end(() -> false, () -> steps.add("keep"), () -> steps.add("dispose"), () -> steps.add("close"));
        assertEquals(List.of("dispose", "close"), steps, "no run, nothing kept");
    }

    @Test
    void aWindowThatFailsToDisposeStillClosesItsProject() {
        List<String> steps = new ArrayList<>();
        try {
            ShellBot.end(() -> false, () -> {}, () -> {
                throw new IllegalStateException("dispose failed");
            }, () -> steps.add("close"));
        } catch (IllegalStateException expected) {
            // the failure is the caller's to see
        }
        assertEquals(List.of("close"), steps);
    }
}
