// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

/** The greeter's type for {@link LooksPageTest}: a showcase's local is of it, and the fixture plugin edits it. */
public final class LooksFixture {

    private LooksFixture() {
    }

    /** A greeting, made by its factories as the archetype's {@code Greeting} is. */
    public record Greeting(String who) {
        public static Greeting to(String who) {
            return new Greeting(who);
        }

        public static Greeting hello() {
            return new Greeting("you");
        }

        public Greeting loudly() {
            return this;
        }
    }
}
