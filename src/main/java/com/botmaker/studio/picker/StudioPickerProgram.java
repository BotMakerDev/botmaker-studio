// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.pilot.picker.PickerProgram;

import java.util.List;

/** Studio's own widgets as the program a core starts to draw a parameter for a phone. */
public final class StudioPickerProgram implements PickerProgram {

    @Override
    public String mainClass() {
        return PickerMain.class.getName();
    }

    /** No screen, and a JVM made to start fast and stay small: it lives for one pick. */
    @Override
    public List<String> options() {
        return List.of("-Dglass.platform=Headless", "-Dprism.order=sw", "--sun-misc-unsafe-memory-access=allow",
                "-Xmx256m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1");
    }
}
