// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.ChainSlots;
import com.botmaker.java.grammar.expr.HostExpr;
import com.botmaker.studio.ui.app.params.chains.Route;
import com.botmaker.studio.ui.app.params.chains.Stop;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chain drawn as call rows, and its edits as the expression the bot wrote (plans
 * {@code 2026-12-12-chain-call-rows.md} phase 2, {@code 2026-12-13-plugin-expressions.md} phase 9).
 */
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
        assertTrue(calls.without(0).expr().isEmpty());
        assertTrue(calls.without(0).refusal().isPresent());
    }

    @Test
    void a_removed_row_leaves_the_others_as_written() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\")).wait(3)");

        HostExpr<?> edited = calls.without(2).expr().orElseThrow();

        assertEquals(0, ((Route) edited.value()).waits());
        assertEquals("Route.start(\"a\").via(Stop.of(\"x\"))", written(calls, edited));
    }

    @Test
    void a_chain_with_a_call_that_does_not_run_is_kept() {
        assertInstanceOf(FallbackShape.Kept.class,
                FallbackShape.of(GRAMMAR, Route.class, "Route.start(\"a\").check(Facts::ready).wait(3)", 0));
    }

    @Test
    void a_changed_argument_is_written() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        HostExpr<?> edited = calls.withArgs(1, List.of(FallbackShape.Calls.plain(int.class, 5))).expr().orElseThrow();

        assertEquals(5, ((Route) edited.value()).waits());
        assertEquals("Route.start(\"a\").wait(5)", written(calls, edited));
    }

    @Test
    void a_typed_argument_reads_as_its_expression() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");
        HostExpr<?> typed = FallbackShape.Calls.read(int.class, "7", GRAMMAR).orElseThrow();

        HostExpr<?> edited = calls.withArgs(1, List.of(typed)).expr().orElseThrow();

        assertEquals(7, ((Route) edited.value()).waits());
        assertTrue(FallbackShape.Calls.read(int.class, "seven(", GRAMMAR).isEmpty());
    }

    /** A generic argument is read as its whole form, so its elements keep their type. */
    @Test
    void a_generic_argument_reads_as_its_form() throws NoSuchMethodException {
        Type form =FallbackCallsTest.class.getDeclaredMethod("names", List.class)
                .getGenericParameterTypes()[0];

        HostExpr<?> typed = FallbackShape.Calls.read(form, "List.of(\"a\", \"b\")", GRAMMAR).orElseThrow();

        assertEquals(List.of("a", "b"), typed.value());
    }

    @SuppressWarnings("unused")
    private static void names(List<String> names) {}

    @Test
    void a_varargs_emptied_keeps_its_call() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\"), Stop.of(\"y\")).wait(3)");

        HostExpr<?> edited = calls.withArgs(1, List.of()).expr().orElseThrow();

        assertEquals(List.of(), ((Route) edited.value()).stops());
        assertEquals(List.of("start", "via", "wait"), names(edited), "the call stays, with no argument");
    }

    @Test
    void varargs_elements_are_packed() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").via(Stop.of(\"x\"))");
        List<HostExpr<?>> args = List.of(calls.parts(1).orElseThrow().getFirst(),
                FallbackShape.Calls.plain(Stop.class, Stop.of("z")));

        HostExpr<?> edited = calls.withArgs(1, args).expr().orElseThrow();

        assertEquals(List.of(Stop.of("x"), Stop.of("z")), ((Route) edited.value()).stops());
    }

    @Test
    void a_refused_replay_says_why() {
        FallbackShape.Calls calls = calls("Route.start(\"a\").wait(3)");

        FallbackShape.Edited edited = calls.withArgs(1, List.of(FallbackShape.Calls.plain(int.class, -1)));

        assertTrue(edited.expr().isEmpty());
        assertEquals(Optional.of("A wait cannot be negative"), edited.refusal());
    }

    @Test
    void adding_a_link_appends_its_call() {
        FallbackShape.Calls calls = calls("Route.start(\"a\")");

        HostExpr<?> waited = calls.adding(link(calls, "wait"), GRAMMAR).expr().orElseThrow();
        HostExpr<?> passed = calls.adding(link(calls, "via"), GRAMMAR).expr().orElseThrow();

        assertEquals(List.of("start", "wait"), names(waited));
        assertEquals(0, ((Route) waited.value()).waits(), "the parameter's fresh value");
        assertEquals(List.of("start", "via"), names(passed));
        assertEquals(List.of(), ((Route) passed.value()).stops(), "a varargs parameter starts empty");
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
    void the_summary_is_the_arguments_as_written() {
        FallbackShape.Calls calls = calls(
                "Route.start(\"a\").via(Stop.of(\"x\"), Stop.of(\"y\")).then(Route.start(\"b\").wait(2))");

        assertEquals("\"a\"", calls.summary(0, GRAMMAR));
        assertEquals("Stop.of(\"x\"), Stop.of(\"y\")", calls.summary(1, GRAMMAR));
        assertEquals("start(\"b\") · wait(2)", calls.summary(2, GRAMMAR), "a nested chain by its calls");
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

    private static List<String> names(HostExpr<?> expr) {
        return expr.steps().stream().map(step -> step.method().getName()).toList();
    }

    private static String written(FallbackShape.Calls calls, HostExpr<?> edited) {
        return calls.write(GRAMMAR, edited).map(JavaValue::source).orElseThrow()
                .replace(Route.class.getName(), "Route").replace(Stop.class.getName(), "Stop");
    }
}
