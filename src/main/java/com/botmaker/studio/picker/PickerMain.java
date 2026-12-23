// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.config.AppPaths;
import com.botmaker.core.pilot.picker.PickerLink;
import com.botmaker.core.pilot.picker.PickerMessage;
import com.botmaker.core.pilot.picker.PickerMessage.FromProgram;
import com.botmaker.core.pilot.picker.PickerMessage.Ready;
import com.botmaker.core.pilot.picker.PickerMessage.Refused;
import com.botmaker.core.pilot.picker.PickerMessage.Said;
import com.botmaker.core.pilot.picker.PickerStart;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.HostValues;
import com.botmaker.core.plugin.PluginGate;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.services.MavenService;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.studio.plugin.FxWindows;
import com.botmaker.studio.ui.render.theme.BlockFont;
import com.botmaker.studio.ui.render.theme.BlockTheme;
import com.botmaker.studio.ui.render.theme.BlockTheme.ThemeType;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The program that draws a bot's parameters with no screen, for a phone. It shows no window on this PC: it is started
 * with {@code -Dglass.platform=Headless -Dprism.order=sw}. The phone's user is not at this PC, so nothing here writes
 * this PC's values, asks about a plugin or opens a file.
 *
 * <p>With no arguments it serves the core that started it, which says on its input what to draw ({@link PickerStart}),
 * and ends when the core lets go of it. By hand, {@code --pictures <folder> <bot> [dark]} writes a picture of each of
 * the bot's parameters and what the start cost.
 */
public final class PickerMain {

    /** A phone's points, and the pixels of one. */
    private static final double WIDTH = 360;
    private static final double HEIGHT = 640;
    private static final double SCALE = 2;

    /** Long enough for a plugin's list to arrive; by hand only. */
    private static final long SETTLED_MILLIS = 1500;

    /** How long the last pick has to be written once the core is gone: nothing is left then to end this process. */
    private static final long LEAVE_MILLIS = 5_000;

    private PickerMain() {}

    public static void main(String[] args) {
        if (args.length > 0 && (args.length < 3 || !args[0].equals("--pictures"))) {
            System.err.println("--pictures <folder> <bot> [dark], or nothing when a core starts it");
            System.exit(2);
        }
        int status = 0;
        try {
            if (args.length == 0) serve(PickerStart.read(System.in));
            else pictures(Path.of(args[1]), Path.of(args[2]), args.length > 3 && args[3].equals("dark"));
        } catch (Throwable failed) {
            failed.printStackTrace();
            status = 1;
        }
        // Whatever thread a plugin left running.
        System.exit(status);
    }

    /** Draws for the core until it lets go; never ends before, so that the core hears all that was said. */
    private static void serve(PickerStart start) throws IOException {
        try (PickerLink link = PickerLink.join(start)) {
            Consumer<FromProgram> out = message -> {
                try {
                    link.send(message);
                } catch (IOException gone) {
                    // Reading says so too, and ends this.
                }
            };
            Consumer<String> said = line -> out.accept(new Said(line));
            start(false, said);
            BotRow bot;
            try {
                bot = BotRow.open(Path.of(start.bot()), start.jars(), said);
            } catch (IOException e) {
                out.accept(new Refused(sentence(e)));
                hear(link, message -> { });
                return;
            }
            PickerSession session = new PickerSession(bot, out);
            out.accept(new Ready());
            bot.notLoaded().forEach(said);
            hear(link, message -> Platform.runLater(() -> session.heard(message)));
            Thread.ofPlatform().daemon().start(PickerMain::endAnyway);
            fx(() -> {
                session.leave();
                return null;
            });
        }
    }

    private static void hear(PickerLink link, Consumer<PickerMessage> each) {
        try {
            while (true) each.accept(link.read());
        } catch (IOException over) {
            // The core let go, or is gone.
        }
    }

    private static void endAnyway() {
        try {
            Thread.sleep(LEAVE_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().halt(1);
    }

    /** The first line of what went wrong, as a sentence for the phone. */
    static String sentence(Throwable failed) {
        String said = failed.getMessage() == null || failed.getMessage().isBlank()
                ? failed.getClass().getSimpleName() : failed.getMessage().strip().lines().findFirst().orElseThrow();
        return said.endsWith(".") ? said : said + ".";
    }

    /** Studio's look and rules in this process, before any bot is bound; off the FX thread. */
    static void start(boolean dark, Consumer<String> said) {
        // Before any folder or preference is read, as Studio does.
        AppPaths.apply();
        HostValues.refuseWrites(BotRow.ON_THE_PC);
        Platform.startup(() -> { });
        Platform.setImplicitExit(false);
        fx(() -> {
            ThemedWindows.install();
            HostServices.attach(new PickerUi(said));
            BlockTheme.showTheme(dark ? ThemeType.DARK : ThemeType.DEFAULT);
            BlockFont.loadBundled();
            PluginHost.guard(PluginGate.studio(asked -> false));
            PluginHost.windows(FxWindows.OPEN);
            return null;
        });
    }

    static <T> T fx(Supplier<T> work) {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(work.get());
            } catch (Throwable failed) {
                done.completeExceptionally(failed);
            }
        });
        try {
            return done.join();
        } catch (CompletionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    private static void pictures(Path folder, Path bot, boolean dark) throws IOException {
        Files.createDirectories(folder);
        start(dark, line -> System.out.println("said: " + line));
        System.out.println("JavaFX up after " + sinceStart() + " ms");
        List<String> jars = MavenService.resolve(bot, ProgressReporter.NONE).jars();
        System.out.println("Jars resolved after " + sinceStart() + " ms");
        try (BotRow row = BotRow.open(bot, jars, line -> System.out.println("said: " + line))) {
            System.out.println("Plugins bound after " + sinceStart() + " ms");
            boolean first = true;
            for (ParamKey key : row.parameters()) {
                long from = System.nanoTime();
                BotRow.Drawn drawn = fx(() -> row.draw(key));
                Stage stage = fx(() -> PickerPage.show(drawn, WIDTH, HEIGHT));
                PickerWindows windows = new PickerWindows(stage, WIDTH, HEIGHT, SCALE);
                fx(windows::draw);
                System.out.println(key.id() + " drawn in " + (System.nanoTime() - from) / 1_000_000 + " ms"
                        + drawn.refusal().map(why -> ", refused: " + why).orElse(""));
                if (first) System.out.println("First picture after " + sinceStart() + " ms, " + used());
                first = false;
                Thread.sleep(SETTLED_MILLIS);
                PickerWindows.Picture picture = fx(windows::draw);
                Files.write(folder.resolve(key.id().substring(key.id().lastIndexOf('.') + 1) + ".jpg"), picture.jpeg());
                System.out.println("  " + picture.jpeg().length / 1024 + " KB" + (picture.hidden() ? ", hidden" : ""));
                fx(() -> {
                    stage.close();
                    return null;
                });
            }
            System.out.println("At the end " + used());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static long sinceStart() {
        return System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime();
    }

    private static String used() {
        System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / (1 << 20) + " MB of heap";
    }
}
