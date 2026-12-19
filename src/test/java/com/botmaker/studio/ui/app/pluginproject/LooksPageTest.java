// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.studio.parser.EditorFixture;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.MenuButton;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A type's <i>Looks like</i> tab over a showcase that holds the greeter's sample, as the archetype's showcase does
 * ({@code Greeting greeting = Greeting.to("World")}): its palette block and its slot are drawn, a click opens the
 * plugin's editor in the inspector, a pick writes the showcase and sends nothing to the plugin, and a plugin that does
 * not build says its first error. The greeter stands here as {@link LooksFixture.Greeting} and a plugin compiled in
 * the test whose one editor claims it: Studio's tests have no archetype jar on their path.
 */
class LooksPageTest extends FxHeadlessTest {

    private static final String GREETING = "com.botmaker.studio.ui.app.pluginproject.LooksFixture$Greeting";
    private static final Member TO = new Member(GREETING, "to",
            "(Ljava/lang/String;)Lcom/botmaker/studio/ui/app/pluginproject/LooksFixture$Greeting;");
    private static final Member HELLO = new Member(GREETING, "hello",
            "()Lcom/botmaker/studio/ui/app/pluginproject/LooksFixture$Greeting;");
    private static final Member LOUDLY = new Member(GREETING, "loudly",
            "()Lcom/botmaker/studio/ui/app/pluginproject/LooksFixture$Greeting;");

    private static final String LOOKS = """
            package com.showcase;

            import com.botmaker.studio.ui.app.pluginproject.LooksFixture.Greeting;

            public class Looks {
                static void greeting() {
                    Greeting greeting = Greeting.to("World");
                }
            }
            """;

    private static final String PLUGIN = """
            package fixture.greet;

            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.EditorHolder;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.slot.SlotEditor;
            import com.botmaker.studio.ui.app.pluginproject.LooksFixture;
            import javafx.scene.control.Label;
            import java.util.List;

            public final class GreetPlugin extends DeclaredPlugin {
                public GreetPlugin() {
                    super(StudioPlugin.declare().editors(Editors.class));
                }

                public static final class Editors implements EditorHolder {
                    @Override
                    public List<SlotEditor> editors() {
                        return List.of(SlotEditor.forType(LooksFixture.Greeting.class)
                                .draw(() -> ctx -> new Label("Who to greet: "
                                        + ctx.value(Object.class).map(Object::toString).orElse(""))));
                    }
                }
            }
            """;

    @TempDir Path root;
    private Stage stage;
    private EditorFixture looks;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
    }

    @BeforeEach
    void bindTheGreeter() throws IOException {
        PluginHost.bind(List.of(pluginJar().toString()), null);
    }

    @AfterEach
    void unbind() {
        PluginHost.unbind();
    }

    @Test
    void theGreetersTabShowsItsBlockAndItsSlot() {
        Node page = show(greeting(), "");
        assertTrue(texts(page).contains("Palette  ▸  util"), "the palette's category heads the block");
        assertTrue(texts(page).contains("loudly"), "the type's palette block is drawn");
        // The canvas draws the method as the bot editor does: its local, and the slot by the plugin's editor.
        assertTrue(texts(page).containsAll(List.of("greeting", "Greeting", "=", "Who to greet: ")),
                "the sample's slot is drawn: " + texts(page));
        // The slot is open in the inspector: the plugin's editor as a chip, and what it draws.
        assertTrue(lookupAll(page, ToggleButton.class).stream().anyMatch(c -> c.getText().equals("Editor · greet-plugin")),
                "the editor that claims the slot is a chip");
        assertTrue(texts(page).contains("The slot of LooksFixture.Greeting"), "the inspector is on the slot");
    }

    @Test
    void aPickWritesTheShowcaseAndNotThePlugin() {
        Node page = show(greeting(), "");
        MenuButton change = lookupAll(page, MenuButton.class).getFirst();
        assertEquals(List.of("Greeting.hello()", "Greeting.to(String)"),
                change.getItems().stream().map(i -> i.getText()).sorted().toList());
        interact(() -> change.getItems().stream().filter(i -> i.getText().contains("hello")).findFirst()
                .orElseThrow().fire());
        assertNotNull(looks.lastCode, "the pick is written");
        assertTrue(looks.lastCode.contains("Greeting.hello()"), looks.lastCode);
        // The tab holds no channel to the plugin (no TypePage.Edits): the one write is the showcase's Looks.
        assertTrue(looks.lastCode.startsWith("package com.showcase;"), "the showcase's file is the one written");
    }

    @Test
    void aFailedBuildShowsItsError() {
        Node page = show(greeting(), "cannot find symbol: Greeting.to\n  at Greeting.java:12");
        assertTrue(texts(page).stream().anyMatch(t -> t.startsWith("Doesn't build: cannot find symbol: Greeting.to")
                && !t.contains("Greeting.java:12")), "the first error, and only it");
    }

    private Node show(TypeView type, String failure) {
        Node[] shown = new Node[1];
        interact(() -> {
            looks = new EditorFixture(LOOKS, root.resolve("src/main/java/com/showcase/Looks.java"));
            CodeEditorService context = looks.context();
            PluginSet plugins = PluginHost.current();
            shown[0] = LooksPage.of(type, failure, "Making the showcase bot…", new LooksPage.Showcase() {
                @Override
                public CodeEditorService context() {
                    return context;
                }

                @Override
                public PluginSet plugins() {
                    return plugins;
                }
            });
            stage.setScene(new Scene(new StackPane((Parent) shown[0]), 900, 600));
            stage.show();
        });
        return shown[0];
    }

    private static TypeView greeting() {
        GlueStep offer = new GlueStep(GlueKind.PALETTE, "offer", GREETING, List.of(), List.of("util"), "x.java", 1);
        return new TypeView(GREETING, List.of(), List.of(), List.of(), List.of(), List.of(offer),
                List.of(new LibraryMember(TO, Role.FACTORY), new LibraryMember(HELLO, Role.FACTORY),
                        new LibraryMember(LOUDLY, Role.BUILDER)));
    }

    private static List<String> texts(Node page) {
        // A literal on the canvas draws as a field, every other word as a label.
        return Stream.concat(lookupAll(page, Labeled.class).stream().map(Labeled::getText),
                lookupAll(page, TextInputControl.class).stream().map(TextInputControl::getText)).toList();
    }

    private static <T extends Node> List<T> lookupAll(Node node, Class<T> kind) {
        List<T> found = new ArrayList<>();
        collect(node, kind, found);
        return found;
    }

    private static <T extends Node> void collect(Node node, Class<T> kind, List<T> found) {
        if (kind.isInstance(node)) found.add(kind.cast(node));
        if (node instanceof javafx.scene.control.ScrollPane scroll && scroll.getContent() != null) {
            collect(scroll.getContent(), kind, found);
        }
        if (node instanceof javafx.scene.control.SplitPane split) {
            split.getItems().forEach(n -> collect(n, kind, found));
        }
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(n -> collect(n, kind, found));
    }

    private Path pluginJar() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assumeTrue(compiler != null, "no platform compiler on this JRE; the fixture plugin cannot be built");
        Path src = root.resolve("fixture-src/fixture/greet/GreetPlugin.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, PLUGIN);
        Path out = root.resolve("fixture-classes");
        Files.createDirectories(out);
        assertEquals(0, compiler.run(null, null, null, "-d", out.toString(), src.toString()),
                "the fixture plugin must compile");
        Path pom = out.resolve("META-INF/maven/fixture/greet/pom.xml");
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project><groupId>fixture</groupId><artifactId>greet-plugin</artifactId><properties>"
                + "<botmaker.plugin>fixture.greet.GreetPlugin</botmaker.plugin></properties></project>");
        Path jar = root.resolve("fixture-greet.jar");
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
