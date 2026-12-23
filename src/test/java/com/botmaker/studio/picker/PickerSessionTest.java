// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.core.pilot.picker.PickerMessage;
import com.botmaker.core.pilot.picker.PickerMessage.FromProgram;
import com.botmaker.core.pilot.picker.PickerMessage.Next;
import com.botmaker.core.pilot.picker.PickerMessage.Open;
import com.botmaker.core.pilot.picker.PickerMessage.Opened;
import com.botmaker.core.pilot.picker.PickerMessage.Page;
import com.botmaker.core.pilot.picker.PickerMessage.Picture;
import com.botmaker.core.pilot.picker.PickerMessage.Refused;
import com.botmaker.core.pilot.picker.PickerMessage.Saved;
import com.botmaker.core.pilot.picker.PickerMessage.Typed;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** What a phone is sent of one row after another, without the program around it. */
@Timeout(60)
class PickerSessionTest extends FxHeadlessTest {

    private static final Page PAGE = new Page(360, 640, 2, false);

    @TempDir Path root;
    private final BlockingQueue<FromProgram> told = new LinkedBlockingQueue<>();
    private PickerBot bot;
    private BotRow row;
    private PickerSession session;
    private boolean savingFails;

    @Override
    public void start(Stage stage) {
    }

    @BeforeEach
    void open() throws IOException {
        bot = PickerBot.in(root);
        row = BotRow.open(bot.dir(), bot.classpath(), line -> { });
        session = new PickerSession(row, message -> {
            if (savingFails && message instanceof Saved) throw new IllegalStateException("no room");
            told.add(message);
        });
    }

    @AfterEach
    void letGo() {
        savingFails = false;
        interact(session::leave);
        interact(row::close);
    }

    private void send(PickerMessage message) {
        interact(() -> session.heard(message));
    }

    private FromProgram next() throws InterruptedException {
        FromProgram next = told.poll(20, TimeUnit.SECONDS);
        assertNotNull(next, "nothing was told");
        return next;
    }

    /** The first field of the next picture, what was saved before it passed over. */
    private JsonNode field() throws Exception {
        FromProgram next = next();
        while (next instanceof Saved) next = next();
        return new ObjectMapper().readTree(assertInstanceOf(Picture.class, next).facts()).get("fields").get(0);
    }

    /** The phone's own text box starts from the text it was sent, so it must be the one the field holds. */
    @Test
    void aTextChangedPastWhatItsFieldShowsIsSent() throws Exception {
        send(new Open(1, bot.key("SPOT"), PAGE));
        assertEquals(new Opened(1), next());
        int id = field().get("id").asInt();
        String side = "a".repeat(300);
        send(new Typed(id, side + side));
        send(new Next());
        assertEquals(side + side, field().get("text").asText());

        send(new Typed(id, side + "b" + side));
        send(new Next());
        assertEquals(side + "b" + side, field().get("text").asText());
    }

    @Test
    void aRowThatCannotBeSavedKeepsNoOtherFromOpening() throws Exception {
        send(new Open(1, bot.key("SPOT"), PAGE));
        assertEquals(new Opened(1), next());
        savingFails = true;
        send(new Typed(field().get("id").asInt(), "away"));
        send(new Open(2, bot.key("NAMES"), PAGE));
        FromProgram said = next();
        assertEquals(new Refused("What was picked was not saved: no room."), said);
        assertEquals(new Opened(2), next());
        assertNotNull(field());
    }
}
