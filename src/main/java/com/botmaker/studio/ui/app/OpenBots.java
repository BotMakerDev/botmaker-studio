// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The bots open in this Studio window (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 4), in the order opened,
 * and the one shown, if any: Home or a loading page shows none. A bot left for another stays loaded, its editor, tabs,
 * undo and windows kept; only {@link #close} ends it. FX thread only.
 */
public final class OpenBots {

    /** One open bot, as the switcher and the shell handle it. */
    public interface Bot {

        /** The bot's folder: which bot this is. */
        Path dir();

        /** What the switcher calls it. */
        String name();

        /** It is brought on screen ({@code true}) or left for another bot, Home or a loading page. */
        void shown(boolean shown);

        /** Whether one of its runs waits on its user now. */
        boolean waiting();

        /** Ends it: its window and its project. A run of it goes on. */
        void close();
    }

    private final Map<Path, Bot> bots = new LinkedHashMap<>();
    private Path shown;

    /**
     * {@code bot} is open from now on, and shown; one of the same folder is replaced in its place, not closed: the
     * caller closed it.
     */
    public void add(Bot bot) {
        Path dir = key(bot.dir());
        if (dir.equals(shown)) shown = null;
        bots.put(dir, bot);
        show(dir);
    }

    /** Shows the bot of {@code dir}, leaving the one shown; false when it is not open. */
    public boolean show(Path dir) {
        Path key = key(dir);
        Bot bot = bots.get(key);
        if (bot == null) return false;
        if (key.equals(shown)) return true;
        leaveShown();
        shown = key;
        bot.shown(true);
        return true;
    }

    /** No bot is shown: Home, or a loading page, is. Every bot stays open. */
    public void showHome() {
        leaveShown();
    }

    /** Takes the bot of {@code dir} out without closing it (a reload closes it itself); empty when it is not open. */
    public Optional<Bot> remove(Path dir) {
        Path key = key(dir);
        Bot bot = bots.remove(key);
        if (bot == null) return Optional.empty();
        if (key.equals(shown)) shown = null;
        return Optional.of(bot);
    }

    /** Closes the bot of {@code dir}; false when it was not open. */
    public boolean close(Path dir) {
        Optional<Bot> bot = remove(dir);
        bot.ifPresent(Bot::close);
        return bot.isPresent();
    }

    /** Takes every open bot out, the shown one first, without closing them: the caller ends them. */
    public List<Bot> removeAll() {
        List<Bot> all = new ArrayList<>();
        shown().ifPresent(all::add);
        for (Bot bot : bots.values()) if (!all.contains(bot)) all.add(bot);
        bots.clear();
        shown = null;
        return all;
    }

    /** The bot shown now; empty with Home or a loading page shown. */
    public Optional<Bot> shown() {
        return shown == null ? Optional.empty() : Optional.ofNullable(bots.get(shown));
    }

    /** The bot of {@code dir}, when open. */
    public Optional<Bot> get(Path dir) {
        return Optional.ofNullable(bots.get(key(dir)));
    }

    /** Every open bot, in the order opened. */
    public List<Bot> all() {
        return List.copyOf(bots.values());
    }

    private void leaveShown() {
        Bot was = shown == null ? null : bots.get(shown);
        shown = null;
        if (was != null) was.shown(false);
    }

    private static Path key(Path dir) {
        return dir.toAbsolutePath().normalize();
    }
}
