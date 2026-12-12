// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.ChainSlots;
import com.botmaker.studio.ui.app.params.chains.Route;
import com.botmaker.studio.ui.app.params.chains.Stop;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A woven chain drawn as call rows, and its edits (plan {@code 2026-12-12-chain-call-rows.md} phase 2). */
class FallbackCallsTest {

    private static final ValueGrammar GRAMMAR = ValueGrammar.empty();

    @Test
    void a_row_per_call() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\"), Stop.of(\"y\")).wait(3)");

        assertEquals(List.of("start", "via", "wait"), calls.slots().stream().map(ChainSlots.Slot::name).toList());
        assertEquals(Route.class, calls.type());
    }

    @Test
    void the_first_row_is_not_removable() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        assertFalse(calls.removable(0));
        assertTrue(calls.removable(1));
        assertTrue(calls.without(0).value().isEmpty());
        assertTrue(calls.without(0).refusal().isPresent());
    }

    @Test
    void a_closed_row_keeps_its_text_when_another_goes() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").check(Facts::ready).wait(3)");
        assertTrue(calls.slots().get(1).closed());

        Object edited = calls.without(2).value().orElseThrow();

        List<Call> left = Chains.of(edited).orElseThrow();
        assertEquals(2, left.size());
        assertEquals(new Call.Opaque("check", "check(Facts::ready)"), left.get(1));
        assertEquals(0, ((Route) edited).waits());
    }

    @Test
    void a_closed_row_is_removable() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").check(Facts::ready).wait(3)");

        Object edited = calls.without(1).value().orElseThrow();

        assertTrue(Chains.of(edited).orElseThrow().stream().noneMatch(Call.Opaque.class::isInstance));
        assertEquals(3, ((Route) edited).waits());
    }

    @Test
    void a_changed_argument_is_written() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        Object edited = calls.withArgs(1, List.of(5)).value().orElseThrow();

        assertEquals(5, ((Route) edited).waits());
        String written = FallbackShape.write(GRAMMAR, Route.class, edited).map(JavaValue::source).orElseThrow();
        assertTrue(written.contains("wait(5)"), written);
    }

    @Test
    void a_varargs_emptied_keeps_its_call() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\"), Stop.of(\"y\")).wait(3)");

        Object edited = calls.withArgs(1, List.of()).value().orElseThrow();

        assertEquals(List.of(), ((Route) edited).stops());
        List<Call> left = Chains.of(edited).orElseThrow();
        assertEquals(3, left.size(), "the call stays, with no argument");
        assertEquals("via", ((Call.Invoked) left.get(1)).method().getName());
    }

    @Test
    void varargs_elements_are_packed() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\"))");

        Object edited = calls.withArgs(1, List.of(Stop.of("x"), Stop.of("z"))).value().orElseThrow();

        assertEquals(List.of(Stop.of("x"), Stop.of("z")), ((Route) edited).stops());
    }

    @Test
    void a_refused_replay_says_why() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        FallbackShape.Edited edited = calls.withArgs(1, List.of(-1));

        assertTrue(edited.value().isEmpty());
        assertEquals(Optional.of("A wait cannot be negative"), edited.refusal());
    }

    @Test
    void adding_a_link_appends_its_call() {
        FallbackShape.Calls calls = calls("Route.start(\"a\")");

        Object waited = calls.adding(link(calls, "wait"), GRAMMAR).value().orElseThrow();
        Object passed = calls.adding(link(calls, "via"), GRAMMAR).value().orElseThrow();

        assertEquals(List.of("start", "wait"), names(waited));
        assertEquals(0, ((Route) waited).waits(), "the parameter's fresh value");
        assertEquals(List.of("start", "via"), names(passed));
        assertEquals(List.of(), ((Route) passed).stops(), "a varargs parameter starts empty");
    }

    @Test
    void a_link_with_no_fresh_value_is_not_addable() {
        FallbackShape.Calls calls = calls("Route.start(\"a\")");
        ChainSlots.Link then = link(calls, "then");

        assertEquals(Optional.of("No starting value for Route"), calls.addable(then, GRAMMAR));
        assertEquals(Optional.of("No starting value for Route"), calls.adding(then, GRAMMAR).refusal());
        assertEquals(Optional.empty(), calls.addable(link(calls, "wait"), GRAMMAR));
    }

    @Test
    void a_call_the_value_has_is_already_set() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        assertTrue(calls.has(link(calls, "wait")));
        assertFalse(calls.has(link(calls, "via")));
    }

    @Test
    void a_chain_on_a_constant_starts_at_its_first_link() {
        FallbackShape.Calls calls = calls("Routes.HOME.wait(2).via(Stop.of(\"x\"))");

        assertEquals(List.of("wait", "via"), calls.slots().stream().map(ChainSlots.Slot::name).toList());
        assertFalse(calls.removable(0), "the first row is the first call after the constant");
        Object edited = calls.without(1).value().orElseThrow();
        assertEquals(List.of(), ((Route) edited).stops());
        assertEquals(2, ((Route) edited).waits());
    }

    @Test
    void the_summary_is_the_arguments_as_written() {
        FallbackShape.Calls calls = calls(
                "Route.start(\"a\").via(Stop.of(\"x\"), Stops.HOME).then(Route.start(\"b\").wait(2)).check(Facts::ready)");

        assertEquals("\"a\"", calls.summary(0, GRAMMAR));
        assertEquals("Stop.of(\"x\"), HOME", calls.summary(1, GRAMMAR), "a qualified constant by its name");
        assertEquals("start(\"b\") · wait(2)", calls.summary(2, GRAMMAR), "a nested chain by its calls");
        assertEquals("check(Facts::ready)", calls.summary(3, GRAMMAR), "a closed row by its text");
    }

    @Test
    void a_link_says_its_words() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        assertEquals(Optional.of("Waits this long first."), link(calls, "wait").says());
        assertEquals(Optional.of("Waits this long first."), calls.slots().get(1).says());
    }

    @Test
    void what_is_no_chain_is_no_calls() {
        assertInstanceOf(FallbackShape.Kept.class, FallbackShape.of(GRAMMAR, Stop.class, "Stops.HOME", 0));
    }

    private static FallbackShape.Calls calls(String source) {
        return assertInstanceOf(FallbackShape.Calls.class, FallbackShape.of(GRAMMAR, Route.class, source, 0));
    }

    private static ChainSlots.Link link(FallbackShape.Calls calls, String name) {
        return calls.links().stream().filter(link -> link.name().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> names(Object value) {
        return Chains.of(value).orElseThrow().stream().map(call -> switch (call) {
            case Call.Invoked invoked -> invoked.method().getName();
            case Call.Opaque opaque -> opaque.name();
        }).toList();
    }
}
