// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.edit.palette.ApiDocs;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.ChainSlots;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * The JavaFX half of {@link FallbackShape.Calls}: one row per call, folded to its summary, unfolded to an editor per
 * argument (spec {@code 2026-12-12-chain-call-rows-design.md}, mockup D). Every edit goes through the chain — removed,
 * replayed with new arguments, or a link invoked — and the value it builds is written by the grammar and read back
 * into fresh rows; an edit the chain refuses keeps the rows and says why under the row.
 */
final class CallRowsView {

    static final String CLOSED_TIP = "Kept exactly as written: BotMaker could not run this call to read it. "
            + "You can remove it, or change it in the code.";

    private CallRowsView() {}

    static ValueEditors.Editor editor(ValueGrammar grammar, FallbackShape.Calls calls, ValueEditors.Context ctx,
                                      Consumer<JavaValue> onChange, int depth) {
        Rows rows = new Rows(grammar, calls, ctx, onChange, depth);
        return new ValueEditors.Editor(rows.root, () -> rows.written);
    }

    /** The words of a call: its {@code @Chains.Says}, else its javadoc's first sentence, else none. */
    static Optional<String> description(Optional<String> says, Executable method, ApiDocs docs) {
        if (says.isPresent()) return says;
        List<String> types = Arrays.stream(method.getParameterTypes()).map(Class::getSimpleName).toList();
        String owner = method.getDeclaringClass().getSimpleName();
        // A constructor's javadoc is filed under its class's simple name, as javadoc names it.
        return docs.summary(owner, method instanceof Constructor<?> ? owner : method.getName(), types);
    }

    private static final class Rows {
        private final ValueGrammar grammar;
        private final ValueEditors.Context ctx;
        private final Consumer<JavaValue> onChange;
        private final int depth;
        private final VBox root = new VBox(4);
        private final VBox list = new VBox(2);
        private final Label addRefusal = refusalLabel();
        private final Set<Integer> open = new TreeSet<>();
        private final List<Label> summaries = new ArrayList<>();
        private final List<Label> refusals = new ArrayList<>();
        private FallbackShape.Calls calls;
        private Optional<JavaValue> written = Optional.empty();

        Rows(ValueGrammar grammar, FallbackShape.Calls calls, ValueEditors.Context ctx, Consumer<JavaValue> onChange,
             int depth) {
            this.grammar = grammar;
            this.calls = calls;
            this.ctx = ctx;
            this.onChange = onChange;
            this.depth = depth;
            root.getStyleClass().add("call-rows");
            list.getStyleClass().add("call-rows-list");
            Button add = new Button("+ add a call");
            add.getStyleClass().add("call-add");
            add.setOnAction(e -> addMenu().show(add, Side.BOTTOM, 0, 0));
            root.getChildren().addAll(list, add, addRefusal);
            draw();
        }

        private void draw() {
            list.getChildren().clear();
            summaries.clear();
            refusals.clear();
            for (int i = 0; i < calls.slots().size(); i++) list.getChildren().add(row(i));
        }

        private Node row(int index) {
            ChainSlots.Slot slot = calls.slots().get(index);
            VBox row = new VBox(2);
            row.getStyleClass().add("call-row");
            if (index == 0) row.getStyleClass().add("call-row--first");
            HBox toggle = new HBox(6);
            toggle.getStyleClass().add("call-row-toggle");
            toggle.setAlignment(Pos.CENTER_LEFT);
            Label summary = new Label(calls.summary(index, grammar));
            summary.getStyleClass().add("call-row-summary");
            summaries.add(summary);
            boolean unfolded = !slot.closed() && open.contains(index);
            if (slot.closed()) {
                row.getStyleClass().add("call-row--closed");
                Label lock = new Label("🔒");
                toggle.getChildren().addAll(lock, summary);
                Tooltip.install(row, new Tooltip(CLOSED_TIP));
            } else {
                Label chevron = new Label(unfolded ? "▾" : "▸");
                chevron.getStyleClass().add("call-row-chevron");
                Label name = new Label(slot.name());
                name.getStyleClass().add("call-row-name");
                toggle.getChildren().addAll(chevron, name);
                if (!unfolded) toggle.getChildren().add(summary);
                toggle.setOnMouseClicked(e -> {
                    if (!open.remove(index)) open.add(index);
                    draw();
                });
            }
            HBox.setHgrow(toggle, Priority.ALWAYS);
            HBox header = new HBox(6, toggle);
            header.setAlignment(Pos.CENTER_LEFT);
            if (calls.removable(index)) {
                Button remove = new Button("✕");
                remove.getStyleClass().add("call-row-remove");
                remove.setTooltip(new Tooltip("Remove this call"));
                remove.setOnAction(e -> {
                    if (apply(calls.without(index), index, true)) {
                        Set<Integer> shifted = new TreeSet<>();
                        for (int at : open) if (at != index) shifted.add(at > index ? at - 1 : at);
                        open.clear();
                        open.addAll(shifted);
                        draw();
                    }
                });
                header.getChildren().add(remove);
            }
            row.getChildren().add(header);
            if (unfolded) row.getChildren().add(body(index, slot));
            Label refusal = refusalLabel();
            refusals.add(refusal);
            row.getChildren().add(refusal);
            return row;
        }

        private Node body(int index, ChainSlots.Slot slot) {
            Executable method = slot.method().orElseThrow();
            VBox body = new VBox(4);
            body.getStyleClass().add("call-row-body");
            description(slot.says(), method, ctx.docs()).ifPresent(words -> {
                Label says = new Label(words);
                says.getStyleClass().add("call-row-says");
                says.setWrapText(true);
                body.getChildren().add(says);
            });
            List<ValueGrammar.Part> parts = slot.arguments();
            Parameter[] parameters = method.getParameters();
            int fixed = method.isVarArgs() ? parameters.length - 1 : parameters.length;
            for (int j = 0; j < Math.min(fixed, parts.size()); j++) {
                body.getChildren().add(line(label(parameters[j]), argument(index, j, parts.get(j))));
            }
            if (method.isVarArgs()) {
                FlowPane chips = new FlowPane(4, 4);
                for (int j = fixed; j < parts.size(); j++) {
                    int at = j;
                    Button drop = new Button("✕");
                    drop.getStyleClass().add("call-chip-remove");
                    drop.setOnAction(e -> edit(index, values -> values.remove(at), true));
                    HBox chip = new HBox(2, argument(index, j, parts.get(j)), drop);
                    chip.setAlignment(Pos.CENTER_LEFT);
                    chip.getStyleClass().add("call-chip");
                    chips.getChildren().add(chip);
                }
                Class<?> component = parameters[fixed].getType().getComponentType();
                Button more = new Button("+");
                more.getStyleClass().add("call-chip-add");
                Optional<Object> start = FallbackShape.Calls.start(component, grammar);
                if (start.isEmpty()) {
                    more.setDisable(true);
                    Tooltip.install(chips, new Tooltip("No starting value for " + component.getSimpleName()));
                } else {
                    more.setTooltip(new Tooltip("Add a " + component.getSimpleName()));
                    more.setOnAction(e -> edit(index, values -> values.add(start.get()), true));
                }
                chips.getChildren().add(more);
                body.getChildren().add(line(label(parameters[fixed]), chips));
            }
            return body;
        }

        /** An argument's own editor; a change is replayed at once, and the rows stay so a field keeps its focus. */
        private Node argument(int index, int part, ValueGrammar.Part written) {
            ValueEditors.Editor editor = ValueEditors.editorFor(written.form(), written.source(), ctx,
                    changed -> grammar.valueOf(written.form(), changed.source()).ifPresentOrElse(
                            value -> edit(index, values -> values.set(part, value), false),
                            () -> refuse(index, "This value cannot be read")),
                    depth + 1);
            return editor.node();
        }

        private void edit(int index, Consumer<List<Object>> change, boolean redraw) {
            Optional<List<Object>> held = calls.parts(index);
            if (held.isEmpty()) {
                refuse(index, "This call is kept as written");
                return;
            }
            List<Object> values = new ArrayList<>(held.get());
            change.accept(values);
            if (apply(calls.withArgs(index, values), index, false) && redraw) draw();
        }

        /**
         * Takes the edit's value as the editor's: written by the grammar and read back into the rows, so the next
         * edit starts from what will be written. False, and the row says why, when it is refused.
         */
        private boolean apply(FallbackShape.Edited edited, int index, boolean redraw) {
            if (edited.refusal().isPresent()) {
                refuse(index, edited.refusal().get());
                return false;
            }
            Optional<JavaValue> next = calls.write(grammar, edited.value().orElseThrow());
            Optional<FallbackShape.Calls> reread = next.map(value -> FallbackShape.of(grammar, calls.type(),
                    value.source(), depth)).filter(FallbackShape.Calls.class::isInstance)
                    .map(FallbackShape.Calls.class::cast);
            if (reread.isEmpty()) {
                refuse(index, "BotMaker cannot write this chain back");
                return false;
            }
            // The writer compacts: a call that changes nothing is dropped and a repeated link folded into its first
            // place, so rows whose calls moved are drawn again, whatever the edit asked.
            boolean moved = !names(reread.get()).equals(names(calls));
            calls = reread.get();
            written = next;
            if (onChange != null) onChange.accept(next.get());
            if (redraw || moved) {
                if (moved && !redraw) open.removeIf(at -> at >= calls.slots().size());
                draw();
            } else {
                for (int i = 0; i < summaries.size() && i < calls.slots().size(); i++) {
                    summaries.get(i).setText(calls.summary(i, grammar));
                }
                refusals.forEach(label -> show(label, null));
            }
            show(addRefusal, null);
            return true;
        }

        private static List<String> names(FallbackShape.Calls calls) {
            return calls.slots().stream().map(ChainSlots.Slot::name).toList();
        }

        private void refuse(int index, String why) {
            refusals.forEach(label -> show(label, null));
            show(addRefusal, null);
            show(index >= 0 && index < refusals.size() ? refusals.get(index) : addRefusal, why);
        }

        private ContextMenu addMenu() {
            ContextMenu menu = new ContextMenu();
            menu.getStyleClass().add("call-add-menu");
            TextField search = new TextField();
            search.setPromptText("Search the calls");
            CustomMenuItem field = new CustomMenuItem(search, false);
            menu.getItems().add(field);
            List<CustomMenuItem> entries = new ArrayList<>();
            for (ChainSlots.Link link : calls.links()) {
                Label name = new Label(link.label() + (calls.has(link) ? "  · already set" : ""));
                VBox content = new VBox(1, name);
                description(link.says(), link.method(), ctx.docs()).ifPresent(words -> {
                    Label says = new Label(words);
                    says.getStyleClass().add("call-row-says");
                    content.getChildren().add(says);
                });
                CustomMenuItem item = new CustomMenuItem(content);
                item.getStyleClass().add("call-add-item");
                if (calls.has(link)) content.getStyleClass().add("call-add-item--set");
                Optional<String> refusal = calls.addable(link, grammar);
                if (refusal.isPresent()) {
                    // Greyed rather than disabled, so its tooltip still says why.
                    content.getStyleClass().add("call-add-item--off");
                    item.setHideOnClick(false);
                    Tooltip.install(content, new Tooltip(refusal.get()));
                } else {
                    item.setOnAction(e -> {
                        int before = calls.slots().size();
                        if (apply(calls.adding(link, grammar), -1, false)) {
                            // Folded into an earlier call of the same link, the new call has no row of its own.
                            if (calls.slots().size() > before) open.add(calls.slots().size() - 1);
                            draw();
                        }
                    });
                }
                item.getProperties().put(ChainSlots.Link.class, link.label().toLowerCase(Locale.ROOT));
                entries.add(item);
            }
            menu.getItems().addAll(entries);
            search.textProperty().addListener((o, was, now) -> {
                String typed = now == null ? "" : now.strip().toLowerCase(Locale.ROOT);
                for (CustomMenuItem item : entries) {
                    item.setVisible(((String) item.getProperties().get(ChainSlots.Link.class)).contains(typed));
                }
            });
            menu.setOnShown(e -> search.requestFocus());
            return menu;
        }

        private static HBox line(String label, Node editor) {
            Label name = new Label(label);
            name.getStyleClass().add("dialog-hint-text");
            name.setMinWidth(Region.USE_PREF_SIZE);
            HBox line = new HBox(6, name, editor);
            line.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(editor, Priority.ALWAYS);
            return line;
        }

        private static String label(Parameter parameter) {
            return parameter.isNamePresent() ? parameter.getName()
                    : parameter.getType().isArray() ? parameter.getType().getComponentType().getSimpleName() + "…"
                    : parameter.getType().getSimpleName();
        }

        private static Label refusalLabel() {
            Label label = new Label();
            label.getStyleClass().addAll("call-row-refusal", "dialog-error-text");
            label.setWrapText(true);
            show(label, null);
            return label;
        }

        private static void show(Label label, String why) {
            label.setText(why == null ? "" : why);
            label.setVisible(why != null);
            label.setManaged(why != null);
        }
    }
}
