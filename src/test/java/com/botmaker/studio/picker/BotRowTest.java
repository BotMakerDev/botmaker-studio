// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.plugin.HostRuns;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.core.plugin.PluginWrite;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One parameter drawn away from its bot's window: what is drawn, what is refused, and what an editor may write. */
class BotRowTest extends FxHeadlessTest {

    @TempDir Path root;
    private final List<String> said = new CopyOnWriteArrayList<>();
    private PickerBot bot;
    private BotRow row;

    @Override
    public void start(Stage stage) {
    }

    @BeforeEach
    void open() throws IOException {
        bot = PickerBot.in(root);
        row = BotRow.open(bot.dir(), bot.classpath(), said::add);
    }

    @AfterEach
    void letGo() {
        interact(row::close);
    }

    private BotRow.Drawn draw(String id) {
        AtomicReference<BotRow.Drawn> drawn = new AtomicReference<>();
        interact(() -> {
            BotRow.Drawn made = row.draw(bot.key(id));
            if (made.node() != null) new Scene(new Group(made.node()));
            drawn.set(made);
        });
        return drawn.get();
    }

    @Test
    void aRowReadsBackTheValueAsWritten() {
        Map.of("NAMES", "List.of(\"ada\", \"bob\")",
                "MODES", "List.of(Mode.FAST)",
                "AMOUNTS", "Map.ofEntries(Map.entry(\"gold\", 3))",
                "SPOT", "new Spot(\"home\", 2)",
                "DAY", "LocalDate.of(2026, 12, 22)").forEach((id, written) -> {
            BotRow.Drawn drawn = draw(id);
            assertEquals(Optional.empty(), drawn.refusal(), id);
            assertNotNull(drawn.node(), id);
            AtomicReference<Optional<JavaValue>> read = new AtomicReference<>();
            interact(() -> read.set(drawn.editor().orElseThrow().read().get()));
            // A bot's own type is spelled whole until it is written: the same value.
            assertEquals(written, read.get().orElseThrow().source().replace(PickerBot.PACKAGE + ".", ""));
        });
    }

    @Test
    void whatIsNotSetFromAwayIsRefused() {
        Map.of("KEY", BotRow.SECRET, "LOGIN", BotRow.SECRET, "COUNTED", BotRow.DURING_RUN,
                "MISSING", BotRow.GONE).forEach((id, why) -> {
            BotRow.Drawn drawn = draw(id);
            assertNull(drawn.node(), id);
            assertTrue(drawn.editor().isEmpty(), id);
            assertEquals(Optional.of(why), drawn.refusal(), id);
        });
    }

    @Test
    void aTypeNothingDeclaresIsRefusedInASentence() {
        BotRow.Drawn drawn = draw("UNDECLARED");
        assertNull(drawn.node());
        String why = drawn.refusal().orElseThrow();
        assertTrue(why.contains("UUID") && why.endsWith("."), why);
    }

    /**
     * A list of the bot's own records and a set of its own enum are grey in Studio's Parameters window too: the same
     * reason is told.
     */
    @Test
    void whatStudioCannotSetIsRefusedWithItsReason() {
        Map.of("SPOTS", "Written by hand as List.of(new Spot(",
                "MODE_SET", "Type argument Mode is not a known value type.").forEach((id, reason) -> {
            BotRow.Drawn drawn = draw(id);
            assertNull(drawn.node(), id);
            String why = drawn.refusal().orElseThrow();
            assertTrue(why.startsWith(reason), why);
        });
    }

    /** What is edited is read, still in the bot's plugins: an event runs outside any work the row bound. */
    @Test
    void anEditIsRead() {
        BotRow.Drawn drawn = draw("NAMES");
        AtomicReference<Optional<JavaValue>> read = new AtomicReference<>();
        interact(() -> {
            text(drawn.node()).setText("ada\ncleo");
            read.set(drawn.editor().orElseThrow().read().get());
        });
        assertEquals("List.of(\"ada\", \"cleo\")", read.get().orElseThrow().source());
    }

    /**
     * A picker may set its plugin's other parameter: that is this PC's value, and the bot's code keeps its author's.
     */
    @Test
    void anotherParameterIsWrittenOnThisPc() throws IOException {
        Map<Path, String> before = bot.files();
        assertEquals(Optional.empty(), row.write(new PluginWrite.SetValue("fixture.picker.PickerValue$Id.PLACE",
                JavaValue.parse("\"mine\"").orElseThrow())));
        assertEquals(Optional.of("\"mine\""), bot.values().body(bot.place()));
        assertEquals(before, bot.files());
    }

    /** Everything else a plugin's editor may ask to write is the bot's code; a blank id is no parameter's. */
    @Test
    void theBotsCodeIsNotWritten() throws IOException {
        Map<Path, String> before = bot.files();
        JavaValue value = JavaValue.parse("\"x\"").orElseThrow();
        for (PluginWrite write : List.of(new PluginWrite.Add("fixture.Pictures", "ORE", "java.lang.String", value),
                new PluginWrite.SetValue("fixture.Pictures", value), new PluginWrite.SetValue("", value),
                new PluginWrite.Create("fixture.Pictures"))) {
            assertEquals(Optional.of(BotRow.ON_THE_PC), row.write(write));
        }
        assertEquals(before, bot.files());
        assertEquals(Optional.empty(), bot.values().body(bot.key("NAMES")));
    }

    /** What a plugin says in the status bar is told to who is looking. */
    @Test
    void aPluginsWordsAreTold() {
        draw("NAMES");
        interact(() -> HostRuns.status("Nothing was found."));
        assertEquals(List.of("Nothing was found."), said);
    }

    /** Closed, the process's own plugins answer again and the bot's are let go. */
    @Test
    void aClosedRowLetsItsPluginsGo() {
        PluginSet own = PluginHost.shown();
        draw("NAMES");
        PluginSet bound = PluginHost.shown();
        assertNotSame(own, bound);
        assertEquals(1, bound.plugins().size());
        interact(row::close);
        assertSame(own, PluginHost.shown());
        assertTrue(bound.plugins().isEmpty());
    }

    private static TextInputControl text(Node in) {
        return in instanceof TextArea area ? area : (TextInputControl) in.lookup(".text-area");
    }
}
