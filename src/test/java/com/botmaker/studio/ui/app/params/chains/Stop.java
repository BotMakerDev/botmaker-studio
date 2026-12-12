// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params.chains;

import java.util.Objects;

/** A stop of a {@link Route}, built by its factory; a bot's constant of it is held by its name. */
public final class Stop {

    private final String name;

    private Stop(String name) {
        this.name = name;
    }

    public static Stop of(String name) {
        return new Stop(name);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Stop stop && Objects.equals(stop.name, name);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(name);
    }
}
