// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.Param;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.plugin.HostFolders;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.plugin.api.StudioPlugin;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A bot on disk with a parameter of each kind a picker meets, and the plugin that draws its texts, numbers and dates,
 * compiled here. No editor of it commits by itself.
 */
record PickerBot(ProjectConfig config, Coordinate coordinate, List<String> classpath) {

    static final String PACKAGE = "com.refbot.params.bot";

    private static final String PLUGIN = """
            package fixture.picker;

            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.EditorHolder;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.ValueHolder;
            import com.botmaker.plugin.api.slot.SlotEditor;
            import com.botmaker.plugin.api.source.ManagedValue;
            import com.botmaker.plugin.api.value.PluginType;
            import javafx.scene.control.DatePicker;
            import javafx.scene.control.TextField;
            import java.time.LocalDate;
            import java.util.List;

            public final class PickerPlugin extends DeclaredPlugin {
                public PickerPlugin() {
                    super(StudioPlugin.declare().types(Types.class).editors(Editors.class).values(Values.class));
                }

                /** The plugin's own parameter in the bot: the only kind an editor of its may set beside its own. */
                public static final class Values implements ValueHolder {
                    static final ManagedValue<String> PLACE = ManagedValue.param(PickerValue.Id.PLACE)
                            .in(PickerValue.Holder.PLACES).startsAs(Values::place).shown("Place").because("Test.");

                    static String place() {
                        return "home";
                    }

                    @Override
                    public List<ManagedValue<?>> values() {
                        return List.of(PLACE);
                    }
                }

                public static final class Types implements TypeHolder {
                    @Override
                    public List<PluginType<?>> types() {
                        return List.of(
                                PluginType.value(String.class).fresh(() -> "")
                                        .editor(() -> ctx -> new TextField()).writtenAsLiteral(),
                                PluginType.value(Integer.class).fresh(() -> 0)
                                        .editor(() -> ctx -> new TextField()).writtenAsLiteral(),
                                PluginType.value(Long.class).fresh(() -> 0L)
                                        .editor(() -> ctx -> new TextField()).writtenAsLiteral(),
                                PluginType.value(LocalDate.class).fresh(() -> LocalDate.of(2000, 1, 1))
                                        .editor(() -> ctx -> new DatePicker())
                                        .writtenAs(LocalDate::of, LocalDate::getYear, LocalDate::getMonthValue,
                                                LocalDate::getDayOfMonth));
                    }
                }

                public static final class Editors implements EditorHolder {
                    @Override
                    public List<SlotEditor> editors() {
                        return List.of(
                                SlotEditor.forType(String.class).draw(() -> ctx -> {
                                    TextField field = new TextField(ctx.value(String.class).orElse(""));
                                    field.textProperty().addListener((o, was, is) -> ctx.set(is));
                                    return field;
                                }),
                                SlotEditor.forType(Integer.class).draw(() -> ctx -> {
                                    TextField field = new TextField("" + ctx.value(Integer.class).orElse(0));
                                    field.textProperty().addListener((o, was, is) -> ctx.set(Integer.valueOf(is)));
                                    return field;
                                }),
                                SlotEditor.forType(LocalDate.class).draw(() -> ctx -> {
                                    DatePicker day = new DatePicker(ctx.value(LocalDate.class).orElse(null));
                                    day.valueProperty().addListener((o, was, is) -> ctx.set(is));
                                    return day;
                                }),
                                // Sets the plugin's place beside its own value.
                                SlotEditor.forType(Long.class).draw(() -> ctx -> {
                                    TextField field = new TextField("" + ctx.value(Long.class).orElse(0L));
                                    field.textProperty().addListener((o, was, is) -> {
                                        ctx.set(Long.valueOf(is));
                                        ctx.services().pluginValues().open(Values.PLACE)
                                                .ifPresent(place -> place.set("room " + is));
                                    });
                                    return field;
                                }));
                    }
                }
            }
            """;

    private static final String MARKER = """
            package fixture.picker;

            import com.botmaker.plugin.api.managed.ManagedId;
            import com.botmaker.plugin.api.managed.ManagedMarker;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;

            @ManagedMarker
            @Retention(RetentionPolicy.RUNTIME)
            @Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD})
            public @interface PickerValue {
                Id value();

                enum Id implements ManagedId<Holder> { PLACE }

                enum Holder { PLACES }
            }
            """;

    private static final String PLACES = """
            package com.refbot.params.fixture.picker;

            import com.botmaker.bot.params.Param;
            import fixture.picker.PickerValue;

            @Param
            public class Places {

                @PickerValue(PickerValue.Id.PLACE)
                public String place() {
                    return "home";
                }
            }
            """;

    private static final String CHOICES = """
            package com.refbot.params.bot;

            import com.botmaker.bot.params.Param;
            import com.botmaker.bot.secrets.Secret;
            import java.time.LocalDate;
            import java.util.List;
            import java.util.Map;
            import java.util.Set;
            import java.util.UUID;

            @Param
            public class Choices {

                @RefbotParam(RefbotParam.Id.NAMES)
                public List<String> names() {
                    return List.of("ada", "bob");
                }

                @RefbotParam(RefbotParam.Id.MODES)
                public List<Mode> modes() {
                    return List.of(Mode.FAST);
                }

                @RefbotParam(RefbotParam.Id.MODE_SET)
                public Set<Mode> modeSet() {
                    return Set.of(Mode.FAST);
                }

                @RefbotParam(RefbotParam.Id.AMOUNTS)
                public Map<String, Integer> amounts() {
                    return Map.ofEntries(Map.entry("gold", 3));
                }

                @RefbotParam(RefbotParam.Id.SPOT)
                public Spot spot() {
                    return new Spot("home", 2);
                }

                @RefbotParam(RefbotParam.Id.DAY)
                public LocalDate day() {
                    return LocalDate.of(2026, 12, 22);
                }

                @RefbotParam(RefbotParam.Id.ROOM)
                public Long room() {
                    return 1L;
                }

                @RefbotParam(RefbotParam.Id.SPOTS)
                public List<Spot> spots() {
                    return List.of(new Spot("home", 2), new Spot("mine", 5));
                }

                @RefbotParam(RefbotParam.Id.UNDECLARED)
                public UUID undeclared() {
                    return UUID.randomUUID();
                }

                @RefbotParam(RefbotParam.Id.KEY)
                public Secret key() {
                    return Secret.of("shop");
                }

                @RefbotParam(RefbotParam.Id.LOGIN)
                public Login login() {
                    return new Login("ada", Secret.of("shop"));
                }

                @Param.Shown(changes = Param.Changes.DURING_RUN)
                @RefbotParam(RefbotParam.Id.COUNTED)
                public Integer counted() {
                    return 4;
                }
            }
            """;

    /** Writes the bot below {@code root}, with a groupId of its own: the values of this PC are the test JVM's. */
    static PickerBot in(Path root) throws IOException {
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        Files.createDirectories(config.mainPackageDir());
        String groupId = "com.example.t" + System.nanoTime();
        Files.writeString(config.projectPath().resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%s</groupId>
                    <artifactId>refbot</artifactId>
                    <version>1.0.0</version>
                </project>
                """.formatted(groupId));
        Path params = config.parametersPackageDir().resolve("bot");
        Files.createDirectories(params);
        Files.writeString(params.resolve("Choices.java"), CHOICES);
        Path places = config.parametersPackageDir().resolve("fixture/picker/Places.java");
        Files.createDirectories(places.getParent());
        Files.writeString(places, PLACES);
        Files.writeString(params.resolve("Mode.java"), "package " + PACKAGE + ";\n\npublic enum Mode { FAST, SLOW }\n");
        Files.writeString(params.resolve("Spot.java"),
                "package " + PACKAGE + ";\n\npublic record Spot(String name, Integer level) {\n}\n");
        Files.writeString(params.resolve("Login.java"), "package " + PACKAGE + ";\n\n"
                + "import com.botmaker.bot.secrets.Secret;\n\npublic record Login(String name, Secret word) {\n}\n");
        Files.writeString(params.resolve("RefbotParam.java"), """
                package com.refbot.params.bot;

                import com.botmaker.bot.params.Param;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Param.Marker
                @Retention(RetentionPolicy.RUNTIME)
                @Target(ElementType.METHOD)
                public @interface RefbotParam {
                    Id value();

                    enum Id {
                        NAMES, MODES, MODE_SET, AMOUNTS, SPOT, DAY, ROOM, SPOTS, UNDECLARED, KEY, LOGIN, COUNTED
                    }
                }
                """);
        return new PickerBot(config, Coordinate.of(groupId, "refbot"),
                List.of(pluginJar(root).toString(), jarOf(Param.class), jarOf(StudioPlugin.class)));
    }

    Path dir() {
        return config.projectPath();
    }

    ParamKey key(String id) {
        return new ParamKey(coordinate, id);
    }

    /** The plugin's own parameter. */
    ParamKey place() {
        return new ParamKey(Coordinate.of("fixture", "picker"), "PLACE");
    }

    /** What this PC keeps of the bot. */
    BotValues values() {
        return BotValues.of(HostFolders.root(), coordinate);
    }

    /** Every file of the bot's folder with its text. */
    Map<Path, String> files() throws IOException {
        Map<Path, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(dir())) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) files.put(file, Files.readString(file));
        }
        return files;
    }

    private static String jarOf(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path pluginJar(Path root) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assumeTrue(compiler != null, "no platform compiler on this JRE; the fixture plugin cannot be built");
        Path source = root.resolve("fixture-src/fixture/picker/PickerPlugin.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, PLUGIN);
        Path marker = source.resolveSibling("PickerValue.java");
        Files.writeString(marker, MARKER);
        Path out = root.resolve("fixture-classes");
        Path pom = out.resolve("META-INF/maven/fixture/picker/pom.xml");
        Files.createDirectories(pom.getParent());
        assertEquals(0, compiler.run(null, null, null, "-d", out.toString(), source.toString(), marker.toString()),
                "the fixture plugin must compile");
        Files.writeString(pom, "<project><groupId>fixture</groupId><artifactId>picker</artifactId><properties>"
                + "<botmaker.plugin>fixture.picker.PickerPlugin</botmaker.plugin></properties></project>");
        Path jar = root.resolve("fixture-picker.jar");
        try (JarOutputStream packed = new JarOutputStream(Files.newOutputStream(jar));
             Stream<Path> walk = Files.walk(out)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                packed.putNextEntry(new JarEntry(out.relativize(file).toString().replace('\\', '/')));
                packed.write(Files.readAllBytes(file));
                packed.closeEntry();
            }
        }
        return jar;
    }
}
