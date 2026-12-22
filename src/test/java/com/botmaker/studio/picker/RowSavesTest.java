// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.plugin.PluginWrite;
import com.botmaker.core.project.params.ParamDeclaration;
import com.botmaker.core.project.params.ThisPcValues;
import com.botmaker.core.project.vcs.ProjectVcs;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.studio.core.EditorState;
import com.botmaker.studio.ui.app.params.ValueEditors;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** When a pick is written, and over what. */
class RowSavesTest extends PickerFxTest {

    @TempDir Path root;
    private PickerBot bot;
    private BotRow row;
    private RowSaves saves;
    private final Hand clock = new Hand();
    private final List<String> told = new ArrayList<>();
    private Node shown;

    /** A clock moved by the test. */
    private static final class Hand implements RowSaves.Clock {
        private long now;
        private long due;
        private Runnable work;

        @Override
        public Runnable after(Duration wait, Runnable later) {
            due = now + wait.toMillis();
            work = later;
            return () -> work = null;
        }

        void pass(long millis) {
            now += millis;
            if (work == null || now < due) return;
            Runnable ready = work;
            work = null;
            ready.run();
        }
    }

    @BeforeEach
    void open() throws IOException {
        bot = PickerBot.in(root);
        row = BotRow.open(bot.dir(), bot.classpath(), told::add);
    }

    @AfterEach
    void letGo() {
        interact(row::close);
    }

    private void draw(String id) {
        interact(() -> saves(bot.key(id), row.draw(bot.key(id))));
    }

    private void saves(ParamKey key, BotRow.Drawn drawn) {
        show(drawn);
        saves = new RowSaves(row, key, drawn, clock, new RowSaves.Told() {
            @Override
            public void saved() {
                told.add("saved");
            }

            @Override
            public void refused(String why) {
                told.add(why);
            }

            @Override
            public void redrawn(BotRow.Drawn again) {
                told.add("redrawn");
                show(again);
            }
        });
    }

    private void show(BotRow.Drawn drawn) {
        shown = drawn.node();
        if (shown != null) new Scene(new Group(shown));
    }

    private void type(String text) {
        interact(() -> {
            text().setText(text);
            saves.touched();
        });
    }

    private void pass(long millis) {
        interact(() -> clock.pass(millis));
    }

    private TextInputControl text() {
        return shown instanceof TextInputControl field ? field : (TextInputControl) shown.lookup(".text-input");
    }

    private Optional<String> kept(String id) {
        return bot.values().body(bot.key(id));
    }

    private List<String> commits() throws IOException {
        BotValues values = bot.values();
        return values.folder().toFile().isDirectory() ? new ProjectVcs(values.folder()).history().stream()
                .map(each -> each.message()).filter(each -> each.startsWith("Set ")).toList() : List.of();
    }

    @Test
    void aPickIsWrittenOnceNothingWasTouchedForAWhile() throws IOException {
        Map<Path, String> code = bot.files();
        draw("NAMES");
        type("ada\ncleo");
        pass(399);
        type("ada\ncleo\ndan");
        pass(399);
        assertEquals(Optional.empty(), kept("NAMES"));
        pass(1);
        assertEquals(Optional.of("List.of(\"ada\", \"cleo\", \"dan\")"), kept("NAMES"));
        assertEquals(List.of("Set names from the phone"), commits());
        assertEquals(List.of("saved"), told);

        type("eve");
        pass(400);
        assertEquals(Optional.of("List.of(\"eve\")"), kept("NAMES"), "over its own last write");
        type("ada\nbob");
        pass(400);
        assertEquals(Optional.of("List.of(\"ada\", \"bob\")"), kept("NAMES"), "back to what it was drawn from");
        assertEquals(List.of("saved", "saved", "saved"), told);
        assertEquals(code, bot.files());
    }

    /** A finger that only scrolled the row is no pick, though the editor may spell the value otherwise. */
    @Test
    void whatNobodyChangedIsNotWritten() throws IOException {
        AtomicReference<JavaValue> said = new AtomicReference<>(java("java.util.List.of(\"ada\", \"bob\")"));
        interact(() -> saves(bot.key("NAMES"), reading(() -> Optional.of(said.get()), bot.key("NAMES"))));
        interact(saves::touched);
        pass(400);
        assertEquals(List.of(), commits());

        // What a touch set off and only came later, such as a picture being loaded, is written on leaving.
        interact(() -> said.set(java("java.util.List.of(\"cleo\")")));
        pass(400);
        interact(saves::leave);
        assertEquals(Optional.of("java.util.List.of(\"cleo\")"), kept("NAMES"));
    }

    /** What an editor turned into by itself, with no finger on it, is nobody's pick. */
    @Test
    void anUntouchedRowIsNotWritten() {
        draw("NAMES");
        interact(() -> text().setText("cleo"));
        pass(400);
        interact(saves::leave);
        assertEquals(Optional.empty(), kept("NAMES"));
        assertEquals(List.of(), told);
    }

    @Test
    void anEditorThatSaysNothingWritesNothing() throws IOException {
        AtomicReference<Optional<JavaValue>> said = new AtomicReference<>(Optional.of(java("java.util.List.of(\"ada\")")));
        interact(() -> saves(bot.key("NAMES"), reading(said::get, bot.key("NAMES"))));
        said.set(Optional.empty());
        interact(saves::touched);
        pass(400);
        interact(saves::leave);
        assertEquals(List.of(), commits());
        assertEquals(List.of(), told);
    }

    @Test
    void leavingWritesWhatWasJustPicked() throws IOException {
        draw("DAY");
        interact(() -> {
            DatePicker day = shown instanceof DatePicker one ? one : (DatePicker) shown.lookup(".date-picker");
            day.setValue(LocalDate.of(2027, 1, 2));
            saves.touched();
            saves.leave();
        });
        assertEquals(Optional.of("LocalDate.of(2027, 1, 2)"), kept("DAY"));
        pass(400);
        interact(saves::touched);
        pass(400);
        assertEquals(List.of("Set day from the phone"), commits(), "once");
        assertEquals(List.of("saved"), told);
    }

    /** The computer's value is kept, shown, and the next pick goes over it. */
    @Test
    void aValueSetOnTheComputerMeanwhileIsKeptAndShown() {
        draw("NAMES");
        type("cleo");
        onTheComputer(bot.key("NAMES"), "List.of(\"zoe\")");
        pass(400);
        assertEquals(Optional.of("List.of(\"zoe\")"), kept("NAMES"));
        assertEquals(List.of(BotValues.CHANGED_MEANWHILE, "redrawn"), told);
        assertEquals("zoe", text().getText().strip());

        type("zoe\ncleo");
        pass(400);
        assertEquals(Optional.of("List.of(\"zoe\", \"cleo\")"), kept("NAMES"));
    }

    @Test
    void leavingNeverWritesOverTheComputersValue() {
        draw("NAMES");
        type("cleo");
        onTheComputer(bot.key("NAMES"), "List.of(\"zoe\")");
        interact(saves::leave);
        assertEquals(Optional.of("List.of(\"zoe\")"), kept("NAMES"));
        assertEquals(List.of(BotValues.CHANGED_MEANWHILE), told);
    }

    /** A parameter the author removed meanwhile: said, and what is drawn in its place says it too. */
    @Test
    void aParameterRemovedMeanwhileIsSaid() throws IOException {
        draw("NAMES");
        type("cleo");
        Path choices = bot.files().keySet().stream().filter(file -> file.endsWith("Choices.java")).findFirst()
                .orElseThrow();
        Files.writeString(choices, Files.readString(choices)
                .replace("@RefbotParam(RefbotParam.Id.NAMES)", ""));
        pass(400);
        assertEquals(List.of(BotRow.GONE, "redrawn"), told);
        assertNull(shown);
        interact(saves::leave);
        assertEquals(2, told.size());
    }

    /** A picker may set its plugin's other parameter beside its own: both are kept, each a change to undo. */
    @Test
    void aPickerThatSetsTwoWritesBoth() throws IOException {
        Map<Path, String> code = bot.files();
        draw("ROOM");
        type("7");
        pass(400);
        assertEquals(Optional.of("7L"), kept("ROOM"));
        assertEquals(Optional.of("\"room 7\""), bot.values().body(bot.place()));
        assertEquals(List.of("Set room from the phone", "Set place from the phone"), commits());
        assertEquals(List.of("saved"), told);
        assertEquals(code, bot.files());
    }

    /** An editor that writes its own row's value by its plugin's hand has not changed it on the computer. */
    @Test
    void aRowItsOwnEditorWroteIsStillItsOwn() {
        interact(() -> saves(bot.place(), row.draw(bot.place())));
        interact(() -> assertEquals(Optional.empty(), row.write(
                new PluginWrite.SetValue("fixture.picker.PickerValue$Id.PLACE", java("\"attic\"")))));
        type("cellar");
        pass(400);
        assertEquals(Optional.of("\"cellar\""), bot.values().body(bot.place()));
        assertEquals(List.of("saved"), told);
    }

    /** Its plugin's hand goes over the computer's value no more than a pick does. */
    @Test
    void aRowItsOwnEditorWritesKeepsTheComputersValue() {
        interact(() -> saves(bot.place(), row.draw(bot.place())));
        onTheComputer(bot.place(), "\"cellar\"");
        interact(() -> assertEquals(Optional.of(BotValues.CHANGED_MEANWHILE), row.write(
                new PluginWrite.SetValue("fixture.picker.PickerValue$Id.PLACE", java("\"attic\"")))));
        assertEquals(Optional.of("\"cellar\""), bot.values().body(bot.place()));
    }

    /** What a row left long ago showed holds back no picker that sets the same parameter now. */
    @Test
    void aRowThatWasLeftStopsNoOther() {
        interact(() -> saves(bot.place(), row.draw(bot.place())));
        interact(saves::leave);
        onTheComputer(bot.place(), "\"cellar\"");
        draw("ROOM");
        type("7");
        pass(400);
        assertEquals(Optional.of("\"room 7\""), bot.values().body(bot.place()));
    }

    /** The row of {@code key}, whose editor says what the test says. */
    private BotRow.Drawn reading(Supplier<Optional<JavaValue>> says, ParamKey key) {
        BotRow.Drawn drawn = row.draw(key);
        return new BotRow.Drawn(drawn.node(), Optional.of(new ValueEditors.Editor(drawn.node(), says)),
                Optional.empty());
    }

    private void onTheComputer(ParamKey key, String value) {
        EditorState state = new EditorState();
        state.setSourcePath(bot.config().sourceRoot());
        ParamDeclaration declared = ThisPcValues.of(bot.config(), state).orElseThrow().byPlace().values().stream()
                .filter(each -> each.key().equals(key)).findFirst().orElseThrow();
        assertEquals(Optional.empty(), bot.values().write(declared, java(value), "Set on the computer"));
    }

    private static JavaValue java(String written) {
        return JavaValue.parse(written).orElseThrow();
    }
}
