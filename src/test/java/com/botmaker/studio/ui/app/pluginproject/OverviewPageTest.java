// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Overview's card names the queue's first gap and its why, Skip moves on, and the report stays in its dialog. */
class OverviewPageTest extends FxHeadlessTest {

    private static final Member TO = new Member("com.acme.Greeting", "to", "(Ljava/lang/String;)Lcom/acme/Greeting;");
    private static final Member SAY = new Member("com.acme.Api", "say", "(I)V");
    private static final Gap SHAPE = new Gap(GapKind.UNSHAPED_FACTORY, TO, "a factory its declaration does not write by");
    private static final Gap REF = new Gap(GapKind.NO_REF, SAY, "an overload of say no Ref names");
    private static final Gap PALETTE = new Gap(GapKind.NOT_IN_PALETTE, Member.type("com.acme.Tools"),
            "a bot calls it, the palette neither offers nor hides it");

    private final List<GlueEdit> sent = new ArrayList<>();
    private final List<String> moved = new ArrayList<>();
    private final TypePage.Edits edits = new TypePage.Edits() {
        @Override
        public void send(String row, List<GlueEdit> edits) {
            sent.addAll(edits);
        }

        @Override
        public void refuse(String row, String why) {
        }
    };
    private final KindPage.Moves moves = new KindPage.Moves() {
        @Override
        public void goToType(String type) {
            moved.add(type);
        }

        @Override
        public void goToType(String type, int tab) {
            moved.add(type + " tab " + tab);
        }

        @Override
        public void showLine(GlueStep step) {
        }
    };
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setScene(new Scene(new StackPane(), 800, 600));
        stage.show();
    }

    /** A problem, a suggestion and a choice, each on its own type; {@code easy} the gaps the engine fixes alone. */
    private static PluginView view(List<Gap> easy) {
        return new PluginView(List.of(
                new TypeView("com.acme.Greeting", List.of(SHAPE), null, null, null, null, null),
                new TypeView("com.acme.Api", List.of(REF), null, null, null, null, null),
                new TypeView("com.acme.Tools", List.of(PALETTE), null, null, null, null, null)), List.of(),
                Map.of(GapKind.UNSHAPED_FACTORY, 1, GapKind.NO_REF, 1, GapKind.NOT_IN_PALETTE, 1), List.of(), List.of(),
                "", "", easy);
    }

    @Test
    void the_card_shows_the_first_gap_and_its_why_and_skip_shows_the_second() {
        Node page = page(view(List.of()), new ArrayList<>(), List.of(), List.of());
        assertTrue(texts(page).anyMatch(OverviewPage.title(SHAPE)::equals), "the problem comes first");
        assertTrue(texts(page).anyMatch(GapKind.UNSHAPED_FACTORY.whyItMatters()::equals));
        assertTrue(texts(page).anyMatch("1 of 2"::equals), "a choice never enters the queue");

        interact(() -> button(page, "Skip").fire());

        assertTrue(texts(page).anyMatch(OverviewPage.title(REF)::equals));
        assertFalse(texts(page).anyMatch(OverviewPage.title(SHAPE)::equals));
    }

    @Test
    void do_it_sends_an_easy_fix_and_opens_the_page_of_one_that_needs_you() {
        Node easy = page(view(List.of(SHAPE)), new ArrayList<>(), List.of(), List.of());
        interact(() -> button(easy, "Do it").fire());
        assertEquals(List.of(new GlueEdit.Fix(SHAPE)), sent);

        Node hard = page(view(List.of()), new ArrayList<>(), List.of(), List.of());
        interact(() -> button(hard, "Do it").fire());
        assertEquals(List.of("com.acme.Greeting tab 1"), moved, "a shape is written on the Written as tab");
    }

    @Test
    void a_skip_kept_by_the_window_holds_across_redraws_and_goes_with_its_gap() {
        List<String> skipped = new ArrayList<>(List.of(OverviewPage.key(
                new Gap(SHAPE.kind(), SHAPE.member(), "reworded by an edit, still open"))));
        Node page = page(view(List.of()), skipped, List.of(), List.of());
        assertTrue(texts(page).anyMatch(OverviewPage.title(REF)::equals), "the same gap, its why reworded");

        PluginView closed = new PluginView(List.of(
                new TypeView("com.acme.Api", List.of(REF), null, null, null, null, null)), List.of(),
                Map.of(GapKind.NO_REF, 1), List.of(), List.of(), "", "", List.of());
        OverviewPage.prune(skipped, closed);
        assertEquals(List.of(), skipped, "a closed gap's skip is dropped");
    }

    @Test
    void a_refused_do_it_shows_under_its_own_gap_only() {
        Map<String, String> refused = Map.of(OverviewPage.NEXT + OverviewPage.key(SHAPE), "the factory does not read");
        Node[] made = new Node[1];
        interact(() -> {
            made[0] = OverviewPage.of(view(List.of(SHAPE)), refused, edits, stage, moves, new ArrayList<>(),
                    List.of(), List.of(), category -> { });
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(made[0]);
        });
        assertTrue(texts(made[0]).anyMatch("the factory does not read"::equals));

        interact(() -> button(made[0], "Skip").fire());

        assertTrue(texts(made[0]).noneMatch("the factory does not read"::equals));
    }

    @Test
    void with_nothing_queued_the_card_says_nothing_is_owed() {
        PluginView choices = new PluginView(List.of(
                new TypeView("com.acme.Tools", List.of(PALETTE), null, null, null, null, null)), List.of(),
                Map.of(GapKind.NOT_IN_PALETTE, 1), List.of(), List.of(), "", "", List.of());
        Node page = page(choices, new ArrayList<>(), List.of(), List.of());
        assertTrue(texts(page).anyMatch(t -> t.startsWith("Nothing is owed")));
        assertEquals("1 choice", OverviewPage.byStatus(choices));
        assertEquals("1 problem · 1 suggestion · 1 choice", OverviewPage.byStatus(view(List.of())));
    }

    @Test
    void the_report_shows_only_in_its_dialog() {
        List<String> report = List.of("Wrote label(Api::greet)", "[INFO] Building greeter-plugin 0.1.0-SNAPSHOT",
                "[INFO] BUILD SUCCESS");
        Node page = page(view(List.of()), new ArrayList<>(), List.of("Wrote label(Api::greet) — 3 gaps to 2"), report);
        assertTrue(texts(page).anyMatch("Last edit: Wrote label(Api::greet) — 3 gaps to 2"::equals));
        assertTrue(texts(page).anyMatch("Full report"::equals));
        assertTrue(texts(page).noneMatch(t -> t.contains("[INFO]")), "the report is behind its link");
    }

    @Test
    void a_types_dot_takes_its_status() {
        PluginWindow.TypeCell cell = new PluginWindow.TypeCell();
        List<List<String>> classes = new ArrayList<>();
        interact(() -> {
            for (TypeView type : view(List.of()).types()) {
                cell.updateItem(type, false);
                classes.add(cell.dotClasses());
            }
            cell.updateItem(new TypeView("com.acme.Done", null, null, null, null, null, null), false);
            classes.add(cell.dotClasses());
        });
        assertEquals(List.of("pw-dot-problem", "pw-dot-suggestion", "pw-dot-choice", "pw-dot-fine"),
                classes.stream().map(List::getLast).toList());
    }

    private Node page(PluginView view, List<String> skipped, List<String> said, List<String> report) {
        Node[] made = new Node[1];
        interact(() -> {
            made[0] = OverviewPage.of(view, Map.of(), edits, stage, moves, skipped, said, report,
                    category -> { });
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(made[0]);
        });
        return made[0];
    }

    private static Button button(Node root, String text) {
        return nodes(root).filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getText().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + text));
    }

    /** The text of every visible labelled node. */
    private static Stream<String> texts(Node root) {
        return nodes(root).filter(n -> n instanceof Labeled && n.isVisible()).map(n -> ((Labeled) n).getText());
    }

    private static Stream<Node> nodes(Node node) {
        Stream<Node> children = node instanceof ScrollPane scroll ? Stream.of(scroll.getContent())
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable().stream() : Stream.empty();
        return Stream.concat(Stream.of(node), children.flatMap(OverviewPageTest::nodes));
    }
}
