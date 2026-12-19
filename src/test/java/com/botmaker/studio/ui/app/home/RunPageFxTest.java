// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.SeveralAsk;
import com.botmaker.core.sharing.BmkDownload;
import com.botmaker.core.sharing.GalleryEntry;
import com.botmaker.studio.ui.app.home.MyBots.CompileState;
import com.botmaker.studio.ui.app.home.MyBots.MyBot;
import com.botmaker.studio.ui.app.home.MyBots.State;
import com.botmaker.studio.ui.app.loading.LoadingPage;
import com.botmaker.studio.ui.app.runs.RunsRows;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.testfx.util.WaitForAsyncUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Home's run page (plan 2026-11-29-run-page-and-open-bots phase 5): ▶ starts runs and opens nothing. */
class RunPageFxTest extends FxHeadlessTest {

    private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 10, 19, 9, 0);
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final List<String> started = new CopyOnWriteArrayList<>();
    private final List<String> settingsSaid = new CopyOnWriteArrayList<>();
    private RunHome home;
    private Stage window;

    @Override
    public void start(Stage primary) {
        Stage stage = new Stage();
        window = stage;
        List<MyBot> bots = List.of(
                new MyBot(Path.of("/p/Firestone"), "Firestone", Optional.empty(), Optional.empty(),
                        MONDAY, Optional.empty(), true, State.READY),
                new MyBot(Path.of("/p/PushTest"), "PushTest", Optional.empty(), Optional.empty(),
                        MONDAY, Optional.empty(), true, State.READY));
        home = new RunHome(stage, new RunHome.Actions() {
            @Override
            public void run(Path dir) {
                asked.add("run " + dir.getFileName());
            }

            @Override
            public void edit(Path dir, boolean freshlyCreated) {
                asked.add("edit " + dir.getFileName());
            }

            @Override
            public void make(LoadingPage.Making making) {
                asked.add("make " + making.bot().name());
            }

            @Override
            public void settings(Path dir, Consumer<RunPage.Settings> unfold) {
                unfold.accept(new RunPage.Settings() {
                    private final Label cards = new Label("cards of " + dir.getFileName());

                    @Override
                    public Node node() {
                        return cards;
                    }

                    @Override
                    public void showing(boolean shown) {
                        settingsSaid.add((shown ? "shown " : "left ") + dir.getFileName());
                    }

                    @Override
                    public void close() {
                        settingsSaid.add("closed " + dir.getFileName());
                    }
                });
            }
        }, () -> bots, new GetBots.Shelf() {
            @Override
            public Path download(GalleryEntry entry, BmkDownload.Progress progress) {
                return Path.of("/cache", entry.name() + ".bmk");
            }

            @Override
            public Path cloneOf(GalleryEntry entry) {
                return Path.of("/p", entry.name());
            }
        }, dir -> CompileState.OK, (bot, ask) -> {
            // The page counts before it starts (phase 6): only a start is one.
            if (ask.how() == SeveralAsk.How.START) started.add(bot.getFileName() + " " + ask.runs());
            return new CoreEvent.RunsStarted("t", "", List.of(), List.of(), List.of(), ask.how() == SeveralAsk.How.COUNT);
        }, List::of);
        stage.setScene(home.createScene());
        stage.setWidth(1000);
        stage.setHeight(700);
        stage.show();
    }

    @Override
    public void stop() {
        window.close();
    }

    private void waitFor(String what, Callable<Boolean> done) {
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, done);
        } catch (TimeoutException e) {
            throw new AssertionError(what, e);
        }
    }

    private boolean pageOf(String name) {
        return lookup(".run-page .runner-title").queryAll().stream()
                .anyMatch(n -> n instanceof Label l && name.equals(l.getText()));
    }

    @Test
    void startOnACardOpensNothing() {
        waitFor("the cards never showed", () -> lookup(".mybots-card").queryAll().size() == 2);
        clickOn(lookup("▶ Run").queryButton());
        waitFor("no run started", () -> !started.isEmpty());
        assertEquals(List.of("Firestone 1"), started);
        assertTrue(asked.isEmpty(), "nothing opened: " + asked);
        waitFor("its run page never showed", () -> pageOf("Firestone"));
    }

    @Test
    void startNStartsN() {
        interact(() -> home.showRunPage(Path.of("/p/PushTest")));
        @SuppressWarnings("unchecked")
        Spinner<Integer> count = (Spinner<Integer>) lookup(".run-page .spinner").query();
        interact(() -> count.getValueFactory().setValue(3));
        clickOn(lookup(RunPage.START + 3).queryButton());
        waitFor("no run started", () -> !started.isEmpty());
        assertEquals(List.of("PushTest 3"), started);
        assertTrue(asked.isEmpty(), "nothing opened: " + asked);
    }

    /** Phase 5b: ▸ Settings unfolds the cards on the page, opening nothing; folding or leaving lets them go. */
    @Test
    void settingsUnfoldInPlace() {
        interact(() -> home.showRunPage(Path.of("/p/PushTest")));
        clickOn(lookup(RunPage.SETTINGS_FOLDED).queryButton());
        waitFor("the cards never unfolded", () -> lookup(".run-page-settings .label").queryAll().stream()
                .anyMatch(n -> n instanceof Label l && "cards of PushTest".equals(l.getText())));
        assertEquals(List.of("shown PushTest"), settingsSaid);
        assertTrue(asked.isEmpty(), "nothing opened: " + asked);

        clickOn(lookup(RunPage.SETTINGS_UNFOLDED).queryButton());
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(List.of("shown PushTest", "left PushTest", "closed PushTest"), settingsSaid);
        assertTrue(lookup(".run-page-settings .label").queryAll().isEmpty(), "folded");

        // Unfolded, then the page is left for another: let go, and asked again on the way back.
        clickOn(lookup(RunPage.SETTINGS_FOLDED).queryButton());
        interact(() -> home.showRunPage(Path.of("/p/Firestone")));
        interact(() -> home.showRunPage(Path.of("/p/PushTest")));
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(List.of("shown PushTest", "left PushTest", "closed PushTest",
                "shown PushTest", "left PushTest", "closed PushTest", "shown PushTest"), settingsSaid);
    }

    @Test
    void theRunningListShowsEachBotWithLiveRuns() {
        LiveRunsView.Live live = new LiveRunsView.Live("r", 0, List.of(), List.of(), "", Map.of());
        RunsRows.Bot b = new RunsRows.Bot(new LiveRunsView.Group("b", "b", LiveRunsView.Kind.MY_BOT,
                Optional.of(Path.of("/p/b")), List.of(live)), List.of(), 1, false);
        RunsRows.Bot c = new RunsRows.Bot(new LiveRunsView.Group("c", "c", LiveRunsView.Kind.MY_BOT,
                Optional.of(Path.of("/p/c")), List.of(live, live)), List.of(), 0, false);
        assertEquals(List.of("⏳ b", "c 2"), RunHome.runningLines(List.of(b, c)));
    }
}
