// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.plugin;

import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.plugin.PluginWindows;
import com.botmaker.plugin.host.PluginCoordinate;
import javafx.application.Platform;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Studio's {@link PluginWindows}: each window a plugin handed over by {@code Dialogs.keep}, with the plugin that kept it,
 * found by the caller's stack ({@link PluginHost#calling()}). A window closed by the user leaves on its own.
 *
 * <p>A rebind off the FX thread waits for the close there, at most {@link #WAIT_SECONDS}: past it (the FX thread waiting
 * on the host's lock) the bind goes on, and a window left open fails as it did before 2026-11-28.
 */
public final class FxWindows implements PluginWindows {

    /** The one instance, set on the host at start ({@link PluginHost#windows}). */
    public static final FxWindows OPEN = new FxWindows();

    static final long WAIT_SECONDS = 5;

    /** A kept window: its plugin, its key, and the set the plugin was bound in, whose rebind closes it. */
    private record Keeping(PluginCoordinate plugin, Supplier<String> key, PluginSet set) {}

    /** FX thread only. */
    private final Map<Window, Keeping> kept = new LinkedHashMap<>();
    /** Windows hidden while their bot is not the one shown (plan 2026-11-29 phase 4); FX thread only. */
    private final Set<Window> parked = new HashSet<>();

    private FxWindows() {
    }

    /**
     * Hides {@code window} while its bot is left for another or Home, kept as it is (a kept plugin window stays kept,
     * its rebind still closes it); FX thread.
     */
    public void park(Window window) {
        parked.add(window);
        window.hide();
    }

    /**
     * {@code window} is to be shown again with its bot: false when it was closed meanwhile (its plugin's rebind), so it
     * stays closed; FX thread.
     */
    public boolean unpark(Window window) {
        return parked.remove(window);
    }

    /**
     * {@code window}, of the plugin calling, closed and asked {@code key} at the next rebind of the set current now (the
     * shown bot's, on the FX thread); FX thread.
     */
    void keep(Window window, Supplier<String> key) {
        if (window == null) return;
        PluginSet set = PluginHost.current();
        PluginHost.calling().ifPresent(plugin -> {
            kept.put(window, new Keeping(plugin.coordinate(), key, set));
            // Hidden by a switch to another bot is not closed.
            window.addEventHandler(WindowEvent.WINDOW_HIDDEN, e -> {
                if (!parked.contains(window)) kept.remove(window);
            });
        });
    }

    @Override
    public List<Kept> closeAll(PluginSet set) {
        if (Platform.isFxApplicationThread()) return closeNow(set);
        FutureTask<List<Kept>> closing = new FutureTask<>(() -> closeNow(set));
        try {
            Platform.runLater(closing);
            return closing.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            // Never after the loader closed: a close run then would call the windows' handlers on dead classes.
            closing.cancel(false);
            return List.of();
        } catch (IllegalStateException | ExecutionException e) {
            return List.of();                           // no FX toolkit: nothing closed
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        }
    }

    private List<Kept> closeNow(PluginSet set) {
        List<Kept> closed = new ArrayList<>();
        for (Map.Entry<Window, Keeping> window : List.copyOf(kept.entrySet())) {
            if (window.getValue().set() != set) continue;      // another bot's: its loader stays open
            kept.remove(window.getKey());
            parked.remove(window.getKey());
            String key = null;
            try {
                Supplier<String> asked = window.getValue().key();
                key = asked == null ? null : asked.get();
            } catch (RuntimeException | LinkageError e) {
                // A key that throws closes its window for good.
            }
            closed.add(new Kept(window.getValue().plugin(), key == null ? "" : key));
            try {
                window.getKey().hide();
            } catch (RuntimeException | LinkageError e) {
                // A close handler that throws costs its own window's cleanup, never the next window's close.
            }
        }
        return closed;
    }

    @Override
    public void later(Runnable task) {
        try {
            Platform.runLater(task);
        } catch (IllegalStateException noToolkit) {
            // No screen: nothing was closed to reopen.
        }
    }
}
