// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.plugin.UiPort;
import com.botmaker.plugin.api.Dialogs;
import com.botmaker.plugin.api.Theme;
import com.botmaker.studio.plugin.FxUi;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What a plugin's picker finds of a user interface when a phone is looking: Studio's look, dialogs over the newest
 * window, and no file chooser, which would open on a PC nobody is at.
 *
 * @param said told why a chooser did not open
 */
record PickerUi(Consumer<String> said) implements UiPort {

    static final String NO_FILES = "Files are chosen on the PC, in Studio.";

    @Override
    public Theme theme() {
        return FxUi.FOCUSED.theme();
    }

    @Override
    public Dialogs dialogs() {
        return new Dialogs() {
            @Override
            public Optional<Window> ownerWindow() {
                List<Window> shown = Window.getWindows().stream()
                        .filter(window -> window.isShowing() && !(window instanceof PopupWindow)).toList();
                return shown.isEmpty() ? Optional.empty() : Optional.of(shown.getLast());
            }

            @Override
            public Choice chooseProgram(Path initialDir) {
                return refused();
            }

            @Override
            public Choice chooseFile(String title, Path initialDir, String... extensions) {
                return refused();
            }

            @Override
            public Choice chooseDirectory(String title, Path initialDir) {
                return refused();
            }

            @Override
            public Choice saveFile(String title, Path initialDir, String fileName, String... extensions) {
                return refused();
            }
        };
    }

    /** Cancelled as if a chooser had been shown, so that the plugin opens none of its own instead. */
    private Dialogs.Choice refused() {
        said.accept(NO_FILES);
        return Dialogs.Choice.cancelled(true);
    }
}
