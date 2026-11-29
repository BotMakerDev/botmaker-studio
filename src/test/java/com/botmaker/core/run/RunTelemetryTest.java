// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.core.run;

import com.botmaker.plugin.api.TraceLine;
import com.botmaker.shared.ipc.TelemetryEvent;
import com.botmaker.shared.ipc.TelemetryFrame;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.events.EventBus;
import com.botmaker.studio.services.CoreRuns;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * What Studio does with a frame from the bot ({@code docs/refactor/40-run-trace.md}): a debug line becomes the
 * contract's {@link TraceLine}, and everything else is relayed as the bytes it arrived as.
 */
class RunTelemetryTest {

    @Test
    void aDebugLineBecomesATraceLineAndEveryOtherFrameStaysBytes() throws IOException {
        EventBus bus = new EventBus();
        List<Object> published = new ArrayList<>();
        bus.subscribe(CoreApplicationEvents.TraceLineEvent.class, published::add);
        bus.subscribe(CoreApplicationEvents.TelemetryFrameEvent.class, published::add);
        byte[] log = frame(new TelemetryEvent.Log("warn", "Vision", "no ore", 3, 1_000L,
                new TelemetryEvent.Rect(1, 2, 3, 4), "com.example.Collect", "body", "com.example.Collect", 14));
        byte[] click = frame(new TelemetryEvent.Click(new TelemetryEvent.Target(null, 0, 0, 0, 0), 5, 6, 1));

        publish(bus, log);
        publish(bus, click);

        TraceLine line = assertInstanceOf(CoreApplicationEvents.TraceLineEvent.class, published.get(0)).line();
        assertEquals(new TraceLine(Instant.ofEpochMilli(1_000L), TraceLine.Level.WARN, "Vision", "no ore", 3,
                "com.example.Collect", "body", "com.example.Collect", OptionalInt.of(14),
                Optional.of(new TraceLine.Region(1, 2, 3, 4))), line);
        assertArrayEquals(Arrays.copyOfRange(click, Integer.BYTES, click.length),
                assertInstanceOf(CoreApplicationEvents.TelemetryFrameEvent.class, published.get(1)).frame());
        assertEquals(2, published.size(), "a debug line goes to the trace only, not to telemetry as well");
    }

    /** A question is Studio's to answer: it becomes an input request and is never relayed to a plugin. */
    @Test
    void aQuestionBecomesAnInputRequestAndAnAnswerNeedsAConnectedBot() throws IOException {
        EventBus bus = new EventBus();
        List<Object> published = new ArrayList<>();
        bus.subscribe(CoreApplicationEvents.InputRequestedEvent.class, published::add);
        bus.subscribe(CoreApplicationEvents.TelemetryFrameEvent.class, published::add);
        TelemetryEvent.Ask ask = new TelemetryEvent.Ask(3, "yes-no", "Sell?", List.of(), 9);

        publish(bus, frame(ask));

        CoreEvent.InputAsked asked = assertInstanceOf(CoreApplicationEvents.InputRequestedEvent.class,
                published.getFirst()).ask();
        assertEquals(1, published.size());
        assertEquals(List.of(3L, "yes-no", "Sell?"), List.of(asked.id(), asked.kind(), asked.prompt()));
        assertFalse(asked.carded(), "a bare question carries no card");
        assertFalse(RunTelemetry.answer(null, 3, "true"), "no run, nowhere to send it");
    }

    /** A frame as a run hands it on, told as the core tells it and heard as Studio hears it. */
    private static void publish(EventBus bus, byte[] frame) {
        Consumer<CoreEvent> told = CoreRuns.onBus(bus);
        RunTelemetry.publish(told, RunTelemetry.told(told), new RunTelemetry.Relay(Optional.empty()), frame);
    }

    /**
     * The level ids live twice, as the wire's strings in {@code botmaker-shared} (which cannot see the contract)
     * and as the contract's {@link TraceLine.Level}; this is the one place both are in reach, so it holds them
     * to each other.
     */
    @Test
    void everyLevelTheWireNamesIsALevelTheContractKnows() {
        assertEquals(TraceLine.Level.DEBUG, TraceLine.Level.fromId(TelemetryEvent.Log.DEBUG));
        assertEquals(TraceLine.Level.INFO, TraceLine.Level.fromId(TelemetryEvent.Log.INFO));
        assertEquals(TraceLine.Level.WARN, TraceLine.Level.fromId(TelemetryEvent.Log.WARN));
        assertEquals(TraceLine.Level.ERROR, TraceLine.Level.fromId(TelemetryEvent.Log.ERROR));
    }

    @Test
    void aLineWithNoSourceLineSaysSoAndAnUnknownLevelIsKept() throws IOException {
        TraceLine line = RunTelemetry.traceLine(frame(new TelemetryEvent.Log("verbose", "", "hi", 1, 0L, null,
                "", "", "", -1))).orElseThrow();

        assertEquals(TraceLine.Level.UNKNOWN, line.level());
        assertEquals(OptionalInt.empty(), line.line());
        assertEquals(Optional.empty(), line.where());
    }

    @Test
    void aNestedClassIsFoundInItsTopLevelFileAndAnUnknownOneNowhere(@TempDir Path root) throws IOException {
        Path file = root.resolve("com/example/Collect.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Collect {}");

        assertEquals(Optional.of(file), RunTelemetry.sourceFile(root, "com.example.Collect"));
        assertEquals(Optional.of(file), RunTelemetry.sourceFile(root, "com.example.Collect$1"));
        assertEquals(Optional.empty(), RunTelemetry.sourceFile(root, "com.botmaker.sdk.api.input.Mouse"));
        assertEquals(Optional.empty(), RunTelemetry.sourceFile(root, ""));
    }

    private static byte[] frame(TelemetryEvent event) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        TelemetryFrame.write(new DataOutputStream(bytes), event);
        return bytes.toByteArray();
    }
}
