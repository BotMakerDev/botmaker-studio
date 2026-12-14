// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.plugin;

import com.botmaker.core.plugin.HostValueContext;
import com.botmaker.core.plugin.HostTypes;
import com.botmaker.core.plugin.ConstantValues;
import com.botmaker.core.edit.CanvasEdit;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.plugin.api.StudioServices;
import com.botmaker.plugin.api.slot.SlotContext;
import com.botmaker.plugin.api.slot.SlotRun;
import com.botmaker.plugin.api.slot.TypeRef;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.studio.core.ValueSlot;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.services.BotSources;
import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.ValueTypes;
import com.botmaker.core.project.managed.ManagedConstants;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.java.types.ResolvedType;

import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;

import java.lang.reflect.Executable;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A {@link SlotContext} over one slot of a bot's Java source — the second of the two places Studio edits a
 * value, and the one a plugin's editor could not reach until now.
 *
 * <p>{@link HostValueContext} is the other: a value with no call site behind it — a row of the Parameters
 * window, or the expression a managed method returns. The pair is the whole of the host's side of
 * the contract, and the one thing a slot has that the other does not is its <b>call site</b>, resolved.
 * It reads a constant of the bot's managed types ({@code Pictures.ORE}) as that constant's value, and
 * writes a value equal to one as the constant.
 *
 * <p><b>The slot is asked, never captured.</b> {@link ValueSlot} resolves its expression on every call, so an
 * editor whose popup outlives the re-parse its own edit caused writes into the <em>new</em> node. Handing a
 * stale one to {@code ASTRewrite} throws {@code Node is not inside the AST}; this makes that unreachable
 * rather than guarded against, and it is why this class holds the slot rather than the expression.
 */
public final class HostSlotContext implements SlotContext {

    private final CodeEditorService context;
    private final ValueSlot slot;
    private final ResolvedType paramType;
    private final IMethodBinding call;
    private final int argIndex;
    private final StudioServices services;
    private final SlotRun run;
    /** The call as a plugin sees it, loaded on first ask: most editors never ask. */
    private Optional<Executable> executable;

    public HostSlotContext(CodeEditorService context, ValueSlot slot, ResolvedType paramType,
                           IMethodBinding call, int argIndex, StudioServices services) {
        this(context, slot, paramType, call, argIndex, services, null);
    }

    /**
     * As above, for a slot the host knows to be one of a <b>run</b> of sibling arguments.
     *
     * <p>The run is passed in rather than worked out here, because working it out is not one question: an
     * image varargs tail is found from the resolved signature, and a {@code Matches} case's pictures from the
     * shape of the guard around them. Both are decisions the block that draws the row has already taken, and
     * re-deriving them in the context would be a second answer to each.
     */
    public HostSlotContext(CodeEditorService context, ValueSlot slot, ResolvedType paramType,
                           IMethodBinding call, int argIndex, StudioServices services, SlotRun run) {
        this.context = context;
        this.slot = slot == null ? ValueSlot.empty() : slot;
        this.paramType = paramType;
        this.call = call;
        this.argIndex = argIndex;
        this.services = services;
        this.run = run;
    }

    @Override
    public Optional<SlotRun> siblingRun() {
        return Optional.ofNullable(run);
    }

    @Override
    public TypeRef type() {
        return HostTypes.of(paramType);
    }

    /**
     * A leaf of the slot's declared type.
     *
     * <p>A slot is one argument of one call, so its type is whatever the resolved signature says the
     * parameter is — there is no declaration to read type arguments off, which is what
     * {@code ValueTypeResolver} does for a field. A slot whose type did not resolve reads its value by the
     * expression's own spelling instead.
     */
    private Type form() {
        return formOf(paramType);
    }

    /**
     * The class {@code type} resolved to, looked up by its exact canonical name — or an unknown type that
     * reads a value by its own spelling. The name is the binding's, so no spelling is guessed at.
     */
    static Type formOf(ResolvedType type) {
        if (type == null) return ValueTypes.NONE;
        String qualified = nullToEmpty(type.qualifiedName());
        Optional<Class<?>> known = grammar().named(qualified);
        if (known.isPresent()) return known.get();
        return new ValueTypes.Unknown(qualified.isEmpty() ? nullToEmpty(type.simpleName()) : qualified);
    }

    /**
     * The value the slot holds: read by the grammar, or — for {@code Pictures.ORE} and its like — the value
     * of the bot's managed constant the slot names.
     */
    @Override
    public <T> Optional<T> value(Class<T> type) {
        return read(context, form(), new SourceNode(slot.node(), null)).flatMap(value -> ValueGrammar.as(value, type));
    }

    @Override
    public <T> Optional<ComponentType<T>> declared(Class<T> type) {
        return grammar().declared(type);
    }

    /**
     * Writes {@code value} with every type by its simple name and the imports that needs — a bot's source is
     * a file a person reads — or as the bot's managed constant holding it. A value the grammar
     * cannot write is not written half-way, and the status line and the answer say so.
     *
     * <p>One rewrite for the tree and every import. It was one rewrite per import until 2026-09-23, which was
     * harmless while an editor wrote one type; the grammar writes {@code new Rect(new Point(…), …)} with
     * several, and a second rewrite would be handed the node the first had already replaced.
     */
    @Override
    public Optional<String> set(Object value) {
        return told(written(value));
    }

    /** {@code refused}, told to the status line too, for an editor that does not show it itself. */
    private Optional<String> told(Optional<String> refused) {
        refused.ifPresent(reason -> {
            if (services != null) services.status(reason);
        });
        return refused;
    }

    private Optional<String> written(Object value) {
        if (slot.node() == null) return Optional.of("This slot is no longer in the file; nothing was written.");
        Optional<String> chained = ConstantValues.chained(grammar(), value);
        if (chained.isPresent()) return chained;
        Optional<JavaValue> written = write(context, form(), value);
        if (written.isEmpty()) return Optional.of(ConstantValues.refusal(grammar(), form(), value));
        return context.edit(slot.node(), id -> new CanvasEdit.SetValue(id, written.get())) instanceof EditResult.Refused refused
                ? Optional.of(refused.reason()) : Optional.empty();
    }

    /** The slot's expression as the bot wrote it: its calls, the constants and parameters it names, its kept parts. */
    @Override
    public <T> Expr<T> expression(Class<T> type) {
        return ConstantValues.expression(grammar(), names(context), type, written())
                .orElseThrow(() -> new IllegalStateException("This slot holds no expression to read."));
    }

    /** Writes {@code edited} over the slot's expression: only its changed calls rewritten, comments kept. */
    @Override
    public Optional<String> set(Expr<?> edited) {
        return told(writtenAs(edited));
    }

    private Optional<String> writtenAs(Expr<?> edited) {
        if (slot.node() == null) return Optional.of("This slot is no longer in the file; nothing was written.");
        if (edited == null) return Optional.of("No expression was given; nothing was written.");
        Optional<JavaValue> written = ConstantValues.write(grammar(), names(context), edited, written());
        if (written.isEmpty()) return Optional.of("BotMaker could not write that expression; nothing was written.");
        return context.edit(slot.node(), id -> new CanvasEdit.SetValue(id, written.get())) instanceof EditResult.Refused refused
                ? Optional.of(refused.reason()) : Optional.empty();
    }

    /**
     * The slot's node over the file's text, so an edit keeps the comments and line breaks between its calls; over no
     * text (each part as JDT prints it) when the text no longer holds the node.
     */
    private SourceNode written() {
        Expression node = slot.node();
        if (node == null) return null;
        String code = context == null || context.getState() == null ? null : context.getState().getCurrentCode();
        boolean holds = code != null && node.getStartPosition() >= 0
                && context.getState().getCompilationUnit().filter(unit -> unit == node.getRoot()).isPresent()
                && node.getStartPosition() + node.getLength() <= code.length();
        return new SourceNode(node, holds ? code : null);
    }

    /** The bot's constants and parameters, as an expression reads and writes them. */
    private static BotNames names(CodeEditorService context) {
        return ConstantValues.names(grammar(), constants(context), context == null ? List::of
                : () -> JavaParameters.over(BotSources.index(context.getConfig(), context.getState()), grammar()));
    }

    /**
     * {@code node} as a {@code form}, with a constant reference read as the constant's value. A node of the
     * editor's tree carries no text of its own, so a part nothing reads is shown as JDT prints it.
     */
    static Optional<Object> read(CodeEditorService context, Type form, SourceNode node) {
        return ConstantValues.read(grammar(), constants(context), form, node);
    }

    /** {@code value} as the constant holding it when the bot has one, and written out otherwise. */
    static Optional<JavaValue> write(CodeEditorService context, Type form, Object value) {
        return ConstantValues.write(grammar(), constants(context), form, value);
    }

    /**
     * The bot's managed constants as they stand now — a picture captured a moment ago is one of
     * them. {@link ManagedConstants#scan} parses only a file whose text changed since it last did.
     */
    private static Supplier<List<ManagedConstants.Constant>> constants(CodeEditorService context) {
        return context == null ? ConstantValues.NONE
                : () -> ManagedConstants.scan(context.getConfig(), context.getState());
    }

    private static ValueGrammar grammar() {
        return PluginHost.grammar();
    }

    /** The call's binding, loaded on the plugin loader; empty for a call JDT could not resolve. */
    @Override
    public Optional<Executable> enclosingExecutable() {
        if (executable == null) executable = HostTypes.executable(call);
        return executable;
    }

    @Override
    public int argIndex() {
        return argIndex;
    }

    /**
     * {@code Owner::method} for the method declaration around the slot's live node, the class being the
     * nearest type declaration around that — the text a flow holds for an activity body. Empty outside any
     * method (a field initialiser).
     */
    @Override
    public Optional<String> enclosingMethodSource() {
        org.eclipse.jdt.core.dom.ASTNode node = slot.node();
        while (node != null && !(node instanceof org.eclipse.jdt.core.dom.MethodDeclaration)) {
            node = node.getParent();
        }
        if (!(node instanceof org.eclipse.jdt.core.dom.MethodDeclaration method)) return Optional.empty();
        org.eclipse.jdt.core.dom.ASTNode owner = method.getParent();
        while (owner != null && !(owner instanceof org.eclipse.jdt.core.dom.AbstractTypeDeclaration)) {
            owner = owner.getParent();
        }
        if (!(owner instanceof org.eclipse.jdt.core.dom.AbstractTypeDeclaration type)) return Optional.empty();
        return Optional.of(type.getName().getIdentifier() + "::" + method.getName().getIdentifier());
    }

    /**
     * Another argument of this slot's call, read by the grammar exactly as {@link #value} reads this one — a
     * managed constant included. Asked, never captured: the invocation is found from the slot's live
     * node on every call. Empty for an index outside the call, a varargs position (several arguments are not
     * one value) and anything the grammar cannot read.
     */
    @Override
    public <T> Optional<T> argumentValue(int index, Class<T> type) {
        if (index == argIndex) return value(type);
        Expression here = slot.node();
        if (here == null || call == null || index < 0) return Optional.empty();
        List<?> arguments = switch (here.getParent()) {
            case MethodInvocation m -> m.arguments();
            case ClassInstanceCreation c -> c.arguments();
            case SuperMethodInvocation s -> s.arguments();
            case null, default -> List.of();
        };
        ITypeBinding[] parameters = call.getParameterTypes();
        if (index >= arguments.size() || index >= parameters.length) return Optional.empty();
        if (call.isVarargs() && index >= parameters.length - 1) return Optional.empty();
        SourceNode argument = new SourceNode((Expression) arguments.get(index), null);
        return read(context, formOf(ResolvedType.of(parameters[index])), argument)
                .flatMap(value -> ValueGrammar.as(value, type));
    }

    // enclosingCall() and replaceEnclosingCall(…) left the contract on 2026-09-23: they handed a plugin the
    // call as text. What a slot knows of its call is the resolved declaration, above; until 2026-09-24 it was
    // the class name the source wrote before the dot and the method's name.

    @Override
    public StudioServices services() {
        return services;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
