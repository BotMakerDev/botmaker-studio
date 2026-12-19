// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A type's page sends each action as its {@link GlueEdit}, and shows a refusal under the row that sent it. */
class TypePageTest extends FxHeadlessTest {

    private static final Member TO = new Member("com.acme.Greeting", "to", "(Ljava/lang/String;)Lcom/acme/Greeting;");
    private static final Member LOUD = new Member("com.acme.Greeting", "loudly", "()Lcom/acme/Greeting;");
    private static final Member SOFT = new Member("com.acme.Greeting", "softly", "()Lcom/acme/Greeting;");
    private static final Gap GAP = new Gap(GapKind.UNSHAPED_FACTORY, TO, "a factory its declaration does not write by");

    private final List<String> rows = new ArrayList<>();
    private final List<GlueEdit> sent = new ArrayList<>();
    private final TypePage.Edits edits = new TypePage.Edits() {
        @Override
        public void send(String row, List<GlueEdit> edits) {
            rows.add(row);
            sent.addAll(edits);
        }

        @Override
        public void refuse(String row, String why) {
            rows.add(row);
        }
    };
    private Stage stage;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setScene(new Scene(new StackPane(), 700, 500));
        stage.show();
    }

    private static TypeView greeting() {
        GlueStep fact = new GlueStep(GlueKind.CALL_FACTS, "exclusive", "com.acme.Greeting", List.of(LOUD, SOFT),
                List.of(), "src/main/java/com/acme/plugin/Facts.java", 7);
        return new TypeView("com.acme.Greeting", List.of(GAP), List.of(), List.of(), List.of(fact), List.of(),
                List.of(new LibraryMember(TO, Role.FACTORY), new LibraryMember(LOUD, Role.BUILDER),
                        new LibraryMember(SOFT, Role.BUILDER)));
    }

    @Test
    void fix_sends_the_gap_and_add_shape_its_factory() {
        TabPane tabs = page(greeting(), Map.of(), 0);
        interact(() -> button(tabs, 0, "Fix").fire());
        assertEquals(List.of(new GlueEdit.Fix(GAP)), sent);

        interact(() -> button(tabs, 1, "Add shape").fire());
        assertEquals(new GlueEdit.AddShape(TO), sent.get(1));
    }

    @Test
    void a_fact_removed_is_its_point_over_the_members_roles() {
        TabPane tabs = page(greeting(), Map.of(), 2);
        interact(() -> button(tabs, 2, "Remove").fire());
        GlueEdit.RemoveFact remove = (GlueEdit.RemoveFact) sent.getFirst();
        assertEquals("exclusive", remove.point().step());
        assertEquals(List.of(new LibraryMember(LOUD, Role.BUILDER), new LibraryMember(SOFT, Role.BUILDER)),
                remove.point().calls());
    }

    @Test
    void a_refusal_shows_under_its_row() {
        Map<String, String> refused = new HashMap<>();
        refused.put("gap:" + GAP.kind().id() + ":" + GAP.member(), "the factory's parameters do not read");
        TabPane tabs = page(greeting(), refused, 0);
        assertTrue(labels(tabs.getTabs().getFirst().getContent())
                .anyMatch(l -> l.getText().equals("the factory's parameters do not read")
                        && l.getStyleClass().contains("dialog-status--error")));
    }

    private TabPane page(TypeView type, Map<String, String> refused, int tab) {
        TabPane[] made = new TabPane[1];
        interact(() -> {
            made[0] = TypePage.of(type, refused, edits, stage, tab);
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(made[0]);
        });
        return made[0];
    }

    private static Button button(TabPane tabs, int tab, String text) {
        return nodes(tabs.getTabs().get(tab).getContent()).filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getText().equals(text)).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + text + " on tab " + tab));
    }

    private static Stream<Label> labels(Node root) {
        return nodes(root).filter(Label.class::isInstance).map(Label.class::cast);
    }

    private static Stream<Node> nodes(Node node) {
        Stream<Node> children = node instanceof ScrollPane scroll ? Stream.of(scroll.getContent())
                : node instanceof Parent parent ? parent.getChildrenUnmodifiable().stream() : Stream.empty();
        return Stream.concat(Stream.of(node), children.flatMap(TypePageTest::nodes));
    }
}
