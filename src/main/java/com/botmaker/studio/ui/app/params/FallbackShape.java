// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.JdkLiterals;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.expr.ChainSlots;
import com.botmaker.java.grammar.expr.ExprReader;
import com.botmaker.java.grammar.expr.HostExpr;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.Expr;
import org.eclipse.jdt.core.dom.QualifiedName;

import java.lang.reflect.Array;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.function.Supplier;

/**
 * What Studio draws for a value no plugin draws (6f, 2026-09-27), decided without a screen. A plugin always
 * wins; this is asked only after every claimant answered nothing.
 *
 * <p>An unreadable source is always {@link Kept}: offering it as an editable shape would overwrite what the
 * author wrote on the first touch. Only an explicit Reset replaces it.
 */
sealed interface FallbackShape {

    /** Parts nested deeper than this are kept as written — a type whose part is itself stops here. */
    int MAX_DEPTH = 4;

    /** An enum: its constants, and the one held when the source reads as one. */
    record Choice(Class<?> enumType, List<Object> constants, Optional<Object> held) implements FallbackShape {}

    /** A declared call: one row per component, each drawn as its own type. */
    record Parts(ComponentType<?> component, List<Class<?>> types, List<Object> values, List<String> labels)
            implements FallbackShape {}

    /**
     * A chain: one row per call the bot wrote (spec {@code 2026-12-12-chain-call-rows-design.md}), edited as the
     * expression the bot wrote ({@code 2026-12-13-plugin-expressions-design.md}). Each edit answers the expression it
     * builds, or why the chain refused it; nothing is written until the editor's owner applies.
     *
     * @param type   the type the value is edited as
     * @param expr   the chain as read, a {@link HostExpr.Chain}
     * @param slots  its calls as written, one per step; a bot's constant it starts on is its base, no slot
     * @param source the chain's text as read, which an edit is written over
     */
    record Calls(Class<?> type, HostExpr<?> expr, List<ChainSlots.Slot> slots, String source)
            implements FallbackShape {

        public Calls {
            slots = List.copyOf(slots);
        }

        /**
         * {@code edited}, an expression an edit built, written as an edit of {@link #source}: the calls the edit left
         * alone keep their text, comments and lines.
         */
        public Optional<JavaValue> write(ValueGrammar grammar, Expr<?> edited) {
            return grammar.initializer(edited, SourceNode.parse(source).orElse(null));
        }

        /** Whether the row may be removed: every row but the first, the call that made the value. */
        public boolean removable(int row) {
            return row > 0 && row < slots.size();
        }

        /** The chain without the row's call. */
        public Edited without(int row) {
            if (!removable(row)) return Edited.refused("The first call cannot be removed");
            List<HostExpr.Step> steps = new ArrayList<>(steps());
            steps.remove(row);
            return edit(() -> steps);
        }

        /**
         * The chain with the row's call given {@code args} instead, one per part as {@link ChainSlots.Slot#arguments()}
         * lists them: a varargs parameter's elements one by one.
         */
        public Edited withArgs(int row, List<HostExpr<?>> args) {
            if (row < 0 || row >= slots.size()) return Edited.refused("No such call");
            Executable method = steps().get(row).method();
            if (!fits(method, args.size())) return Edited.refused("This call takes other arguments");
            List<HostExpr.Step> steps = new ArrayList<>(steps());
            steps.set(row, new HostExpr.Step(method, args));
            return edit(() -> steps);
        }

        /**
         * {@link #withArgs}, the row's call dropped when its new arguments make it do nothing ({@code via()} emptied of
         * its stops): what a row's edit writes, so the row goes with its call.
         */
        public Edited withArgsOrWithout(int row, List<HostExpr<?>> args) {
            Edited edited = withArgs(row, args);
            if (!removable(row) || edited.expr().isEmpty()) return edited;
            Edited dropped = without(row);
            return dropped.expr().isPresent()
                    && Objects.equals(dropped.expr().get().value(), edited.expr().get().value()) ? dropped : edited;
        }

        /** The row's arguments as written, a varargs parameter's elements one by one: what {@link #withArgs} takes. */
        public Optional<List<HostExpr<?>>> parts(int row) {
            if (row < 0 || row >= slots.size()) return Optional.empty();
            return Optional.of(steps().get(row).args());
        }

        /** The links the value may take next, its "+ add a call". */
        public List<ChainSlots.Link> links() {
            return ValueGrammar.links(lastType());
        }

        /** Whether the chain already has a call of {@code link}: still addable, shown as already set. */
        public boolean has(ChainSlots.Link link) {
            return slots.stream().anyMatch(slot -> slot.method().equals(link.method()));
        }

        /** Why {@code link} cannot be added: a parameter with no starting value; empty when it can. */
        public Optional<String> addable(ChainSlots.Link link, ValueGrammar grammar) {
            return fresh(link.method(), grammar).isPresent() ? Optional.empty()
                    : Optional.of("No starting value for " + missing(link.method(), grammar));
        }

        /** The chain with a call of {@code link} appended, each parameter at its starting value. */
        public Edited adding(ChainSlots.Link link, ValueGrammar grammar) {
            Optional<String> refusal = addable(link, grammar);
            if (refusal.isPresent()) return Edited.refused(refusal.get());
            List<HostExpr.Step> steps = new ArrayList<>(steps());
            steps.add(new HostExpr.Step(link.method(), fresh(link.method(), grammar).orElseThrow()));
            return edit(() -> steps);
        }

        /**
         * The row folded to one line: its arguments as written joined by {@code , }, a qualified constant by its
         * name, a nested chain by its calls joined by {@code  · }.
         */
        public String summary(int row, ValueGrammar grammar) {
            ChainSlots.Slot slot = slots.get(row);
            StringJoiner shown = new StringJoiner(", ");
            for (ValueGrammar.Part part : slot.arguments()) shown.add(argument(part, grammar));
            return shown.toString();
        }

        /** An argument's new text read as the expression a step takes; empty when it does not read. */
        static Optional<HostExpr<?>> read(Type form, String source, ValueGrammar grammar) {
            Class<?> type = form instanceof Class<?> cls ? cls
                    : form instanceof ParameterizedType generic && generic.getRawType() instanceof Class<?> raw ? raw
                    : null;
            if (type == null) return Optional.empty();
            return SourceNode.parse(source).flatMap(node -> ExprReader.read(node, type, form, grammar))
                    .map(HostExpr::adopt)
                    .filter(expr -> !expr.kept());
        }

        /** {@code value}, a starting value of {@code type}, as the expression a step takes. */
        @SuppressWarnings({"unchecked", "rawtypes"})
        static HostExpr<?> plain(Class<?> type, Object value) {
            return HostExpr.plain((Class) boxed(type), value);
        }

        private List<HostExpr.Step> steps() {
            return expr.steps();
        }

        private HostExpr<?> base() {
            return expr.part() instanceof HostExpr.Chain chain ? chain.base() : null;
        }

        /** What the chain's last call answers: the type its next link is one of. */
        private Class<?> lastType() {
            List<HostExpr.Step> steps = steps();
            if (steps.isEmpty()) return type;
            return steps.getLast().method() instanceof Method method ? method.getReturnType()
                    : steps.getLast().method().getDeclaringClass();
        }

        private static String argument(ValueGrammar.Part part, ValueGrammar grammar) {
            if (part.written().node() instanceof QualifiedName name) return name.getName().getIdentifier();
            if (part.form() instanceof Class<?> cls) {
                Optional<List<ChainSlots.Slot>> nested = grammar.callsOfInitializer(cls, part.written());
                if (nested.isPresent() && nested.get().size() > 1) {
                    StringJoiner calls = new StringJoiner(" · ");
                    for (ChainSlots.Slot call : nested.get()) calls.add(call.name() + "(" + String.join(", ",
                            call.arguments().stream().map(ValueGrammar.Part::source).toList()) + ")");
                    return calls.toString();
                }
            }
            return part.source();
        }

        private static boolean fits(Executable method, int args) {
            int declared = method.getParameterCount();
            return method.isVarArgs() ? args >= declared - 1 : args == declared;
        }

        /** A starting value per fixed parameter, a varargs parameter none; empty when one has none. */
        private static Optional<List<HostExpr<?>>> fresh(Method method, ValueGrammar grammar) {
            Type[] types = method.getGenericParameterTypes();
            Class<?>[] classes = method.getParameterTypes();
            if (types.length != classes.length) types = classes;
            List<HostExpr<?>> args = new ArrayList<>(classes.length);
            for (int i = 0; i < classes.length; i++) {
                if (method.isVarArgs() && i == classes.length - 1) continue;
                Optional<Object> start = start(types[i], grammar);
                if (start.isEmpty()) return Optional.empty();
                args.add(plain(classes[i], start.get()));
            }
            return Optional.of(args);
        }

        private static String missing(Method method, ValueGrammar grammar) {
            Class<?>[] classes = method.getParameterTypes();
            Type[] types = method.getGenericParameterTypes();
            if (types.length != classes.length) types = classes;
            for (int i = 0; i < classes.length; i++) {
                if (method.isVarArgs() && i == classes.length - 1) continue;
                if (start(types[i], grammar).isEmpty()) return classes[i].getSimpleName();
            }
            return method.getName();
        }

        /** The type's starting value; a primitive nothing declares starts at Java's own default. */
        static Optional<Object> start(Type type, ValueGrammar grammar) {
            Optional<Object> fresh = grammar.freshInitializer(type)
                    .flatMap(written -> grammar.valueOf(type, written.source()));
            if (fresh.isEmpty() && type instanceof Class<?> cls && cls.isPrimitive() && cls != void.class) {
                return Optional.of(Array.get(Array.newInstance(cls, 1), 0));
            }
            return fresh;
        }

        private static Class<?> boxed(Class<?> type) {
            return type.isPrimitive() ? Array.get(Array.newInstance(type, 1), 0).getClass() : type;
        }

        /** The chain over {@code steps}, kept only when it runs: a call that refuses its arguments says why. */
        private Edited edit(Supplier<List<HostExpr.Step>> steps) {
            HostExpr<?> edited = HostExpr.chain(type, base(), steps.get());
            try {
                if (edited.value() == null) return Edited.refused("The call built nothing");
                return new Edited(Optional.of(edited), Optional.empty());
            } catch (Expr.Unreadable e) {
                Throwable cause = e.getCause();
                String message = cause == null ? null : cause.getMessage();
                return Edited.refused(message == null || message.isBlank() ? "The chain refused this change" : message);
            }
        }
    }

    /**
     * What an edit of a {@link Calls} built: the new expression, or why the chain refused it.
     *
     * @param expr    the edited chain, empty when refused
     * @param refusal the refusal's words, shown under the row; empty when the edit went through
     */
    record Edited(Optional<HostExpr<?>> expr, Optional<String> refusal) {

        static Edited refused(String why) {
            return new Edited(Optional.empty(), Optional.of(why));
        }
    }

    /** A JDK literal with no plugin drawing it — a project without plugin-basics; {@code shown} is its value, not its Java. */
    record Literal(Class<?> type, String shown) implements FallbackShape {}

    /** Anything else: the source as written, and the fresh value Reset writes when there is one. */
    record Kept(String source, Optional<JavaValue> fresh) implements FallbackShape {}

    /** The shape of {@code source}: a chain that does not read as calls falls back to {@link Parts}, else {@link Kept}. */
    static FallbackShape of(ValueGrammar grammar, Type leaf, String source, int depth) {
        String written = source == null ? "" : source.trim();
        Optional<Object> value = written.isEmpty() ? Optional.empty() : grammar.valueOf(leaf, written);
        if (value.isEmpty() && !written.isEmpty() && leaf instanceof Class<?> cls && cls.isEnum()) {
            value = constant(cls, written);
        }
        if (!written.isEmpty() && value.isEmpty()) return kept(grammar, leaf, written);
        if (leaf instanceof Class<?> cls && cls.isEnum()) {
            return new Choice(cls, List.of((Object[]) cls.getEnumConstants()), value);
        }
        if (leaf instanceof Class<?> cls && JdkLiterals.handles(cls)) {
            return new Literal(cls, value.map(String::valueOf).orElse(""));
        }
        if (value.isPresent() && depth < MAX_DEPTH && leaf instanceof Class<?> cls) {
            // A lone factory call of a declared type is its parts; a chain with links is its calls.
            Object held = value.get();
            Optional<Calls> calls = calls(grammar, cls, written)
                    .filter(found -> found.slots().size() > 1 || grammar.componentOf(held).isEmpty());
            if (calls.isPresent()) return calls.get();
        }
        if (value.isPresent() && depth < MAX_DEPTH) {
            Optional<ComponentType<?>> component = grammar.componentOf(value.get());
            if (component.isPresent()) {
                Optional<Parts> parts = parts(component.get(), value.get());
                if (parts.isPresent()) return parts.get();
            }
        }
        return kept(grammar, leaf, written);
    }

    /** {@code written} as a chain of {@code type}'s calls, a row per call; empty when it is no chain. */
    private static Optional<Calls> calls(ValueGrammar grammar, Class<?> type, String written) {
        Optional<SourceNode> node = SourceNode.parse(written);
        if (node.isEmpty()) return Optional.empty();
        Optional<List<ChainSlots.Slot>> slots = grammar.callsOfInitializer(type, node.get())
                .filter(found -> !found.isEmpty());
        if (slots.isEmpty()) return Optional.empty();
        return ExprReader.read(node.get(), type, grammar)
                .<HostExpr<?>>map(HostExpr::adopt)
                .filter(expr -> expr.part() instanceof HostExpr.Chain && expr.steps().size() == slots.get().size())
                .map(expr -> new Calls(type, expr, slots.get(), written));
    }

    /** {@code value} written as {@code leaf}, fully qualified — what a fallback hands back. */
    static Optional<JavaValue> write(ValueGrammar grammar, Type leaf, Object value) {
        return grammar.initializer(leaf, value);
    }

    /** {@code parts} built again from {@code values} and written as {@code leaf}; empty when the build declines. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Optional<JavaValue> rebuild(ValueGrammar grammar, Type leaf, Parts parts, List<Object> values) {
        Object built;
        try {
            built = ((ComponentType) parts.component()).build(values);
        } catch (RuntimeException | LinkageError e) {
            return Optional.empty();
        }
        return built == null ? Optional.empty() : write(grammar, leaf, built);
    }

    /** What a person typed into a literal field, read as {@code type}; empty when it is not one. */
    static Optional<Object> literal(Class<?> type, String typed) {
        String text = typed == null ? "" : typed;
        if (type == String.class) return Optional.of(text);
        String t = text.trim();
        try {
            if (type == int.class || type == Integer.class) return Optional.of(Integer.parseInt(t));
            if (type == long.class || type == Long.class) return Optional.of(Long.parseLong(t));
            if (type == double.class || type == Double.class) return Optional.of(Double.parseDouble(t));
            if (type == float.class || type == Float.class) return Optional.of(Float.parseFloat(t));
            if (type == short.class || type == Short.class) return Optional.of(Short.parseShort(t));
            if (type == byte.class || type == Byte.class) return Optional.of(Byte.parseByte(t));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (type == boolean.class || type == Boolean.class) {
            return "true".equals(t) || "false".equals(t) ? Optional.of(Boolean.parseBoolean(t)) : Optional.empty();
        }
        if (type == char.class || type == Character.class) {
            return t.length() == 1 ? Optional.of(t.charAt(0)) : Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * A constant of an enum no plugin declares, which the grammar does not read: {@code ChronoUnit.DAYS} or
     * {@code java.time.temporal.ChronoUnit.DAYS}. Nothing else — a variable or a call stays unreadable.
     */
    private static Optional<Object> constant(Class<?> enumType, String written) {
        int dot = written.lastIndexOf('.');
        if (dot <= 0) return Optional.empty();
        String qualifier = written.substring(0, dot).replace(" ", "");
        String name = written.substring(dot + 1).trim();
        String canonical = enumType.getCanonicalName();
        if (!qualifier.equals(enumType.getSimpleName()) && !qualifier.equals(canonical)) return Optional.empty();
        for (Object constant : enumType.getEnumConstants()) {
            if (((Enum<?>) constant).name().equals(name)) return Optional.of(constant);
        }
        return Optional.empty();
    }

    private static Kept kept(ValueGrammar grammar, Type leaf, String written) {
        return new Kept(written, grammar.freshInitializer(leaf));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Optional<Parts> parts(ComponentType<?> component, Object value) {
        try {
            List<Class<?>> types = component.componentTypes();
            List<Object> values = ((ComponentType) component).components(value);
            if (types == null || values == null || types.size() != values.size()) return Optional.empty();
            return Optional.of(new Parts(component, List.copyOf(types), new ArrayList<>(values),
                    ValueGrammar.partLabels(component)));
        } catch (RuntimeException | LinkageError e) {
            return Optional.empty();
        }
    }
}
