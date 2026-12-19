// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.EditStage;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.KindView;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window by kind and the Overview (plan {@code 2026-12-19-plugin-project.md} phase 7). */
class KindPageTest extends FxHeadlessTest {

    private static final Member TO = new Member("com.acme.Greeting", "to", "(Ljava/lang/String;)Lcom/acme/Greeting;");
    private static final Member API = Member.type("com.acme.Api");
    private static final Gap SHAPE = new Gap(GapKind.UNSHAPED_FACTORY, TO, "a factory its declaration does not write by");
    private static final Gap PALETTE = new Gap(GapKind.NOT_IN_PALETTE, API, "a bot calls it, the palette neither offers"
            + " nor hides it");
    private static final GlueStep VALUE = new GlueStep(GlueKind.VALUES, "WELCOME", "", List.of(), List.of("Values"),
            "src/main/java/com/acme/plugin/Values.java", 9);
    private static final GlueStep WRITTEN = new GlueStep(GlueKind.TYPES, "value", "com.acme.Other", List.of(),
            List.of(), "src/main/java/com/acme/plugin/Types.java", 4);

    private final List<String> rows = new ArrayList<>();
    private final List<List<GlueEdit>> sent = new ArrayList<>();
    private final List<String> moved = new ArrayList<>();
    private final TypePage.Edits edits = new TypePage.Edits() {
        @Override
        public void send(String row, List<GlueEdit> edits) {
            rows.add(row);
            sent.add(edits);
        }

        @Override
        public void refuse(String row, String why) {
            rows.add(row);
        }
    };
    private final KindPage.Moves moves = new KindPage.Moves() {
        @Override
        public void goToType(String type) {
            moved.add("type " + type);
        }

        @Override
        public void showLine(GlueStep step) {
            moved.add("line " + step.file() + ":" + step.line());
        }
    };
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setScene(new Scene(new StackPane(), 800, 600));
        stage.show();
    }

    /** Two types with a gap each, one of them easy, a value read-only, and a type written by {@code value}. */
    private static PluginView view(List<Gap> easy) {
        TypeView greeting = new TypeView("com.acme.Greeting", List.of(SHAPE), null, null, null, null, null);
        TypeView api = new TypeView("com.acme.Api", List.of(PALETTE), null, null, null, null, null);
        TypeView other = new TypeView("com.acme.Other", null, List.of(WRITTEN), null, null, null, null);
        return new PluginView(List.of(api, greeting, other), List.of(
                new KindView(GlueKind.TYPES, List.of(SHAPE), List.of(WRITTEN)),
                new KindView(GlueKind.PALETTE, List.of(PALETTE), List.of()),
                new KindView(GlueKind.VALUES, List.of(), List.of(VALUE))),
                Map.of(GapKind.UNSHAPED_FACTORY, 1, GapKind.NOT_IN_PALETTE, 1), List.of(), List.of(VALUE), "", "",
                easy);
    }

    @Test
    void fix_the_easy_ones_sends_every_easy_gap_as_one_edit() {
        TabPane tabs = page(view(List.of(SHAPE, PALETTE)), 0);
        assertEquals(List.of("Overview", "Types (1)", "Palette (1)", "Values"),
                tabs.getTabs().stream().map(Tab::getText).toList());

        interact(() -> button(tabs.getTabs().getFirst().getContent(), "Fix the easy ones (2)").fire());

        assertEquals(List.of(KindPage.EASY), rows);
        assertEquals(List.of(List.of(new GlueEdit.Fix(SHAPE), new GlueEdit.Fix(PALETTE))), sent);
    }

    @Test
    void no_easy_gap_leaves_the_button_off_and_a_read_only_step_shows_its_line() {
        TabPane tabs = page(view(List.of()), 0);
        Node overview = tabs.getTabs().getFirst().getContent();
        assertTrue(button(overview, "Fix the easy ones (0)").isDisabled());

        interact(() -> button(overview, "Show line").fire());

        assertEquals(List.of("line src/main/java/com/acme/plugin/Values.java:9"), moved);
    }

    @Test
    void a_plugin_that_does_not_build_says_so_on_the_overview_and_offers_no_fix() {
        TabPane tabs = page(PluginView.failed("[ERROR] /x/A.java:[3,5] ';' expected"), 0);
        Node overview = tabs.getTabs().getFirst().getContent();

        assertTrue(nodes(overview).filter(Label.class::isInstance).map(n -> ((Label) n).getText())
                .anyMatch(t -> t.startsWith("Doesn't build: [ERROR] /x/A.java:[3,5]")));
        assertTrue(nodes(overview).noneMatch(Button.class::isInstance), "nothing to edit");
    }

    @Test
    void a_kind_tab_lists_its_gaps_first_and_opens_a_steps_type() {
        TabPane tabs = page(view(List.of()), 1);
        Node types = tabs.getTabs().get(1).getContent();

        interact(() -> button(types, "Fix").fire());
        interact(() -> button(types, "Open type").fire());

        assertEquals(List.of(List.<GlueEdit>of(new GlueEdit.Fix(SHAPE))), sent);
        assertEquals(List.of("type com.acme.Other"), moved);
    }

    @Test
    void the_switch_by_kind_and_back_keeps_the_picked_type() {
        PluginWindow[] made = new PluginWindow[1];
        interact(() -> {
            made[0] = PluginWindow.detached(Path.of("/home/me/BotMakerProjects/greeter"));
            made[0].draw(new CoreEvent.PluginViewed("/home/me/BotMakerProjects/greeter", view(List.of()), 1,
                    List.of(), "", List.of()));
        });
        PluginWindow window = made[0];
        assertEquals("", window.tried(), "no try: Try in a bot… alone");
        assertSame(PluginWindow.OVERVIEW, window.typeList().getSelectionModel().getSelectedItem(),
                "the Overview tops the list and is shown first");

        interact(() -> window.typeList().getSelectionModel().select(window.typeList().getItems().stream()
                .filter(t -> t.name().equals("com.acme.Greeting")).findFirst().orElseThrow()));
        assertEquals("com.acme.Greeting", window.pickedType());

        interact(() -> window.showByKind(true));
        assertInstanceOf(TabPane.class, window.body());
        interact(() -> window.showByKind(false));

        assertEquals("com.acme.Greeting", window.typeList().getSelectionModel().getSelectedItem().name());
        // A new read keeps the pick too.
        interact(() -> window.draw(new CoreEvent.PluginViewed("/home/me/BotMakerProjects/greeter", view(List.of()), 2,
                List.of(), "/home/me/BotMakerProjects/Farm", List.of())));
        assertEquals("com.acme.Greeting", window.typeList().getSelectionModel().getSelectedItem().name());
        // A view told with a try names its bot and offers to leave it.
        assertEquals("Tried in Farm", window.tried());
        interact(() -> window.draw(new CoreEvent.PluginViewed("/home/me/BotMakerProjects/greeter", view(List.of()), 3,
                List.of(), "", List.of())));
        assertEquals("", window.tried(), "the try left");
    }

    private TabPane page(PluginView view, int tab) {
        TabPane[] made = new TabPane[1];
        interact(() -> {
            made[0] = KindPage.of(view, Map.of(), edits, stage, moves, tab,
                    OverviewPage.of(view, Map.of(), edits, stage, moves, new ArrayList<>(), List.of(), List.of(),
                            category -> { }));
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(made[0]);
        });
        return made[0];
    }

    @Test
    void a_search_narrows_the_list_and_clear_filters_brings_it_back() {
        PluginWindow[] made = new PluginWindow[1];
        interact(() -> {
            made[0] = PluginWindow.detached(Path.of("/home/me/BotMakerProjects/greeter"));
            made[0].draw(new CoreEvent.PluginViewed("/home/me/BotMakerProjects/greeter", view(List.of()), 1,
                    List.of(), "", List.of()));
        });
        PluginWindow window = made[0];
        assertEquals(List.of("", "com.acme.Greeting", "com.acme.Api", "com.acme.Other"), names(window),
                "the Overview, then problems first");

        interact(() -> window.filterBar().searchField().setText("greet"));
        assertEquals(List.of("", "com.acme.Greeting"), names(window));
        assertFalse(window.filterBar().saysNoneMatch());

        interact(() -> window.filterBar().searchField().setText("nothing here"));
        assertEquals(List.of(""), names(window), "the Overview stays first");
        assertTrue(window.filterBar().saysNoneMatch());

        interact(() -> window.filterBar().clearUnderNone().fire());
        assertEquals(4, window.typeList().getItems().size());
        assertEquals("", window.filterBar().searchField().getText());
        assertFalse(window.filterBar().saysNoneMatch());
    }

    @Test
    void a_move_to_a_type_the_filter_hides_clears_the_filter() {
        PluginWindow[] made = new PluginWindow[1];
        interact(() -> {
            made[0] = PluginWindow.detached(Path.of("/home/me/BotMakerProjects/greeter"));
            made[0].draw(new CoreEvent.PluginViewed("/home/me/BotMakerProjects/greeter", view(List.of()), 1,
                    List.of(), "", List.of()));
            made[0].filterBar().searchField().setText("other");
        });
        PluginWindow window = made[0];
        assertEquals(List.of("", "com.acme.Other"), names(window));

        interact(() -> window.moves().goToType("com.acme.Greeting", 1));

        assertEquals("com.acme.Greeting", window.typeList().getSelectionModel().getSelectedItem().name(),
                "the Overview's Do it opens the type, not the Overview again");
        assertEquals("", window.filterBar().searchField().getText());
        assertEquals(4, window.typeList().getItems().size());
    }

    private static final String AT = "/home/me/BotMakerProjects/greeter";
    private static final List<GlueEdit> FIRST = List.of(new GlueEdit.Fix(SHAPE));
    private static final List<GlueEdit> SECOND = List.of(new GlueEdit.Fix(PALETTE));

    /** The edits a window sent, with the version each named. */
    private record Call(List<GlueEdit> edits, long seen) {
    }

    private PluginWindow windowSending(List<Call> calls, EditResult answer) {
        PluginWindow[] made = new PluginWindow[1];
        interact(() -> {
            made[0] = PluginWindow.detached(Path.of(AT));
            made[0].sendThrough((edits, seen) -> {
                calls.add(new Call(edits, seen));
                return answer;
            });
            made[0].draw(new CoreEvent.PluginViewed(AT, view(List.of()), 1, List.of(), "", List.of()));
        });
        return made[0];
    }

    /** Waits, off the FX thread, until {@code done} holds on it. */
    private void await(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            boolean[] now = new boolean[1];
            interact(() -> now[0] = done.getAsBoolean());
            if (now[0]) return;
            Thread.sleep(20);
        }
        throw new AssertionError("timed out");
    }

    @Test
    void an_edit_sent_while_one_builds_waits_and_goes_at_the_version_the_first_produced() throws Exception {
        List<Call> calls = new CopyOnWriteArrayList<>();
        PluginWindow window = windowSending(calls, new EditResult.Accepted(List.of()));

        interact(() -> {
            window.edits().send("first", FIRST);
            window.edits().send("second", SECOND);
        });
        await(() -> calls.size() == 1);
        assertEquals(new Call(FIRST, 1), calls.getFirst());
        assertEquals(1, on(window::waiting));

        window.told(new CoreEvent.PluginChecking(AT, EditStage.BUILDING));
        await(() -> window.stateText().equals("Building…  —  1 more waiting"));

        // A look's view (it says nothing) is not the edit's: the second keeps waiting.
        interact(() -> window.draw(new CoreEvent.PluginViewed(AT, view(List.of()), 2, List.of(), "", List.of())));
        Thread.sleep(100);
        assertEquals(1, calls.size());

        interact(() -> window.draw(new CoreEvent.PluginViewed(AT, view(List.of()), 3, List.of("Wrote it"), "",
                List.of("Wrote it"))));
        await(() -> calls.size() == 2);
        assertEquals(new Call(SECOND, 3), calls.get(1), "the second goes at the first's version");
        assertEquals(0, on(window::waiting));
    }

    private <T> T on(Supplier<T> read) {
        List<T> got = new ArrayList<>();
        interact(() -> got.add(read.get()));
        return got.getFirst();
    }

    @Test
    void a_refused_edit_drops_the_edits_waiting_behind_it() throws Exception {
        List<Call> calls = new CopyOnWriteArrayList<>();
        PluginWindow window = windowSending(calls, new EditResult.Refused("Left it: no such member"));

        interact(() -> {
            window.edits().send("first", FIRST);
            window.edits().send("second", SECOND);
            window.edits().send("third", SECOND);
        });
        await(() -> window.waiting() == 0);
        String line = "Not written: the reason is under its row. The 2 edits waiting behind it were dropped.";
        assertEquals(line, on(window::stateText));
        assertEquals(1, calls.size(), "nothing queued went");

        // The refused edit's view, told after the refusal arrived, keeps its line.
        interact(() -> window.draw(new CoreEvent.PluginViewed(AT, view(List.of()), 2, List.of("Left it"), "",
                List.of("Left it"))));
        assertEquals(line, on(window::stateText));
    }

    private static List<String> names(PluginWindow window) {
        return window.typeList().getItems().stream().map(TypeView::name).toList();
    }

    private static Button button(Node root, String text) {
        return nodes(root).filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getText().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + text));
    }

    private static Stream<Node> nodes(Node node) {
        Stream<Node> children = node instanceof ScrollPane scroll ? Stream.of(scroll.getContent())
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable().stream() : Stream.empty();
        return Stream.concat(Stream.of(node), children.flatMap(KindPageTest::nodes));
    }
}
