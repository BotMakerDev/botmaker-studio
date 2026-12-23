// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.CoreJson;
import com.botmaker.core.pilot.picker.PickerMessage.Back;
import com.botmaker.core.pilot.picker.PickerMessage.Closed;
import com.botmaker.core.pilot.picker.PickerMessage.Finger;
import com.botmaker.core.pilot.picker.PickerMessage.Leave;
import com.botmaker.core.pilot.picker.PickerMessage.Move;
import com.botmaker.core.pilot.picker.PickerMessage.Next;
import com.botmaker.core.pilot.picker.PickerMessage.Page;
import com.botmaker.core.pilot.picker.PickerMessage.Picture;
import com.botmaker.core.pilot.picker.PickerMessage.Refused;
import com.botmaker.core.pilot.picker.PickerMessage.Said;
import com.botmaker.core.pilot.picker.PickerMessage.Saved;
import com.botmaker.core.pilot.picker.PickerMessage.ToPhone;
import com.botmaker.core.pilot.picker.PickerMessage.Typed;
import com.botmaker.core.pilot.picker.PickerStart;
import com.botmaker.core.pilot.picker.Pickers;
import com.botmaker.core.run.JavaCommand;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The real program, started as the core starts it and heard as a phone hears it. Nobody agreed to run the bot's plugin
 * on this PC and the program asks nobody, so its rows are the host's own.
 */
@Timeout(90)
class PickerProgramTest {

    private static final String PHONE = "phone";
    private static final Page PAGE = new Page(360, 640, 2, true);

    @TempDir
    Path root;

    private PickerBot bot;
    private Pickers pickers;
    /** What ran before the test: another test class of the same JVM can leave its core running. */
    private List<ProcessHandle> before;

    @BeforeEach
    void aBot() throws IOException {
        before = ProcessHandle.current().children().toList();
        bot = PickerBot.in(root);
        pickers = new Pickers(dir -> bot.classpath());
    }

    @AfterEach
    void close() {
        pickers.close();
    }

    /** One opened parameter on a phone that shows each picture and asks for the next. */
    private final class Phone {
        private final BlockingQueue<ToPhone> told = new LinkedBlockingQueue<>();
        private final List<ToPhone> others = new ArrayList<>();
        private final List<String> said = new ArrayList<>();
        private final Pickers.Session session;
        private Picture last;

        private Phone(Path folder, String parameter) {
            session = pickers.open(PHONE, folder, bot.key(parameter), PAGE, told::add);
        }

        private Phone(String parameter) {
            this(bot.dir(), parameter);
        }

        /** The facts of the next picture; anything else told before it is kept in {@link #others}. */
        private JsonNode picture() throws Exception {
            for (ToPhone next = next(); ; next = next()) {
                if (next instanceof Picture picture) {
                    last = picture;
                    session.send(new Next());
                    return facts();
                }
                keep(next);
            }
        }

        private void keep(ToPhone next) {
            if (next instanceof Said line) said.add(line.line());
            else others.add(next);
        }

        private JsonNode facts() throws IOException {
            return new ObjectMapper().readTree(last.facts());
        }

        /** The next that is no picture and no line. */
        private ToPhone other() throws Exception {
            while (others.isEmpty()) {
                ToPhone next = next();
                if (next instanceof Picture picture) {
                    last = picture;
                    session.send(new Next());
                } else {
                    keep(next);
                }
            }
            return others.removeFirst();
        }

        private ToPhone next() throws InterruptedException {
            ToPhone next = told.poll(30, TimeUnit.SECONDS);
            assertNotNull(next, "nothing was told");
            return next;
        }

        private void tap(double x, double y) {
            session.send(new Finger(Move.DOWN, x, y));
            session.send(new Finger(Move.UP, x, y));
        }

        /** The latest facts once the program has said nothing for a while. */
        private JsonNode settled() throws Exception {
            for (ToPhone next = told.poll(700, TimeUnit.MILLISECONDS); next != null;
                 next = told.poll(700, TimeUnit.MILLISECONDS)) {
                if (next instanceof Picture picture) {
                    last = picture;
                    session.send(new Next());
                } else {
                    keep(next);
                }
            }
            return facts();
        }
    }

    private static List<String> texts(JsonNode facts) {
        List<String> texts = new ArrayList<>();
        facts.get("fields").forEach(field -> texts.add(field.get("text").asText()));
        return texts;
    }

    /** What this PC keeps of a parameter; fails when it keeps the author's value. */
    private String kept(String parameter) {
        return bot.values().body(bot.key(parameter)).orElseThrow();
    }

    /** The only one the test started that runs. */
    private ProcessHandle program() {
        List<ProcessHandle> all = ProcessHandle.current().children()
                .filter(child -> child.isAlive() && !before.contains(child)).toList();
        assertEquals(1, all.size());
        return all.getFirst();
    }

    @Test
    void aRowAddedIsKept() throws Exception {
        Phone phone = new Phone("AMOUNTS");
        JsonNode first = phone.picture();
        assertEquals(360, first.get("width").asInt());
        assertEquals(640, first.get("height").asInt());
        assertEquals(List.of("gold", "3"), texts(first));
        byte[] start = {(byte) 0xff, (byte) 0xd8};
        assertArrayEquals(start, new byte[] {phone.last.jpeg()[0], phone.last.jpeg()[1]}, "a JPEG");

        JsonNode row = first.get("fields").get(0);
        double x = row.get("x").asDouble() + 15;
        double y = row.get("y").asDouble() + row.get("height").asDouble();
        JsonNode now = first;
        // The button that adds a row is somewhere below the last one.
        for (double down = 8; texts(now).size() < 4 && down < 80; down += 10) {
            phone.tap(x, y + down);
            now = phone.settled();
        }
        assertEquals(4, texts(now).size(), "no row was added");

        phone.session.send(new Typed(now.get("fields").get(2).get("id").asInt(), "épée"));
        phone.session.send(new Typed(now.get("fields").get(3).get("id").asInt(), "7"));
        phone.session.send(new Back());
        ToPhone end = phone.other();
        while (end instanceof Saved) end = phone.other();
        assertEquals(new Closed(), end);
        String kept = kept("AMOUNTS");
        assertTrue(kept.contains("Map.entry(\"gold\", 3), Map.entry(\"épée\", 7)"), kept);
        ProcessHandle program = program();

        // Another of the bot's parameters, by the same program.
        JsonNode spot = new Phone("SPOT").picture();
        assertTrue(spot.get("fields").get(0).get("id").asInt() > now.get("fields").get(3).get("id").asInt(),
                "an id is never given twice");
        assertEquals(program, program());
    }

    /** A text typed just before the row is left is kept, though the wait before a save is not over. */
    @Test
    void leavingKeepsWhatWasJustTyped() throws Exception {
        Phone phone = new Phone("NAMES");
        JsonNode first = phone.picture();
        assertEquals(List.of("ada\nbob"), texts(first));
        assertEquals(1, phone.said.size(), "the plugin that was not loaded is said");
        assertTrue(phone.said.getFirst().contains("not agreed to run"), phone.said.getFirst());
        phone.session.send(new Typed(first.get("fields").get(0).get("id").asInt(), "eve\nbob"));
        phone.session.send(new Leave());
        assertEquals(new Saved(), phone.other());
        assertEquals(new Closed(), phone.other());
        assertTrue(kept("NAMES").contains("List.of(\"eve\", \"bob\")"), kept("NAMES"));
    }

    /** The phone goes away with its finger down: nothing is pressed, and what it finds again is what was saved. */
    @Test
    void aPhoneBackAfterAPauseFindsWhatWasSaved() throws Exception {
        Phone before = new Phone("AMOUNTS");
        JsonNode first = before.picture();
        before.session.send(new Typed(first.get("fields").get(1).get("id").asInt(), "5"));
        assertEquals(new Saved(), before.other());
        String saved = kept("AMOUNTS");
        ProcessHandle program = program();
        before.session.left();

        Phone back = new Phone("AMOUNTS");
        assertEquals(List.of("gold", "5"), texts(back.picture()));
        assertEquals(program, program());

        // The list's first button, Fast.
        Phone modes = new Phone("MODES");
        modes.picture();
        modes.session.send(new Finger(Move.DOWN, 24, 24));
        modes.session.left();
        pickers.done(PHONE);
        program.onExit().get(20, TimeUnit.SECONDS);
        assertEquals(saved, kept("AMOUNTS"));
        assertEquals(Optional.empty(), bot.values().body(bot.key("MODES")));

        Phone pressed = new Phone("MODES");
        pressed.picture();
        pressed.tap(24, 24);
        assertEquals(new Saved(), pressed.other(), "the same place, the finger lifted");
    }

    @Test
    void aBotThatIsGoneIsASentenceOnThePage() throws Exception {
        assertEquals(List.of(), texts(new Phone(root.resolve("nowhere"), "NAMES").picture()));
    }

    @Test
    void aBotThatCannotBeBoundIsRefusedInOneSentence() throws Exception {
        pickers.close();
        pickers = new Pickers(dir -> List.of("no\0path"));
        Phone phone = new Phone("NAMES");
        String why = assertInstanceOf(Refused.class, phone.other()).why();
        assertTrue(why.startsWith("The bot's plugins could not be loaded: ") && why.endsWith("."), why);
        assertEquals(1, why.lines().count(), why);
        assertEquals(new Closed(), phone.other());
    }

    /** A core that is killed tells its program nothing: the line just ends. */
    @Test
    void theProgramEndsWithTheCoreThatStartedIt() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            StudioPickerProgram studio = new StudioPickerProgram();
            Process program = new ProcessBuilder(JavaCommand.of(studio.options(), studio.mainClass(), List.of()))
                    .redirectErrorStream(true).redirectOutput(root.resolve("program.txt").toFile()).start();
            try {
                try (OutputStream input = program.getOutputStream()) {
                    input.write(CoreJson.write(new PickerStart(server.getLocalPort(), "token", bot.dir().toString(),
                            bot.classpath())).getBytes(StandardCharsets.UTF_8));
                }
                Socket line = server.accept();
                line.close();
                assertTrue(program.waitFor(40, TimeUnit.SECONDS), "it outlived its core");
            } finally {
                program.destroyForcibly();
            }
        }
    }
}
