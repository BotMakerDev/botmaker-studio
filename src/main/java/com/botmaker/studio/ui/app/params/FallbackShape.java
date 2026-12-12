// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.JdkLiterals;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.ChainSlots;
import org.eclipse.jdt.core.dom.QualifiedName;

import java.lang.reflect.Array;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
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
     * A woven chain: one row per call the bot wrote (spec {@code 2026-12-12-chain-call-rows-design.md}). Each edit
     * answers the value it builds, or why the chain refused it; nothing is written until the editor's owner applies.
     *
     * @param type  the type the value is edited as
     * @param value the chain as read, holding its calls
     * @param slots  its calls as written, a bot's constant it starts on left out
     * @param source the chain's text as read, which an edit is written over
     */
    record Calls(Class<?> type, Object value, List<ChainSlots.Slot> slots, String source) implements FallbackShape {

        public Calls {
            slots = List.copyOf(slots);
        }

        /**
         * {@code edited}, a value an edit built, written as an edit of {@link #source}: the calls the edit left alone
         * keep their text, comments and lines.
         */
        public Optional<JavaValue> write(ValueGrammar grammar, Object edited) {
            return grammar.initializer(type, edited, SourceNode.parse(source).orElse(null));
        }

        /** Whether the row may be removed: every row but the first, the call that made the value. */
        public boolean removable(int row) {
            return row > 0 && row < slots.size();
        }

        /** The value without the row's call. */
        public Edited without(int row) {
            if (!removable(row)) return Edited.refused("The first call cannot be removed");
            return edit(() -> Chains.without(value, offset() + row));
        }

        /**
         * The value with the row's call given {@code parts} instead, one per part as {@link ChainSlots.Slot#arguments()}
         * lists them: a varargs parameter's elements one by one, packed here.
         */
        public Edited withArgs(int row, List<Object> parts) {
            if (row < 0 || row >= slots.size()) return Edited.refused("No such call");
            Optional<Executable> method = slots.get(row).method();
            if (method.isEmpty()) return Edited.refused("This call is kept as written");
            Optional<List<Object>> args = packed(method.get(), parts);
            if (args.isEmpty()) return Edited.refused("This call takes other arguments");
            return edit(() -> Chains.withArgs(value, offset() + row, args.get()));
        }

        /**
         * The row's arguments as the value holds them, a varargs array spread one element per part: what
         * {@link #withArgs} takes back. Empty for a closed row.
         */
        public Optional<List<Object>> parts(int row) {
            if (row < 0 || row >= slots.size()) return Optional.empty();
            int at = offset() + row;
            return Chains.of(value)
                    .filter(calls -> at >= 0 && at < calls.size())
                    .map(calls -> calls.get(at))
                    .flatMap(call -> call instanceof Call.Invoked invoked ? Optional.of(spread(invoked))
                            : Optional.empty());
        }

        /** The links the value may take next, its "+ add a call". */
        public List<ChainSlots.Link> links() {
            return ValueGrammar.links(value.getClass());
        }

        /** Whether the value already has a call of {@code link}: still addable, shown as already set. */
        public boolean has(ChainSlots.Link link) {
            return slots.stream().anyMatch(slot -> slot.method().filter(link.method()::equals).isPresent());
        }

        /** Why {@code link} cannot be added: a parameter with no starting value; empty when it can. */
        public Optional<String> addable(ChainSlots.Link link, ValueGrammar grammar) {
            return fresh(link.method(), grammar).isPresent() ? Optional.empty()
                    : Optional.of("No starting value for " + missing(link.method(), grammar));
        }

        /** The value with a call of {@code link} appended, each parameter at its starting value. */
        public Edited adding(ChainSlots.Link link, ValueGrammar grammar) {
            Optional<String> refusal = addable(link, grammar);
            if (refusal.isPresent()) return Edited.refused(refusal.get());
            Object[] args = fresh(link.method(), grammar).orElseThrow().toArray();
            return edit(() -> {
                try {
                    return link.method().invoke(value, args);
                } catch (InvocationTargetException e) {
                    Throwable cause = e.getCause();
                    throw new IllegalArgumentException(cause.getMessage() == null || cause.getMessage().isBlank()
                            ? link.name() + " refused it" : cause.getMessage(), cause);
                } catch (IllegalAccessException e) {
                    throw new IllegalArgumentException(link.name() + " cannot be called", e);
                }
            });
        }

        /**
         * The row folded to one line: its arguments as written joined by {@code , }, a qualified constant by its
         * name, a nested chain by its calls joined by {@code  · }; a closed row its text.
         */
        public String summary(int row, ValueGrammar grammar) {
            ChainSlots.Slot slot = slots.get(row);
            if (slot.closed()) return slot.text();
            StringJoiner shown = new StringJoiner(", ");
            for (ValueGrammar.Part part : slot.arguments()) shown.add(argument(part, grammar));
            return shown.toString();
        }

        private int offset() {
            return Chains.of(value).map(List::size).orElse(slots.size()) - slots.size();
        }

        private static String argument(ValueGrammar.Part part, ValueGrammar grammar) {
            if (part.written().node() instanceof QualifiedName name) return name.getName().getIdentifier();
            if (part.form() instanceof Class<?> cls) {
                Optional<List<ChainSlots.Slot>> nested = grammar.callsOfInitializer(cls, part.written());
                if (nested.isPresent() && nested.get().size() > 1) {
                    StringJoiner calls = new StringJoiner(" · ");
                    for (ChainSlots.Slot call : nested.get()) calls.add(call.closed() ? call.text() : call.name()
                            + "(" + String.join(", ", call.arguments().stream().map(ValueGrammar.Part::source)
                            .toList()) + ")");
                    return calls.toString();
                }
            }
            return part.source();
        }

        private static List<Object> spread(Call.Invoked call) {
            List<Object> parts = new ArrayList<>(call.args());
            if (!call.method().isVarArgs() || parts.isEmpty()) return parts;
            Object array = parts.removeLast();
            if (array != null) for (int i = 0; i < Array.getLength(array); i++) parts.add(Array.get(array, i));
            return parts;
        }

        private static Optional<List<Object>> packed(Executable method, List<Object> parts) {
            int count = method.getParameterCount();
            if (!method.isVarArgs()) return parts.size() == count ? Optional.of(parts) : Optional.empty();
            int fixed = count - 1;
            if (parts.size() < fixed) return Optional.empty();
            Class<?> component = method.getParameterTypes()[fixed].getComponentType();
            Object spread = Array.newInstance(component, parts.size() - fixed);
            try {
                for (int i = fixed; i < parts.size(); i++) Array.set(spread, i - fixed, parts.get(i));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            List<Object> args = new ArrayList<>(parts.subList(0, fixed));
            args.add(spread);
            return Optional.of(args);
        }

        /** A starting value per parameter, a varargs parameter empty; empty when one has none. */
        private static Optional<List<Object>> fresh(Method method, ValueGrammar grammar) {
            Type[] types = method.getGenericParameterTypes();
            Class<?>[] classes = method.getParameterTypes();
            if (types.length != classes.length) types = classes;
            List<Object> args = new ArrayList<>(classes.length);
            for (int i = 0; i < classes.length; i++) {
                if (method.isVarArgs() && i == classes.length - 1) {
                    args.add(Array.newInstance(classes[i].getComponentType(), 0));
                    continue;
                }
                Optional<Object> start = start(types[i], grammar);
                if (start.isEmpty()) return Optional.empty();
                args.add(start.get());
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

        private static Edited edit(Supplier<Object> edit) {
            try {
                Object edited = edit.get();
                return edited == null ? Edited.refused("The call built nothing") : new Edited(Optional.of(edited),
                        Optional.empty());
            } catch (IllegalArgumentException e) {
                String message = e.getMessage();
                return Edited.refused(message == null || message.isBlank() ? "The chain refused this change" : message);
            }
        }
    }

    /**
     * What an edit of a {@link Calls} built: the new value, or why the chain refused it.
     *
     * @param value   the edited value, empty when refused
     * @param refusal the refusal's words, shown under the row; empty when the edit went through
     */
    record Edited(Optional<Object> value, Optional<String> refusal) {

        static Edited refused(String why) {
            return new Edited(Optional.empty(), Optional.of(why));
        }
    }

    /** A JDK literal with no plugin drawing it — a project without plugin-basics. */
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
            return new Literal(cls, written);
        }
        if (value.isPresent() && depth < MAX_DEPTH && leaf instanceof Class<?> cls) {
            Object read = value.get();
            Optional<Calls> calls = SourceNode.parse(written)
                    .flatMap(node -> grammar.callsOfInitializer(cls, node))
                    .filter(slots -> !slots.isEmpty())
                    .map(slots -> new Calls(cls, read, slots, written));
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
