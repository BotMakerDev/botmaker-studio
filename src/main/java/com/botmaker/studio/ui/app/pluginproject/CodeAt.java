// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A plugin file shown read-only at one line (plan {@code 2026-12-19-plugin-project.md} phase 7): where the window jumps
 * for a step it does not edit. A plugin project has no block view, so its code is shown as text, the line selected.
 */
final class CodeAt {

    private CodeAt() {
    }

    /** Shows {@code file} with its line {@code line} (1-based) selected and scrolled to; a file that is gone says so. */
    static void show(Window owner, Path file, int line) {
        TextArea text = new TextArea();
        text.setEditable(false);
        text.setWrapText(false);
        text.setStyle("-fx-font-family: monospace;");
        try {
            text.setText(Files.readString(file));
        } catch (IOException e) {
            text.setText("Could not read " + file + ": " + e.getMessage());
        }
        int[] range = range(text.getText(), line);
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle(file.getFileName() + ":" + line);
        stage.setScene(ThemedWindows.scene(text, 820, 560));
        stage.show();
        // The caret is laid out only once shown: select then, which scrolls the line into view.
        Platform.runLater(() -> text.selectRange(range[0], range[1]));
    }

    /** The start and end offsets of the 1-based line {@code line} of {@code text}; the last line when past it. */
    static int[] range(String text, int line) {
        int start = 0;
        for (int at = 1; at < line; at++) {
            int next = text.indexOf('\n', start);
            if (next < 0) break;
            start = next + 1;
        }
        int end = text.indexOf('\n', start);
        return new int[]{start, end < 0 ? text.length() : end};
    }
}
