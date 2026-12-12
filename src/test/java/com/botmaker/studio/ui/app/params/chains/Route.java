// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params.chains;

import com.botmaker.bot.chains.Chains;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** A plugin's chain as the value editor meets one, woven at {@code process-test-classes}: no mark, no declaration. */
public final class Route {

    private final String name;
    private final List<Stop> stops;
    private final int waits;
    private final Route next;
    private final boolean checked;

    private Route(String name, List<Stop> stops, int waits, Route next, boolean checked) {
        this.name = name;
        this.stops = stops == null ? List.of() : List.copyOf(stops); // a constant's $named value holds no stops
        this.waits = waits;
        this.next = next;
        this.checked = checked;
    }

    public static Route start(String name) {
        return new Route(name, List.of(), 0, null, false);
    }

    /** Goes through these stops on the way. */
    public Route via(Stop... stops) {
        List<Stop> all = new ArrayList<>(this.stops);
        all.addAll(Arrays.asList(stops));
        return new Route(name, all, waits, next, checked);
    }

    @Chains.Says("Waits this long first.")
    public Route wait(int seconds) {
        if (seconds < 0) throw new IllegalArgumentException("A wait cannot be negative");
        return new Route(name, stops, seconds, next, checked);
    }

    public Route then(Route next) {
        return new Route(name, stops, waits, next, checked);
    }

    public Route check(BooleanSupplier test) {
        return new Route(name, stops, waits, next, test.getAsBoolean());
    }

    public List<Stop> stops() {
        return stops;
    }

    public int waits() {
        return waits;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Route route && route.name.equals(name) && route.stops.equals(stops)
                && route.waits == waits && Objects.equals(route.next, next) && route.checked == checked;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, stops, waits, next, checked);
    }
}
