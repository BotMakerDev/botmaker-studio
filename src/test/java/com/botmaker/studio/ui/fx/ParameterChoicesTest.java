// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.fx;

import com.botmaker.core.plugin.PluginHost;
import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.Param;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.plugin.HostFolders;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.studio.ui.app.params.ParametersDialog;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.util.WaitForAsyncUtils;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A parameter's card in the Parameters window, driven as a user would. Its Choices row went with
 * {@code @Param(options)} on 2026-10-29; what stays is that a card offers no choices or range, and that a
 * parameter added from the bar is declared as the user left it.
 *
 * <p>The value field is a plugin's editor, so a plugin is bound: a fixture compiled here whose text editor
 * commits on Enter and on focus loss, the way the toolkit's {@code Fields.committing} does.
 */
class ParameterChoicesTest extends FxHeadlessTest {

    private static final String PLUGIN = """
            package fixture.text;

            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.EditorHolder;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.slot.SlotEditor;
            import com.botmaker.plugin.api.value.PluginType;
            import javafx.scene.control.TextField;
            import java.util.List;

            public final class TextPlugin extends DeclaredPlugin {
                public TextPlugin() {
                    super(StudioPlugin.declare().types(Types.class).editors(Editors.class));
                }

                /** Text with a blank value, as plugin-basics declares it: a new parameter's starting copy needs one. */
                public static final class Types implements TypeHolder {
                    @Override
                    public List<PluginType<?>> types() {
                        return List.of(PluginType.value(String.class).fresh(() -> "")
                                .editor(() -> ctx -> new TextField()).writtenAsLiteral(),
                                PluginType.value(Long.class).fresh(() -> 0L)
                                        .editor(() -> ctx -> new TextField()).writtenAsLiteral());
                    }
                }

                public static final class Editors implements EditorHolder {
                    @Override
                    public List<SlotEditor> editors() {
                        return List.of(SlotEditor.forType(String.class).draw(() -> ctx -> {
                            TextField field = new TextField(ctx.value(String.class).orElse(""));
                            field.setOnAction(e -> ctx.set(field.getText()));
                            field.focusedProperty().addListener((o, had, has) -> {
                                if (!has) ctx.set(field.getText());
                            });
                            return field;
                        }), SlotEditor.forType(Long.class).draw(
                                () -> ctx -> new TextField(),
                                () -> ctx -> new javafx.scene.control.Label("Count: " + ctx.value(Object.class).orElse(""))));
                    }
                }
            }
            """;

    @TempDir Path root;
    private Path parameters;

    @Override
    public void start(Stage stage) {
    }

    @BeforeEach
    void bindTheFixture() throws IOException {
        PluginHost.bind(List.of(pluginJar().toString()), null);
    }

    /** Opens the window over a project whose one parameter is {@code field}, annotated {@code @Param}. */
    private void open(String imports, String field) throws IOException {
        open(imports, "@Param", field);
    }

    /** The same, with the annotation as given. */
    private void open(String imports, String annotation, String field) throws IOException {
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        Files.createDirectories(config.mainPackageDir());
        parameters = config.mainPackageDir().resolve("Parameters.java");
        Files.writeString(parameters, """
                package com.refbot;

                import com.botmaker.bot.params.Param;
                %s
                public final class Parameters {
                    %s
                    %s
                }
                """.formatted(imports, annotation, field));
        interact(() -> new ParametersDialog(null, config, null, null).show());
    }

    @AfterEach
    void closeTheWindow() {
        interact(() -> List.copyOf(Window.getWindows()).forEach(w -> {
            if (w instanceof Stage stage) stage.close();
        }));
        PluginHost.unbind();
    }

    /** No choices and no range on a card since 2026-10-29: a value's rules are its type's. */
    @Test
    void aCardOffersNoChoicesAndNoRange() throws IOException {
        open("", "public static int attempts = 3;");
        assertEquals(null, find(n -> n instanceof Label l && ("Choices".equals(l.getText())
                || "Range".equals(l.getText()))));
    }

    /** A parameter added from the bar is written with no visibility: the contract has none since 2026-11-22. */
    @Test
    void aNewParameterIsWrittenWithNoVisibility() throws IOException {
        open("", "public static String mode = \"fast\";");
        TextField name = (TextField) find(n -> n instanceof TextField tf && "parameter name".equals(tf.getPromptText()));
        interact(() -> {
            name.setText("speed");
            name.fireEvent(new javafx.event.ActionEvent());
        });

        String source = Files.readString(parameters);
        assertTrue(source.contains("speed"), source);
        assertFalse(source.contains("visibility"), source);
    }

    /** A card shows its value as the type's plugin draws it (2026-11-28, spec parameters-side-panel §1), not its Java. */
    @Test
    void aCardDrawsItsTypesPreview() throws IOException {
        openGroup("    public Long count() { return 42L; }\n");
        Node card = card("Choices.count");
        Node preview = first(card, n -> n instanceof Label l && l.getText().startsWith("Count: "));
        assertTrue(preview != null && ((Label) preview).getText().contains("42"), labels(card));
        assertEquals(null, first(card, n -> n.getStyleClass().contains("param-card-value")), "no Java label");
    }

    /** A plain value is edited on its card, and the edit is written like the popover's (§2). */
    @Test
    void aPlainValueIsEditedOnItsCard() throws IOException {
        open("", "public static String mode = \"fast\";");
        TextField field = (TextField) first(card("Parameters.mode"), TextField.class::isInstance);
        assertEquals("fast", field.getText());
        interact(() -> {
            field.setText("slow");
            field.fireEvent(new javafx.event.ActionEvent());
        });
        WaitForAsyncUtils.sleep(1200, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        String source = Files.readString(parameters);
        assertTrue(source.contains("\"slow\""), source);
    }

    /** A card's editor nobody touched writes nothing, however its type respells the value (review, 2026-11-28). */
    @Test
    void anUntouchedCardWritesNothing() throws IOException {
        openGroup("    public String mode() { return \"fast\"; }\n    public String blank() { return \"\"; }\n");
        String before = Files.readString(parameters);
        WaitForAsyncUtils.sleep(1200, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(before, Files.readString(parameters));
    }

    /** A card says less (§4): no type line. */
    @Test
    void aCardHasNoTypeLine() throws IOException {
        open("", "public static String mode = \"fast\";");
        assertEquals(null, first(card("Parameters.mode"), n -> n instanceof Label l && "String".equals(l.getText())));
    }

    /** What the bot writes during a run is shown, never edited on the card. */
    @Test
    void aDuringRunCardIsReadOnly() throws IOException {
        openGroup("""
                    @Param.Shown(changes = Param.Changes.DURING_RUN)
                    public String mode() { return "fast"; }
                """);
        Node card = card("Choices.mode");
        assertEquals(null, first(card, TextField.class::isInstance), "no field on a during-a-run card");
        assertTrue(first(card, n -> n instanceof Label l && l.getText().contains("fast")) != null, "the value shows");
    }

    /** A list no plain editor writes on its card shows what it holds in words, read-only, its Java in the tooltip. */
    @Test
    void aListShowsItsWordsReadOnly() throws IOException {
        open("", "public static java.util.List<String> names = java.util.List.of(\"a\");");
        Node card = card("Parameters.names");
        assertEquals(null, first(card, n -> n instanceof javafx.scene.control.TextInputControl), "nothing typed in");
        assertTrue(first(card, n -> n instanceof Label l && "a".equals(l.getText())
                && l.getTooltip().getText().contains("List.of(\"a\")")) != null, "its words show, its Java on hover");
    }

    // --- the side panel (2026-11-28, spec parameters-side-panel §3) ------------------------------------------------

    /** A click on a card opens the side panel in the window, no dialog, the card outlined. */
    @Test
    void aClickOpensTheSidePanel() throws IOException {
        open("", "public static String mode = \"fast\";");
        int windows = showing();
        clickCard("Parameters.mode");
        assertEquals(windows, showing(), "no dialog opened");
        assertTrue(panel() != null, "the panel shows");
        assertTrue(card("Parameters.mode").getStyleClass().contains("param-card-picked"), "the card is outlined");
        assertTrue(first(panel(), n -> n instanceof javafx.scene.control.Button b
                && ("OK".equals(b.getText()) || "Cancel".equals(b.getText()))) == null, "no OK, no Cancel");
    }

    /** <i>Outside a run | During a run</i> is read whole in the panel, never cut to "Outside a ...". */
    @Test
    void thePanelsTwoSidesAreNotCut() throws IOException {
        openGroup("    public String mode() { return \"fast\"; }\n");
        clickCard("Choices.mode");
        for (String side : List.of("Outside a run", "During a run")) {
            ToggleButton button = (ToggleButton) first(panel(), n -> n instanceof ToggleButton t
                    && side.equals(t.getText()));
            assertTrue(button.getWidth() >= button.prefWidth(-1),
                    side + " is " + button.getWidth() + " wide, wants " + button.prefWidth(-1));
        }
    }

    /** A panel edit is written at once; Ctrl+Z puts it back. */
    @Test
    void aPanelEditIsWrittenAndCtrlZTakesItBack() throws IOException {
        open("", "public static String mode = \"fast\";");
        clickCard("Parameters.mode");
        TextField value = (TextField) first(panel(), n -> n instanceof TextField tf && "fast".equals(tf.getText()));
        interact(() -> {
            value.setText("slow");
            value.fireEvent(new javafx.event.ActionEvent());
        });
        settle();
        assertTrue(Files.readString(parameters).contains("\"slow\""), Files.readString(parameters));

        interact(() -> card("Parameters.mode").requestFocus());
        push(KeyCode.SHORTCUT, KeyCode.Z);
        settle();
        String source = Files.readString(parameters);
        assertTrue(source.contains("\"fast\"") && !source.contains("\"slow\""), source);
    }

    /** A refused rename leaves the card as it was, says why in the panel, and adds no step to undo. */
    @Test
    void aRefusedEditLeavesTheCardAndSaysWhy() throws IOException {
        openGroup("    public String mode() { return \"fast\"; }\n    public String speed() { return \"1\"; }\n");
        clickCard("Choices.mode");
        TextField name = (TextField) first(panel(), n -> n instanceof TextField tf && "mode".equals(tf.getText()));
        // The refusal window is modal: fired later, so this thread is free to find it and close it.
        javafx.application.Platform.runLater(() -> {
            name.setText("speed");
            name.fireEvent(new javafx.event.ActionEvent());
        });
        WaitForAsyncUtils.waitForFxEvents();
        Stage refusal = (Stage) Window.getWindows().stream().filter(w -> w instanceof Stage s && s.isShowing()
                && "This change can't be made yet".equals(s.getTitle())).findFirst().orElse(null);
        assertTrue(refusal != null, "the refusal window says why");
        interact(refusal::close);
        settle();
        assertTrue(card("Choices.mode") != null, "the card keeps its name");
        assertTrue(first(panel(), n -> n instanceof Label l && l.getText().contains("was not written")) != null,
                "the panel says why");
        javafx.scene.control.Button undo = (javafx.scene.control.Button)
                find(n -> n instanceof javafx.scene.control.Button b && "↶".equals(b.getText()));
        assertTrue(undo.isDisabled(), "nothing to undo");
    }

    /** Text typed for one parameter is written to it when another card is picked, never to the new one. */
    @Test
    void switchingCardsWritesTheTypingToTheFirst() throws IOException {
        String groupId = openMarkedGroup();
        clickCard("Choices.mode");
        TextField value = (TextField) first(panel(), n -> n instanceof TextField tf && "fast".equals(tf.getText()));
        interact(() -> {
            value.requestFocus();
            value.setText("slow");
        });
        clickCard("Choices.other");
        settle();
        // The value is this PC's (2026-12-04): the declaration keeps its author's default.
        Coordinate bot = Coordinate.of(groupId, "refbot");
        BotValues values = BotValues.of(HostFolders.root(), bot);
        assertEquals(Optional.of("\"slow\""), values.body(new ParamKey(bot, "MODE")));
        assertEquals(Optional.empty(), values.body(new ParamKey(bot, "OTHER")));
        String source = Files.readString(parameters);
        assertTrue(source.contains("return \"fast\";") && source.contains("return \"x\";"), source);
        assertTrue(first(panel(), n -> n instanceof TextField tf && "other".equals(tf.getText())) != null,
                "the panel shows the second");
    }

    /** A value another client sets (the phone, the assistant) shows in the open window, and ↶ takes it back. */
    @Test
    void aValueSetElsewhereShowsInTheOpenWindow() throws IOException {
        String groupId = openMarkedGroup();
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        var mode = JavaParameters.scan(config, null).stream().filter(p -> "mode".equals(p.name())).findFirst().orElseThrow();
        assertTrue(JavaParameters.setValue(config, null, mode, JavaValue.parse("\"slow\"").orElseThrow()).isPresent());
        settle();
        TextField shown = (TextField) first(card("Choices.mode"), TextField.class::isInstance);
        assertEquals("slow", shown.getText());
        Coordinate bot = Coordinate.of(groupId, "refbot");
        ParamKey key = new ParamKey(bot, "MODE");
        assertEquals(Optional.of("\"slow\""), BotValues.of(HostFolders.root(), bot).body(key), "not written back over");

        javafx.scene.control.Button undo = (javafx.scene.control.Button)
                find(n -> n instanceof javafx.scene.control.Button b && "↶".equals(b.getText()));
        interact(undo::fire);
        settle();
        assertEquals("fast", ((TextField) first(card("Choices.mode"), TextField.class::isInstance)).getText());
    }

    /** A name half typed is neither lost nor committed by a value set elsewhere, which shows once it is left. */
    @Test
    void aValueSetElsewhereWaitsForWhatIsBeingTyped() throws IOException {
        openMarkedGroup();
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        clickCard("Choices.mode");
        TextField name = (TextField) first(panel(), n -> n instanceof TextField tf && "mode".equals(tf.getText()));
        interact(name::requestFocus);
        interact(() -> name.setText("mo"));
        var mode = JavaParameters.scan(config, null).stream().filter(p -> "mode".equals(p.name())).findFirst().orElseThrow();
        assertTrue(JavaParameters.setValue(config, null, mode, JavaValue.parse("\"slow\"").orElseThrow()).isPresent());
        settle();
        assertTrue(name.isFocused(), "the field stays");
        assertEquals("mo", name.getText());

        interact(() -> {
            name.setText("mode");
            root(name).requestFocus();
        });
        settle();
        assertEquals("slow", ((TextField) first(card("Choices.mode"), TextField.class::isInstance)).getText());
    }

    private static javafx.scene.Node root(javafx.scene.Node node) {
        return node.getScene().getRoot();
    }

    /** Undoing a rename made in the panel brings the panel back to the old name, not "gone" (review, 2026-11-28). */
    @Test
    void undoingARenameKeepsThePanelOnItsParameter() throws IOException {
        openGroup("    public String mode() { return \"fast\"; }\n");
        clickCard("Choices.mode");
        TextField name = (TextField) first(panel(), n -> n instanceof TextField tf && "mode".equals(tf.getText()));
        interact(() -> {
            name.setText("pace");
            name.fireEvent(new javafx.event.ActionEvent());
        });
        settle();
        assertTrue(Files.readString(parameters).contains("pace()"), Files.readString(parameters));
        javafx.scene.control.Button undo = (javafx.scene.control.Button)
                find(n -> n instanceof javafx.scene.control.Button b && "↶".equals(b.getText()));
        interact(undo::fire);
        settle();
        assertTrue(Files.readString(parameters).contains("mode()"), Files.readString(parameters));
        assertTrue(first(panel(), n -> n instanceof TextField tf && "mode".equals(tf.getText())) != null,
                "the panel shows mode again: " + labels(panel()));
    }

    /** Esc closes the panel and leaves the window open. */
    @Test
    void escClosesThePanel() throws IOException {
        open("", "public static String mode = \"fast\";");
        clickCard("Parameters.mode");
        push(KeyCode.ESCAPE);
        WaitForAsyncUtils.waitForFxEvents();
        assertEquals(null, panel());
        assertTrue(card("Parameters.mode") != null, "the window stays");
    }

    private void clickCard(String qualified) {
        Node card = card(qualified);
        interact(() -> card.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, false, null)));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static Node panel() {
        return find(n -> n.getStyleClass().contains("param-panel"));
    }

    private static int showing() {
        return (int) Window.getWindows().stream().filter(Window::isShowing).count();
    }

    private static void settle() {
        WaitForAsyncUtils.sleep(1200, TimeUnit.MILLISECONDS);
        WaitForAsyncUtils.waitForFxEvents();
    }

    /** Opens the window over a bot whose one group, {@code Choices}, declares {@code methods}. */
    private void openGroup(String methods) throws IOException {
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        Files.createDirectories(config.mainPackageDir());
        String source = """
                package com.refbot.params.bot;

                import com.botmaker.bot.params.Param;

                @Param
                public class Choices {
                %s}
                """.formatted(methods);
        parameters = config.parametersPackageDir().resolve("bot/Choices.java");
        Files.createDirectories(parameters.getParent());
        Files.writeString(parameters, source);
        interact(() -> new ParametersDialog(null, config, null, null).show());
    }

    /**
     * Opens the window over a bot with a pom whose group {@code Choices} declares, marked, {@code mode} ("fast") and
     * {@code other} ("x"): one whose values are kept on this PC. Answers its groupId, this test's own, since the
     * values folder is the fork's.
     */
    private String openMarkedGroup() throws IOException {
        String groupId = "com.example.t" + System.nanoTime();
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        Files.createDirectories(config.mainPackageDir());
        Files.writeString(config.projectPath().resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%s</groupId>
                    <artifactId>refbot</artifactId>
                    <version>1.0.0</version>
                </project>
                """.formatted(groupId));
        for (String[] p : new String[][] {{"mode", "\"fast\""}, {"other", "\"x\""}}) {
            JavaParameters.add(config, null, "Choices", p[0], String.class, JavaValue.parse(p[1]).orElseThrow(), "",
                    Param.Changes.OUTSIDE_RUN).orElseThrow();
        }
        parameters = config.parametersPackageDir().resolve("bot/Choices.java");
        interact(() -> new ParametersDialog(null, config, null, null).show());
        return groupId;
    }

    /** Every label's text in {@code node}, for a failure's message. */
    private static String labels(Node node) {
        List<String> out = new java.util.ArrayList<>();
        walk(node, n -> {
            if (n instanceof Label l) out.add(l.getText());
        });
        return out.toString();
    }

    private static Node card(String qualified) {
        return find(n -> n.getStyleClass().contains("param-card") && qualified.equals(n.getUserData()));
    }

    private static Node first(Node from, Predicate<Node> test) {
        Node[] hit = new Node[1];
        walk(from, n -> {
            if (hit[0] == null && test.test(n)) hit[0] = n;
        });
        return hit[0];
    }

    private static Node find(Predicate<Node> test) {
        Window dialog = Window.getWindows().stream().filter(Window::isShowing).reduce((a, b) -> b).orElseThrow();
        Node[] hit = new Node[1];
        walk(dialog.getScene().getRoot(), n -> {
            if (hit[0] == null && test.test(n)) hit[0] = n;
        });
        return hit[0];
    }

    private static void walk(Node node, Consumer<Node> visit) {
        visit.accept(node);
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) walk(child, visit);
    }

    /** The fixture plugin, compiled against the test classpath and named by its jar's pom ({@code botmaker.plugin}). */
    private Path pluginJar() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assumeTrue(compiler != null, "no platform compiler on this JRE; the fixture plugin cannot be built");
        Path src = root.resolve("fixture-src/fixture/text/TextPlugin.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, PLUGIN);
        Path out = root.resolve("fixture-classes");
        Files.createDirectories(out);
        assertEquals(0, compiler.run(null, null, null, "-d", out.toString(), src.toString()),
                "the fixture plugin must compile");
        Path pom = out.resolve("META-INF/maven/fixture/text/pom.xml");
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project><groupId>fixture</groupId><artifactId>text</artifactId><properties>"
                + "<botmaker.plugin>fixture.text.TextPlugin</botmaker.plugin></properties></project>");

        Path jar = root.resolve("fixture-text.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jar));
             Stream<Path> walk = Files.walk(out)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                jos.putNextEntry(new JarEntry(out.relativize(p).toString().replace('\\', '/')));
                jos.write(Files.readAllBytes(p));
                jos.closeEntry();
            }
        }
        return jar;
    }
}
