// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.core.project.managed.ManagedConstants;
import com.botmaker.core.project.params.ParameterRow;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.ValueWire;
import com.botmaker.java.edit.palette.ApiDocs;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueContainer;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.ValueTypes;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.params.BotRecords;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Builds the value-entry widget for one {@link ParameterRow}, seeded from the Java its value is written as,
 * and hands back a reader turning the widget's live state back into a {@link JavaValue} tree.
 *
 * <p><b>Source in, a tree out (2026-09-20, trees since 2026-09-24).</b> A row's value is the initialiser its
 * field takes, because a composite has no other canonical form. A leaf is a plugin's editor over that leaf's
 * own Java; a composite is taken apart one level at a time into parts, edited, and composed back through its
 * container's own factory as a tree — a part nothing edited is its own expression, kept, never its text.
 *
 * <p><b>There is no second spelling of a leaf any more (2026-09-22).</b> A leaf's control used to hold a
 * "wire" text and this class translated at the boundary — {@code ValueWire.wire} in, {@code literal} out —
 * which round-tripped every value through a decode that could not be checked and rewrote a
 * {@code java.awt.Color} the moment the window opened. An editor is handed Java and writes a value; the
 * host's grammar spells it. A declared choice is written by its author as text and is read as a value of the
 * leaf's type — {@code 10} for an {@code int}, {@code UP} for a {@code Direction}, {@code Mining} for a
 * {@code String} — so the choice a radio button stands for is its Java, not its label.
 *
 * <p><b>Reading is total and never validates.</b> Nothing here can refuse a value, so nothing here can leave
 * a window unable to close. The one refusal is a duplicate map key, and it happens <em>at the cell</em>:
 * {@code Map.ofEntries} throws on a repeated key, so a map that wrote one would be a bot that stops running.
 *
 * <p><b>The form decides the widget, and it decides it unconditionally.</b> A leaf is its type's own editor,
 * a list is rows, a map is two columns, a record the bot declares is one row per component — and each part of
 * those is drawn the same way, as deep as the type goes (2026-09-26; one level until then). Anything else — a
 * container nobody registered, a class the bot declares that is not a record — is shown <b>as the author
 * wrote it</b> and not edited. Read-only is a first-class outcome here ({@code docs/refactor/32-generic-values.md}), not a
 * failure path: the window never hides a parameter the bot reads.
 *
 * <p>Shared by the Parameters dialog and the Runner window, so a type is entered the same way wherever it is
 * met.
 */
public final class ParamValueWidgets {

    /** How wide a value column gets, so a row of them reads as a column rather than as ragged text. */
    private static final double VALUE_WIDTH = 260;

    private ParamValueWidgets() {}

    /**
     * A variable's handle plus a reader turning its widget's UI state back into the value the field takes, as
     * a tree with the imports it names.
     *
     * <p>An empty reading means <em>this widget has no Java for what is in it</em> — an empty radio group, a
     * leaf no editor could draw — and a caller writes nothing rather than guessing.
     */
    public record ValueEditor(String group, String name, Supplier<Optional<JavaValue>> read) {

        static ValueEditor of(String group, ParameterRow row, Supplier<Optional<JavaValue>> read) {
            return new ValueEditor(group, row.name(), read);
        }

        /** True when this reader was built from the row called {@code rowName} in {@code rowGroup}. */
        public boolean describes(String rowGroup, String rowName) {
            return name.equals(rowName) && group.equals(rowGroup == null ? "" : rowGroup);
        }
    }

    /**
     * The widget for one {@link ParameterRow} of {@code group}, of type {@code form}, seeded from its current
     * value.
     *
     * @param group  the section the row is filed under — half of the handle a reader is keyed by
     * @param config the project a plugin's editor builds its services for
     */
    public static Node build(String group, ParameterRow row, Type form, ProjectConfig config,
                             List<ValueEditor> sink) {
        return build(group, row, form, config, BotRecords.none(), sink);
    }

    /**
     * The same, told what the bot declares itself — which is what lets a field typed with one of the bot's
     * own records be edited component by component rather than shown as written.
     */
    public static Node build(String group, ParameterRow row, Type form, ProjectConfig config,
                             BotRecords records, List<ValueEditor> sink) {
        return build(group, row, form, config, ApiDocs.EMPTY, records, sink);
    }

    /** The same, with the plugins' javadoc a chain's call rows describe their calls by. */
    public static Node build(String group, ParameterRow row, Type form, ProjectConfig config, ApiDocs docs,
                             BotRecords records, List<ValueEditor> sink) {
        return build(group, row, form, config, docs, records, List.of(), sink);
    }

    /**
     * The same, for a list of text a {@code @Choices} class ranks (2026-12-18): {@code offered} are the names its fact
     * holds on this PC, each a row to tick and rank. None offered: the row's usual editor.
     */
    public static Node build(String group, ParameterRow row, Type form, ProjectConfig config, ApiDocs docs,
                             BotRecords records, List<String> offered, List<ValueEditor> sink) {
        String owner = group == null ? "" : group;
        ValueEditors.Context ctx = ValueEditors.Context.of(config, docs);
        Node widget = cell(owner, row, form == null ? ValueTypes.NONE : form,
                records == null ? BotRecords.none() : records, ctx, offered, sink);
        widget.setId("param-value-" + row.name());
        return widget;
    }

    /**
     * The editor for one value of {@code form} outside the Parameters window — the canvas's container
     * popover (picker 6e2) — seeded from {@code written}, with the same rows, grid and cells a row gets.
     */
    public static ValueEditors.Editor valueEditor(Type form, Optional<SourceNode> written, ProjectConfig config,
                                                  BotRecords records) {
        return valueEditor(form, written, config, ApiDocs.EMPTY, records);
    }

    /** The same, with the plugins' javadoc a chain's call rows describe their calls by. */
    public static ValueEditors.Editor valueEditor(Type form, Optional<SourceNode> written, ProjectConfig config,
                                                  ApiDocs docs, BotRecords records) {
        return editor(PluginHost.grammar(), form, written, records == null ? BotRecords.none() : records,
                ValueEditors.Context.of(config, docs));
    }

    /** The same widget, pinned to one width — what a list of rows wants, and a form does not. */
    public static Node buildFixedWidth(String group, ParameterRow row, Type form, ProjectConfig config,
                                       List<ValueEditor> sink) {
        Node widget = build(group, row, form, config, sink);
        if (widget instanceof javafx.scene.layout.Region region) region.setPrefWidth(VALUE_WIDTH);
        return widget;
    }

    /**
     * The type's {@link #editor}, one level at a time as deep as the type goes, or read-only as a whole when
     * some part of it has no editor at all. No declared choices since 2026-10-29: an enum is its own set.
     */
    private static Node cell(String group, ParameterRow row, Type form, BotRecords records,
                             ValueEditors.Context ctx, List<String> offered, List<ValueEditor> sink) {
        ValueGrammar grammar = PluginHost.grammar();
        String why = whyNotEditable(form, records);
        if (why != null) return unreadable(row, why);
        Optional<SourceNode> written = row.value().map(JavaValue::written);
        boolean texts = ValueTypes.container(form).filter(container -> container == ValueContainer.LIST).isPresent()
                && ValueTypes.arguments(form).getLast() == String.class;
        ValueEditors.Editor editor = texts && !offered.isEmpty() ? learnedOrder(grammar, form, written, offered)
                : editor(grammar, form, written, records, ctx);
        ValueEditors.stretch(editor.node());
        sink.add(ValueEditor.of(group, row, editor.read()));
        return editor.node();
    }

    /**
     * Why no cell here can write {@code form}, or null when one can — at any depth: a list of maps of records
     * is editable when every part of it is.
     *
     * <p>A leaf is always drawn: a leaf nothing declares is its own editor's disabled field, holding the Java
     * as written and read back untouched.
     */
    static String whyNotEditable(Type form, BotRecords records) {
        if (ValueTypes.isLeaf(form)) return null;
        if (form instanceof ValueTypes.BotClass declared) {
            // A bot's own enum is a choice of its constants, which the host reads through their stand-ins.
            return botEnum(declared, records) ? null : records.whyNotEditable(declared);
        }
        Optional<ValueContainer<?>> container = ValueTypes.container(form);
        if (container.isEmpty()) return "no editor here writes " + ValueTypes.sourceName(form);
        for (Type argument : ValueTypes.arguments(form)) {
            String why = whyNotEditable(argument, records);
            if (why != null) return why;
        }
        return null;
    }

    // --- the editable cells --------------------------------------------------------------------------------

    /**
     * The editor for one value of {@code form}, seeded from {@code written} — a leaf's own editor, a list as
     * rows, a map as two columns, a record as one row per component, each part drawn by this same method.
     *
     * <p><b>A part nothing edited reads back as it was written</b>, so an editor that answers blank for a
     * value it holds (a leaf no plugin draws) never drops the part out of the composite around it. A part
     * {@link #whyNotEditable} refuses is shown as written and kept.
     */
    static ValueEditors.Editor editor(ValueGrammar grammar, Type form, Optional<SourceNode> written,
                                      BotRecords records, ValueEditors.Context ctx) {
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        if (ValueTypes.isLeaf(form)) {
            ValueEditors.Editor leaf = ValueEditors.framed(
                    ValueEditors.editorFor(form, written.map(SourceNode::source).orElse(null), ctx));
            return new ValueEditors.Editor(leaf.node(), () -> leaf.read().get().or(() -> kept));
        }
        if (whyNotEditable(form, records) != null) return keptAsWritten(form, written);
        if (form instanceof ValueTypes.BotClass declared) {
            return botEnum(declared, records) ? botEnumChoice(grammar, form, declared, written, ctx)
                    : recordRows(grammar, declared, written, records, ctx);
        }
        ValueContainer<?> container = ValueTypes.container(form).orElseThrow();
        List<Type> arguments = ValueTypes.arguments(form);
        if (container == ValueContainer.LIST && arguments.getLast() instanceof ValueTypes.BotClass element
                && botEnum(element, records)) {
            return botEnumOrder(grammar, form, element, written, ctx);
        }
        if ((container == ValueContainer.LIST || container == ValueContainer.SET)
                && toggled(arguments.getLast()) && grammar.known(arguments.getLast())) {
            // Only an enum the grammar reads: one nobody declares could be neither read nor written, and the
            // strip would hand back an empty list over the author's. Only a small one: a hundred keys as
            // toggles is a wall, and rows of the key's own picker are how a few of them are chosen.
            Class<?> cls = (Class<?>) arguments.getLast();
            return enumToggles(grammar, form, cls, List.of(cls.getEnumConstants()), written);
        }
        if (container == ValueContainer.LIST) {
            return arguments.getLast() == String.class
                    ? textLines(grammar, form, written)
                    : listRows(grammar, form, arguments.getLast(), written, records, ctx, false);
        }
        if (container == ValueContainer.SET) {
            return listRows(grammar, form, arguments.getLast(), written, records, ctx, true);
        }
        if (container == ValueContainer.DEQUE) {
            return dequeRows(grammar, form, written, records, ctx);
        }
        if (container == ValueContainer.MAP) {
            return mapGrid(grammar, form, arguments.get(0), arguments.get(1), written, records, ctx);
        }
        return keptAsWritten(form, written);
    }

    /** A part no cell here writes: its Java as written, handed back untouched. */
    private static ValueEditors.Editor keptAsWritten(Type form, Optional<SourceNode> written) {
        Label shown = new Label(written.map(SourceNode::source).orElse("—"));
        shown.getStyleClass().add("dialog-hint-text");
        shown.setTooltip(new Tooltip("Kept as written: no editor here writes " + ValueTypes.sourceName(form) + "."));
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        return new ValueEditors.Editor(shown, () -> kept);
    }

    /** A column of a composite's rows, marked so a composite inside another one is indented beneath it. */
    private static VBox composite() {
        VBox column = new VBox(4);
        column.getStyleClass().add("param-composite");
        return column;
    }

    /**
     * A list the user fills in themselves, out of no set at all.
     *
     * <p>Text is one item per line — a newline is not a character anybody types into a value by accident,
     * where a comma is, and twenty strings are faster typed than clicked. Every other type gets a growable
     * column of that type's own editor instead.
     */
    private static ValueEditors.Editor textLines(ValueGrammar grammar, Type form, Optional<SourceNode> written) {
        List<String> items = parts(form, written).stream()
                .map(part -> grammar.valueOf(String.class, part.written()).orElse(null))
                .filter(value -> value instanceof String)
                .map(value -> (String) value)
                .toList();
        TextArea area = new TextArea(String.join("\n", items));
        area.setPrefRowCount(Math.max(3, Math.min(8, items.size() + 1)));
        area.setPromptText("One per line");
        return new ValueEditors.Editor(area, () -> ValueWire.compose(form, lines(area).stream()
                .flatMap(line -> grammar.spell(String.class, line).stream())
                .toList()));
    }

    /** {@code written} taken apart one level, or no parts for a fresh value or one nothing can read. */
    private static List<ValueGrammar.Part> parts(Type form, Optional<SourceNode> written) {
        return written.map(node -> ValueWire.partsOrNone(form, node)).orElse(List.of());
    }

    /**
     * A list of anything but text, or a set: a growable column of the element's own editor, each row with
     * ↑/↓ to reorder, ⧉ to duplicate and ✕ to remove.
     *
     * <p>A set ({@code distinct}) refuses a repeated element when it is read back, keeping the first:
     * {@code Set.of} throws on one, so writing it would be a bot that stops at start-up. Its ⧉ is left out for
     * the same reason — the copy could only ever be refused.
     */
    private static ValueEditors.Editor listRows(ValueGrammar grammar, Type form, Type element,
                                                Optional<SourceNode> written, BotRecords records,
                                                ValueEditors.Context ctx, boolean distinct) {
        List<ValueEditors.Editor> editors = new ArrayList<>();
        for (ValueGrammar.Part part : parts(form, written)) {
            editors.add(editor(grammar, part.form(), Optional.of(part.written()), records, ctx));
        }
        Node column = growable(editors, distinct ? "Nothing in this set yet." : "Nothing in this list yet.",
                () -> editor(grammar, element, Optional.empty(), records, ctx),
                distinct ? null : original -> editor(grammar, element,
                        original.read().get().map(JavaValue::written), records, ctx),
                editor -> List.of(editor.node()));

        return new ValueEditors.Editor(column, () -> {
            List<JavaValue> values = new ArrayList<>();
            for (ValueEditors.Editor editor : editors) {
                Optional<JavaValue> value = editor.read().get();
                if (value.isEmpty()) continue;
                if (distinct && values.stream().anyMatch(value.get()::sameJava)) continue;
                values.add(value.get());
            }
            return ValueWire.compose(form, values);
        });
    }

    /**
     * A list or a set of an enum's constants, as one toggle per constant in the enum's own order
     * (2026-09-27) — seven days, five mouse buttons — rather than rows each holding a picker of the same few
     * values. Read back in constant order, each at most once, which is what a set is and what a list of days
     * means; a hand-written list that repeats a constant or orders them otherwise is rewritten that way only
     * when a toggle is touched. A stack or a queue keeps its rows: there the order is the value.
     *
     * <p>{@code offered} are the constants drawn: every one.
     */
    private static ValueEditors.Editor enumToggles(ValueGrammar grammar, Type form, Class<?> constants,
                                                   List<?> offered, Optional<SourceNode> written) {
        List<Object> held = parts(form, written).stream()
                .flatMap(part -> grammar.valueOf(constants, part.written()).stream())
                .toList();
        javafx.scene.layout.FlowPane strip = new javafx.scene.layout.FlowPane(2, 2);
        List<ToggleButton> toggles = new ArrayList<>();
        for (Object constant : offered) {
            String name = ((Enum<?>) constant).name();
            ToggleButton toggle = new ToggleButton(EnumLabels.label(name));
            toggle.setTooltip(new Tooltip(name));
            toggle.setUserData(constant);
            toggle.setSelected(held.contains(constant));
            toggles.add(toggle);
        }
        strip.getChildren().addAll(toggles);
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        boolean[] touched = {false};
        toggles.forEach(toggle -> toggle.setOnAction(e -> touched[0] = true));
        return new ValueEditors.Editor(strip, () -> {
            // Untouched, the list is handed back as it was written — opening a window rewrites nothing.
            if (!touched[0] && kept.isPresent()) return kept;
            return ValueWire.compose(form, toggles.stream()
                    .filter(ToggleButton::isSelected)
                    .flatMap(toggle -> grammar.spell(constants, toggle.getUserData()).stream())
                    .toList());
        });
    }

    /**
     * A stack or a queue ({@code Deque}): the list it wraps, drawn as {@link #listRows}, and composed back
     * inside {@code new ArrayDeque<>(…)}. The top of a stack and the head of a queue are the first row.
     */
    private static ValueEditors.Editor dequeRows(ValueGrammar grammar, Type form, Optional<SourceNode> written,
                                                 BotRecords records, ValueEditors.Context ctx) {
        Type listForm = ValueTypes.container(form)
                .map(container -> container.partTypes(ValueTypes.arguments(form), 1).getFirst())
                .orElse(ValueTypes.NONE);
        Optional<SourceNode> inner = parts(form, written).stream().findFirst().map(ValueGrammar.Part::written);
        List<Type> arguments = ValueTypes.arguments(form);
        Type element = arguments.isEmpty() ? ValueTypes.NONE : arguments.getFirst();
        ValueEditors.Editor list = element == String.class
                ? textLines(grammar, listForm, inner)
                : listRows(grammar, listForm, element, inner, records, ctx, false);
        Label order = hint("First row: the top of a stack, the head of a queue.");
        return new ValueEditors.Editor(new VBox(4, order, list.node()),
                () -> list.read().get().flatMap(value -> ValueWire.compose(form, List.of(value))));
    }

    /**
     * The shared row machinery of a list, a set and a map: each row is {@code cells(item)} followed by ↑, ↓,
     * ⧉ (when {@code copy} is not {@code null}) and ✕, and an Add at the foot.
     *
     * <p>The rows are rebuilt from {@code items} itself rather than from the row the window was opened on:
     * this widget outlives several adds, moves and removes before anything is flushed back, so the row it was
     * built from is stale from the first click. {@code copy} seeds the duplicate from what the original reads
     * back now, so an edit not yet written is copied too.
     */
    private static <T> Node growable(List<T> items, String empty, java.util.function.Supplier<T> fresh,
                                     java.util.function.UnaryOperator<T> copy,
                                     java.util.function.Function<T, List<Node>> cells) {
        boolean duplicable = copy != null;
        VBox column = composite();
        Button add = new Button("Add");
        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            column.getChildren().clear();
            for (int i = 0; i < items.size(); i++) {
                T item = items.get(i);
                int at = i;
                HBox line = new HBox(6);
                line.getChildren().addAll(cells.apply(item));
                Button up = rowButton("↑", "Move up", () -> {
                    Collections.swap(items, at, at - 1);
                    rebuild[0].run();
                });
                up.setDisable(at == 0);
                Button down = rowButton("↓", "Move down", () -> {
                    Collections.swap(items, at, at + 1);
                    rebuild[0].run();
                });
                down.setDisable(at == items.size() - 1);
                line.getChildren().addAll(up, down);
                if (duplicable) {
                    line.getChildren().add(rowButton("⧉", "Duplicate", () -> {
                        items.add(at + 1, copy.apply(item));
                        rebuild[0].run();
                    }));
                }
                line.getChildren().add(rowButton("✕", "Remove", () -> {
                    items.remove(at);
                    rebuild[0].run();
                }));
                line.setAlignment(Pos.CENTER_LEFT);
                for (Node cell : cells.apply(item)) HBox.setHgrow(cell, Priority.ALWAYS);
                column.getChildren().add(line);
            }
            if (items.isEmpty()) column.getChildren().add(hint(empty));
            column.getChildren().add(add);
        };
        add.setOnAction(e -> {
            items.add(fresh.get());
            rebuild[0].run();
        });
        rebuild[0].run();
        return column;
    }

    private static Button rowButton(String glyph, String tip, Runnable action) {
        Button button = new Button(glyph);
        button.getStyleClass().add("row-icon-button");
        button.setTooltip(new Tooltip(tip));
        button.setOnAction(e -> action.run());
        return button;
    }

    /**
     * A map as two columns of its own editors, one row per entry.
     *
     * <p><b>A duplicate key is refused at the cell it was typed into</b>, marked there the moment the field
     * is left, rather than reported when the window closes. {@code Map.ofEntries} throws on a repeated key,
     * so a map that wrote one would be a bot that stops running; the marked row is the one not written, and
     * it stays on screen holding what was typed, so nothing the user entered disappears silently.
     */
    private static ValueEditors.Editor mapGrid(ValueGrammar grammar, Type form, Type keyType, Type valueType,
                                               Optional<SourceNode> written, BotRecords records,
                                               ValueEditors.Context ctx) {
        Type entryForm = ValueTypes.container(form)
                .map(container -> container.partTypes(ValueTypes.arguments(form), 1).getFirst())
                .orElse(ValueTypes.NONE);

        List<Entry> entries = new ArrayList<>();
        for (ValueGrammar.Part part : parts(form, written)) {
            List<ValueGrammar.Part> pair = ValueWire.partsOrNone(part.form(), part.written());
            if (pair.size() != 2) continue;
            entries.add(new Entry(Optional.of(pair.get(0).written()), Optional.of(pair.get(1).written())));
        }
        Factory cellOf = entry -> new Cell(editor(grammar, keyType, entry.key(), records, ctx),
                editor(grammar, valueType, entry.value(), records, ctx));

        List<Cell> cells = new ArrayList<>();
        // The watcher is wired once per cell, where the cell is made: the rows are rebuilt on every add, move
        // and remove, so wiring it there would stack one listener per rebuild on the same field.
        for (Entry entry : entries) cells.add(watched(cells, cellOf.cell(entry)));
        // ⧉ copies the entry as it reads back now; the copy's key is then marked as a repeat until changed,
        // which is the point of duplicating an entry — keep the value, give it a new key.
        Node column = growable(cells, "Nothing in this map yet.",
                () -> watched(cells, cellOf.cell(new Entry(Optional.empty(), Optional.empty()))),
                original -> watched(cells, cellOf.cell(new Entry(
                        original.key().read().get().map(JavaValue::written),
                        original.value().read().get().map(JavaValue::written)))),
                cell -> List.of(cell.key().node(), new Label("→"), cell.value().node()));

        return new ValueEditors.Editor(column, () -> {
            List<JavaValue> pairs = new ArrayList<>();
            List<JavaValue> seen = new ArrayList<>();
            for (Cell cell : cells) {
                Optional<JavaValue> key = cell.key().read().get();
                Optional<JavaValue> value = cell.value().read().get();
                // The duplicate is refused here as well as at the cell, because a key may be typed into a row
                // that is never focused out of. The first one written wins, which is the one on screen above.
                if (key.isEmpty() || value.isEmpty() || seen.stream().anyMatch(key.get()::sameJava)) continue;
                seen.add(key.get());
                ValueWire.compose(entryForm, List.of(key.get(), value.get())).ifPresent(pairs::add);
            }
            return ValueWire.compose(form, pairs);
        });
    }

    /**
     * A record the bot declares, as one labelled row per component, each drawn by {@link #editor}.
     *
     * <p><b>The components are fixed, so there is no Add and no ✕.</b> A list and a map are as long as the
     * user makes them, and a record is exactly as long as its own declaration — changing that is editing the
     * record, which is a thing to do in the file and not in a parameters window.
     */
    private static ValueEditors.Editor recordRows(ValueGrammar grammar, ValueTypes.BotClass declared,
                                                  Optional<SourceNode> written, BotRecords records,
                                                  ValueEditors.Context ctx) {
        List<BotRecords.Component> components = records.componentsOf(declared);
        List<ValueGrammar.Part> held = written.flatMap(node -> records.partsOf(declared, node.source()))
                .orElse(List.of());

        VBox column = composite();
        List<ValueEditors.Editor> readers = new ArrayList<>(components.size());
        for (int i = 0; i < components.size(); i++) {
            BotRecords.Component component = components.get(i);
            Optional<SourceNode> part = i < held.size() ? Optional.of(held.get(i).written()) : Optional.empty();
            Label name = new Label(component.name());
            name.getStyleClass().add("dialog-hint-text");
            name.setMinWidth(72);

            ValueEditors.Editor editor = editor(grammar, component.form(), part, records, ctx);
            readers.add(editor);

            HBox line = new HBox(6, name, editor.node());
            line.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(editor.node(), Priority.ALWAYS);
            column.getChildren().add(line);
        }
        if (components.isEmpty()) column.getChildren().add(hint("This record has no components."));

        // Every component or none: compose declines a record with a component missing.
        return new ValueEditors.Editor(column, () -> records.compose(declared, readers.stream()
                .map(editor -> editor.read().get().orElse(null))
                .toList()));
    }

    /** One entry's two halves as the Java they are written as, or empty for a row just added. */
    private record Entry(Optional<SourceNode> key, Optional<SourceNode> value) {}

    /** Builds one map row's two editors. */
    private interface Factory {
        Cell cell(Entry entry);
    }

    /**
     * One map row, with the key watching for a key another row already has — on the key's focus leaving,
     * which for a key drawn as several controls is the whole group losing it.
     */
    private static Cell watched(List<Cell> cells, Cell cell) {
        cell.key().node().focusWithinProperty().addListener((o, was, is) -> {
            if (!is) markDuplicates(cells);
        });
        return cell;
    }

    /**
     * Marks every map row whose key a row above it already has.
     *
     * <p>Compared as the <b>tree</b> each key is written as, which is what {@code Map.ofEntries} is handed:
     * two rows writing one key are one key, whatever either field displays.
     */
    private static void markDuplicates(List<Cell> cells) {
        List<JavaValue> seen = new ArrayList<>();
        for (Cell cell : cells) {
            Optional<JavaValue> key = cell.key().read().get();
            boolean clash = key.isPresent() && seen.stream().anyMatch(key.get()::sameJava);
            if (!clash) key.ifPresent(seen::add);
            cell.key().node().getStyleClass().remove("field-error");
            if (clash) cell.key().node().getStyleClass().add("field-error");
            Tooltip.install(cell.key().node(), clash
                    ? new Tooltip("Another row already has this key, so this one is not written. "
                                  + "A map cannot hold one key twice.")
                    : null);
        }
    }

    /** One row of the map cell: the editor for its key and the editor for its value. */
    private record Cell(ValueEditors.Editor key, ValueEditors.Editor value) {}

    // --- the read-only fallback --------------------------------------------------------------------------

    /**
     * A value shown exactly as its author wrote it, with the reason it is not editable here.
     *
     * <p>The bot reads it either way, so hiding it would reproduce the fault the JSON era had: a declaration
     * the author cannot see. Nothing is added to {@code sink}, so nothing can be written back over it.
     */
    private static Node unreadable(ParameterRow row, String why) {
        Label written = new Label(row.valueText().isBlank() ? "—" : row.valueText());
        written.getStyleClass().add("dialog-hint-text");
        written.setTooltip(new Tooltip("Shown as written, not editable here: " + why + "."));
        return new VBox(2, written);
    }

    // --- the bot's own enums (GoogleSignIn's TwoStepWay, 2026-12-15) ---------------------------------------

    /** Whether {@code declared} is an enum the bot declares itself, which no plugin does. */
    private static boolean botEnum(ValueTypes.BotClass declared, BotRecords records) {
        return declared.arguments().isEmpty() && records.enumNames().contains(declared.qualifiedName());
    }

    /**
     * The constants of the bot's enum {@code declared}, in its declared order, as the host's stand-ins of them
     * ({@code ManagedConstants}); empty when the project is not read.
     */
    private static List<Enum<?>> botEnumConstants(ValueTypes.BotClass declared,
                                                  List<ManagedConstants.Constant> known) {
        return known.stream()
                .filter(constant -> constant.owner().equals(declared.qualifiedName())
                        && constant.member() instanceof Enum<?>)
                .findFirst()
                .map(constant -> Arrays.stream(((Enum<?>) constant.member()).getDeclaringClass().getEnumConstants())
                        .<Enum<?>>map(each -> (Enum<?>) each).toList())
                .orElse(List.of());
    }

    /** What {@code written} holds, read through the bot's own constants. */
    private static Optional<Object> botValue(ValueGrammar grammar, Optional<SourceNode> written,
                                             List<ManagedConstants.Constant> known) {
        return written.flatMap(node -> grammar.valueOfAny(node.source(), new ManagedConstants.Lookup(known, grammar)));
    }

    /**
     * What {@code row}'s list holds, as a person reads it: {@code Tap yes, Sms code}, and {@code None} when it is
     * empty. Only a list of enum constants or of text has words; any other value answers empty, shown as written.
     */
    static Optional<String> listWords(ParameterRow row, Type form, ValueEditors.Context ctx) {
        if (ValueTypes.container(form).filter(container -> container == ValueContainer.LIST).isEmpty()) {
            return Optional.empty();
        }
        Optional<SourceNode> written = row.value().map(JavaValue::written);
        return botValue(PluginHost.grammar(), written, ctx.constants().get())
                .filter(value -> value instanceof List<?> list
                        && list.stream().allMatch(each -> each instanceof Enum<?> || each instanceof String))
                .map(value -> value instanceof List<?> list && !list.isEmpty()
                        ? list.stream().map(each -> each instanceof Enum<?> constant
                                ? EnumLabels.label(constant.name()) : String.valueOf(each))
                                .collect(Collectors.joining(", "))
                        : "None");
    }

    /** One of the bot's enum constants: a dropdown, written back only once changed. */
    private static ValueEditors.Editor botEnumChoice(ValueGrammar grammar, Type form, ValueTypes.BotClass declared,
                                                     Optional<SourceNode> written, ValueEditors.Context ctx) {
        List<ManagedConstants.Constant> known = ctx.constants().get();
        List<Enum<?>> constants = botEnumConstants(declared, known);
        if (constants.isEmpty()) return keptAsWritten(form, written);
        ComboBox<Enum<?>> box = new ComboBox<>();
        box.getItems().setAll(constants);
        box.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Enum<?> constant) {
                return constant == null ? "" : EnumLabels.label(constant.name());
            }

            @Override public Enum<?> fromString(String text) {
                return null;
            }
        });
        botValue(grammar, written, known).filter(constants::contains).map(value -> (Enum<?>) value)
                .ifPresent(box::setValue);
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        boolean[] touched = {false};
        box.setOnAction(e -> touched[0] = true);
        return new ValueEditors.Editor(box, () -> {
            if (!touched[0] || box.getValue() == null) return kept;
            return grammar.spell(box.getValue().getDeclaringClass(), box.getValue());
        });
    }

    /**
     * A list of the bot's enum constants, where the order is the value (a ranked list of ways): every constant one
     * row, ticked when held, the held ones first in their order, ↑/↓ to rank. Read back as the ticked rows top first;
     * untouched, as it was written.
     */
    private static ValueEditors.Editor botEnumOrder(ValueGrammar grammar, Type form, ValueTypes.BotClass element,
                                                    Optional<SourceNode> written, ValueEditors.Context ctx) {
        List<ManagedConstants.Constant> known = ctx.constants().get();
        List<Enum<?>> constants = botEnumConstants(element, known);
        if (constants.isEmpty()) return keptAsWritten(form, written);
        List<Enum<?>> held = botValue(grammar, written, known)
                .filter(value -> value instanceof List<?>)
                .map(value -> ((List<?>) value).stream().filter(constants::contains)
                        .<Enum<?>>map(each -> (Enum<?>) each).distinct().toList())
                .orElse(List.of());
        List<Enum<?>> rows = new ArrayList<>(held);
        constants.stream().filter(constant -> !rows.contains(constant)).forEach(rows::add);
        Set<Enum<?>> ticked = new HashSet<>(held);
        boolean[] touched = {false};
        VBox column = composite();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            column.getChildren().clear();
            for (int i = 0; i < rows.size(); i++) {
                Enum<?> constant = rows.get(i);
                int at = i;
                CheckBox box = new CheckBox(EnumLabels.label(constant.name()));
                box.setTooltip(new Tooltip(constant.name()));
                box.setSelected(ticked.contains(constant));
                box.setOnAction(e -> {
                    touched[0] = true;
                    if (box.isSelected()) ticked.add(constant);
                    else ticked.remove(constant);
                });
                HBox spacer = new HBox();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                Button up = rowButton("↑", "Move up", () -> {
                    touched[0] = true;
                    Collections.swap(rows, at, at - 1);
                    draw[0].run();
                });
                up.setDisable(at == 0);
                Button down = rowButton("↓", "Move down", () -> {
                    touched[0] = true;
                    Collections.swap(rows, at, at + 1);
                    draw[0].run();
                });
                down.setDisable(at == rows.size() - 1);
                HBox line = new HBox(6, box, spacer, up, down);
                line.setAlignment(Pos.CENTER_LEFT);
                column.getChildren().add(line);
            }
            column.getChildren().add(hint("Ticked ones, top first."));
        };
        draw[0].run();
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        return new ValueEditors.Editor(column, () -> {
            if (!touched[0] && kept.isPresent()) return kept;
            List<Enum<?>> picked = rows.stream().filter(ticked::contains).toList();
            return grammar.spell(ValueTypes.listOf(constants.getFirst().getDeclaringClass()), picked);
        });
    }

    /**
     * A list of text a {@code @Choices} class ranks (2026-12-18, plan {@code 2026-12-12-ask-once-choices.md} phase 6b),
     * drawn as {@link #botEnumOrder} draws a bot's enum: the held names first in their order, then each name runs have
     * seen and the list lacks, one row each, ticked when held, ↑/↓ to rank; a field adds a name no run saw yet, ticked.
     * Read back as the ticked rows top first; untouched, as it was written.
     */
    private static ValueEditors.Editor learnedOrder(ValueGrammar grammar, Type form, Optional<SourceNode> written,
                                                    List<String> offered) {
        List<ValueGrammar.Part> parts = parts(form, written);
        List<String> held = parts.stream()
                .map(part -> grammar.valueOf(String.class, part.written()).orElse(null))
                .filter(value -> value instanceof String)
                .map(value -> (String) value)
                .distinct()
                .toList();
        long read = parts.stream().filter(part -> grammar.valueOf(String.class, part.written())
                .filter(String.class::isInstance).isPresent()).count();
        // A name written as a constant or a call is no row: ticking one would drop it from the list, so the whole list
        // is kept as written instead.
        if (read < parts.size() || written.filter(node -> grammar.valueOf(form, node).isEmpty()).isPresent()) {
            return keptAsWritten(form, written);
        }
        List<String> rows = new ArrayList<>(held);
        offered.stream().filter(name -> !rows.contains(name)).forEach(rows::add);
        Set<String> ticked = new HashSet<>(held);
        boolean[] touched = {false};
        VBox column = composite();
        Runnable[] draw = new Runnable[1];
        // Made once, so a half-typed name survives a ↑/↓ that redraws the rows.
        TextField other = new TextField();
        other.setPromptText("Add a name runs have not seen…");
        Runnable add = () -> {
            String name = other.getText().strip();
            if (name.isEmpty()) return;
            touched[0] = true;
            if (!rows.contains(name)) rows.add(name);
            ticked.add(name);
            other.clear();
            draw[0].run();
        };
        other.setOnAction(e -> add.run());
        HBox.setHgrow(other, Priority.ALWAYS);
        HBox adding = new HBox(6, other, rowButton("+", "Add and tick", add));
        adding.setAlignment(Pos.CENTER_LEFT);
        Label told = hint("Ticked ones, top first. Names come from what runs saw.");
        draw[0] = () -> {
            column.getChildren().clear();
            for (int i = 0; i < rows.size(); i++) {
                String name = rows.get(i);
                int at = i;
                CheckBox box = new CheckBox(name);
                box.setSelected(ticked.contains(name));
                if (!held.contains(name) && !ticked.contains(name)) box.setTooltip(new Tooltip("Seen by a run"));
                box.setOnAction(e -> {
                    touched[0] = true;
                    if (box.isSelected()) ticked.add(name);
                    else ticked.remove(name);
                });
                HBox spacer = new HBox();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                Button up = rowButton("↑", "Move up", () -> {
                    touched[0] = true;
                    Collections.swap(rows, at, at - 1);
                    draw[0].run();
                });
                up.setDisable(at == 0);
                Button down = rowButton("↓", "Move down", () -> {
                    touched[0] = true;
                    Collections.swap(rows, at, at + 1);
                    draw[0].run();
                });
                down.setDisable(at == rows.size() - 1);
                HBox line = new HBox(6, box, spacer, up, down);
                line.setAlignment(Pos.CENTER_LEFT);
                column.getChildren().add(line);
            }
            column.getChildren().addAll(adding, told);
        };
        draw[0].run();
        Optional<JavaValue> kept = written.map(JavaValue::kept);
        return new ValueEditors.Editor(column, () -> {
            if (!touched[0] && kept.isPresent()) return kept;
            return ValueWire.compose(form, rows.stream().filter(ticked::contains)
                    .flatMap(name -> grammar.spell(String.class, name).stream())
                    .toList());
        });
    }

    /** The largest enum whose constants are drawn as one strip of toggles; above it, rows of its own picker. */
    private static final int TOGGLES = 16;

    /** Whether {@code type} is an enum small enough for a strip of toggles. */
    private static boolean toggled(Type type) {
        return type instanceof Class<?> cls && cls.isEnum() && cls.getEnumConstants().length <= TOGGLES;
    }

    // --- small helpers ------------------------------------------------------------------------------------

    private static List<String> lines(TextArea area) {
        return area.getText() == null ? List.of()
                : area.getText().lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-hint-text");
        return label;
    }
}
