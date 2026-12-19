// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.cli.engine.Point;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * One type's page of a plugin window (plan {@code 2026-12-19-plugin-project.md} phase 6): tabs Gaps, Written as, Calls
 * and Palette over a {@link TypeView}. Every action is a typed {@link GlueEdit} handed to {@link Edits}; a refusal shows
 * under the row that sent it. The page holds no state: the window draws a new one from each view.
 */
final class TypePage {

    /** The index of the <i>Looks like</i> tab (phase 8 of the guidance plan), the last. */
    static final int LOOKS_LIKE = 4;

    /** Where the page sends an edit; {@code row} names the row a refusal is shown under. */
    interface Edits {
        /** Sends {@code edits} as one {@code PluginEdit}, written together. */
        void send(String row, List<GlueEdit> edits);

        default void send(String row, GlueEdit edit) {
            send(row, List.of(edit));
        }

        /** An edit the page could not build, refused before it is sent. */
        void refuse(String row, String why);
    }

    private final TypeView type;
    private final Map<String, String> refused;
    private final Edits edits;
    private final Window owner;

    private TypePage(TypeView type, Map<String, String> refused, Edits edits, Window owner) {
        this.type = type;
        this.refused = refused;
        this.edits = edits;
        this.owner = owner;
    }

    /**
     * The page of {@code type}, its tab {@code tab} selected (0 Gaps when out of range).
     *
     * @param refused the refusals of the last edits, by row
     */
    static TabPane of(TypeView type, Map<String, String> refused, Edits edits, Window owner, int tab) {
        return of(type, refused, edits, owner, tab, () -> hint("No showcase bot here."));
    }

    /**
     * The same, its <i>Looks like</i> tab drawn by {@code looks} ({@link LooksPage}), built only when that tab is
     * the one shown or is picked.
     */
    static TabPane of(TypeView type, Map<String, String> refused, Edits edits, Window owner, int tab,
                      Supplier<Node> looks) {
        TypePage page = new TypePage(type, refused, edits, owner);
        Tab looksLike = new Tab("Looks like");
        TabPane tabs = new TabPane(
                page.tab("Gaps" + (type.gaps().isEmpty() ? "" : " (" + type.gaps().size() + ")"),
                        type.gaps().isEmpty() ? List.of(hint("No gap: the plugin covers this type."))
                                : page.gaps(type.gaps())),
                page.tab("Written as", page.writtenAs()),
                page.tab("Calls", page.calls()),
                page.tab("Palette", page.palette()),
                looksLike);
        looksLike.setOnSelectionChanged(e -> {
            if (looksLike.isSelected() && looksLike.getContent() == null) looksLike.setContent(looks.get());
        });
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getSelectionModel().select(tab >= 0 && tab < tabs.getTabs().size() ? tab : 0);
        return tabs;
    }

    /** The rows of no type, for the pages by kind: {@link #gaps}, {@link #row}. */
    static TypePage rows(Map<String, String> refused, Edits edits, Window owner) {
        return new TypePage(null, refused, edits, owner);
    }

    private Tab tab(String title, List<Node> rows) {
        VBox box = new VBox(6);
        box.setPadding(new Insets(10));
        box.getChildren().setAll(rows);
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return new Tab(title, scroll);
    }

    // --- Gaps ---------------------------------------------------------------------------------------------------

    /** A row per gap of {@code gaps}, each with Fix and Dismiss…; also the by-kind tabs' (KindPage). */
    List<Node> gaps(List<Gap> gaps) {
        List<Node> rows = new ArrayList<>();
        for (Gap gap : gaps) {
            String row = "gap:" + gap.kind().id() + ":" + gap.member();
            rows.add(row(row, gap.kind().displayName() + (gap.member().isType() ? "" : " — " + shown(gap.member()))
                            + ": " + gap.why(),
                    button("Fix", () -> edits.send(row, new GlueEdit.Fix(gap))),
                    button("Dismiss…", () -> ask("Dismiss this gap", "Why is it no gap? (kept in check.txt)", "")
                            .ifPresent(why -> edits.send(row, new GlueEdit.Dismiss(gap.member(), why))))));
        }
        return rows;
    }

    // --- Written as ---------------------------------------------------------------------------------------------

    private List<Node> writtenAs() {
        List<Node> rows = new ArrayList<>();
        List<GlueStep> shapes = type.shapes();
        if (shapes.isEmpty()) rows.add(hint("The plugin does not declare this type."));
        for (GlueStep shape : shapes) {
            String row = "shape:" + shape.step() + ":" + shape.members();
            String text = shape.step() + "(" + names(shape.members()) + ")";
            if (shape.step().equals("writtenAs") && !shape.members().isEmpty()) {
                Member factory = shape.members().getFirst();
                rows.add(row(row, text, button("Remove", () -> edits.send(row, new GlueEdit.RemoveShape(factory)))));
            } else {
                rows.add(row(row, text));
            }
        }
        List<LibraryMember> unshaped = type.members().stream().filter(m -> m.role() == Role.FACTORY)
                .filter(m -> shapes.stream().noneMatch(s -> s.step().equals("writtenAs")
                        && s.members().contains(m.id())))
                .toList();
        if (!unshaped.isEmpty()) {
            rows.add(section("Factories with no shape"));
            for (LibraryMember factory : unshaped) {
                String row = "add-shape:" + factory.id();
                rows.add(row(row, shown(factory.id()),
                        button("Add shape", () -> edits.send(row, new GlueEdit.AddShape(factory.id())))));
            }
        }
        return rows;
    }

    // --- Calls --------------------------------------------------------------------------------------------------

    private List<Node> calls() {
        List<Node> rows = new ArrayList<>();
        if (type.facts().isEmpty()) rows.add(hint("No call fact: the type's calls say nothing of each other."));
        for (GlueStep fact : type.facts()) {
            String row = "fact:" + fact.step() + ":" + fact.members();
            List<LibraryMember> calls = fact.members().stream()
                    .map(m -> type.members().stream().filter(lm -> lm.id().equals(m)).findFirst()
                            .orElse(new LibraryMember(m, Role.ACTION)))
                    .toList();
            rows.add(row(row, fact.step() + ": " + names(fact.members()), button("Remove",
                    () -> point(row, fact.step(), calls).ifPresent(p -> edits.send(row, new GlueEdit.RemoveFact(p))))));
        }
        // Every member: converts takes two factories, clearedOn may be cleared by one.
        if (type.members().size() >= 2) {
            rows.add(row("fact:new", "", button("+ fact", () -> newFact(type.members())
                    .ifPresent(p -> edits.send("fact:new", new GlueEdit.AddFact(p))))));
        }
        return rows;
    }

    /** Asks a fact's step and calls; empty when cancelled or the calls do not make that step. */
    private Optional<Point> newFact(List<LibraryMember> callable) {
        Dialog<Point> dialog = new Dialog<>();
        dialog.setTitle("Add a call fact");
        dialog.setHeaderText("What do these calls of " + simple(type.name()) + " say of each other?");
        ChoiceBox<String> step = new ChoiceBox<>(FXCollections.observableArrayList(Point.STEPS));
        step.getSelectionModel().selectFirst();
        ListView<LibraryMember> calls = new ListView<>(FXCollections.observableArrayList(callable));
        calls.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        calls.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(LibraryMember member, boolean empty) {
                super.updateItem(member, empty);
                setText(empty || member == null ? null : shown(member.id()));
            }
        });
        calls.setPrefHeight(220);
        // The order picked is the fact's order (after's later call first): the selection lists by index, not by click.
        List<LibraryMember> picked = new ArrayList<>();
        Label order = hint("");
        calls.getSelectionModel().getSelectedItems().addListener((ListChangeListener<LibraryMember>) change -> {
            List<LibraryMember> now = calls.getSelectionModel().getSelectedItems();
            picked.removeIf(m -> !now.contains(m));
            now.stream().filter(m -> !picked.contains(m)).forEach(picked::add);
            order.setText(picked.isEmpty() ? "" : "In this order: " + picked.stream().map(m -> shown(m.id()))
                    .collect(Collectors.joining(", ")));
        });
        Label why = hint("Pick two calls or more, in order, Ctrl+click for each after the first; the first is the later"
                + " call of after, the call of implies, what clears of clearedOn (converts takes two factories).");
        dialog.getDialogPane().setContent(new VBox(8, step, calls, order, why));
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(button -> button == ButtonType.OK
                ? point("fact:new", step.getValue(), List.copyOf(picked)).orElse(null)
                : null);
        dialog.initOwner(owner);
        ThemedWindows.apply(dialog);
        return dialog.showAndWait();
    }

    private Optional<Point> point(String row, String step, List<LibraryMember> calls) {
        try {
            return Optional.of(Point.of(step, type.name(), calls));
        } catch (IllegalArgumentException wrong) {
            edits.refuse(row, wrong.getMessage());
            return Optional.empty();
        }
    }

    // --- Palette ------------------------------------------------------------------------------------------------

    private List<Node> palette() {
        List<Node> rows = new ArrayList<>();
        Optional<GlueStep> offer = steps("offer", s -> true).stream().findFirst();
        if (offer.isPresent()) {
            String category = offer.get().words().isEmpty() ? "" : offer.get().words().getFirst();
            rows.add(row("offer", "Offered in the palette" + (category.isEmpty() ? "" : ", category " + category),
                    button("Drop", () -> edits.send("offer", new GlueEdit.Drop(type.name())))));
        } else {
            rows.add(row("offer", "Not offered in the palette", button("Offer…", () -> ask("Offer in the palette",
                    "Its category (the palette's id, util for the general one)", "util")
                    .ifPresent(category -> edits.send("offer", new GlueEdit.Offer(type.name(), category))))));
        }
        if (!type.members().isEmpty()) rows.add(section("Members"));
        for (LibraryMember member : type.members()) {
            rows.add(memberRow(member));
        }
        return rows;
    }

    private Node memberRow(LibraryMember member) {
        Member id = member.id();
        String row = "member:" + id;
        boolean hidden = !steps("hidden", s -> sameName(s, id)).isEmpty();
        boolean entry = !steps("entryPoint", s -> sameName(s, id)).isEmpty();
        boolean leads = !steps("byDefault", s -> s.members().contains(id)).isEmpty();
        Optional<GlueStep> label = steps("label", s -> sameName(s, id)).stream().findFirst();
        Optional<GlueStep> fills = steps("fills", s -> s.members().contains(id)).stream().findFirst();
        List<String> says = new ArrayList<>();
        if (hidden) says.add("hidden");
        label.ifPresent(l -> says.add("label “" + String.join(" ", l.words()) + "”"));
        if (leads) says.add("leads its overloads");
        if (entry) says.add("entry point");
        fills.ifPresent(f -> says.add("filled by the bot"));

        List<Button> buttons = new ArrayList<>();
        buttons.add(hidden ? button("Show", () -> edits.send(row, new GlueEdit.Show(id)))
                : button("Hide", () -> edits.send(row, new GlueEdit.Hide(id, ""))));
        buttons.add(button("Label…", () -> ask("Label in the palette", "What " + id.name() + " reads as",
                label.map(l -> String.join(" ", l.words())).orElse(id.name()))
                .ifPresent(text -> edits.send(row, new GlueEdit.Label(id, text)))));
        if (!leads && type.members().stream().filter(m -> m.id().name().equals(id.name())).count() > 1) {
            buttons.add(button("Lead", () -> edits.send(row, new GlueEdit.Lead(id))));
        }
        buttons.add(button(entry ? "Not an entry point" : "Entry point",
                () -> edits.send(row, new GlueEdit.EntryPoint(id, !entry))));
        // The engine fills by a factory of no parameter only.
        if (member.role() == Role.FACTORY && id.descriptor().startsWith("()") && fills.isEmpty()) {
            buttons.add(button("Fills…", () -> ask("A value the bot fills in", "What its pill says (blank: its name)",
                    "", true).ifPresent(text -> edits.send(row, new GlueEdit.Fills(id, text)))));
        }
        String text = shown(id) + "  · " + member.role().name().toLowerCase()
                + (says.isEmpty() ? "" : "  — " + String.join(", ", says));
        return row(row, text, buttons.toArray(Button[]::new));
    }

    private List<GlueStep> steps(String step, Predicate<GlueStep> also) {
        return type.palette().stream().filter(s -> s.step().equals(step)).filter(also).toList();
    }

    /** A name-wide step ({@code hidden}, {@code label}, {@code entryPoint}) names any overload of the member's name. */
    private static boolean sameName(GlueStep step, Member member) {
        return step.members().stream().anyMatch(m -> m.owner().equals(member.owner()) && m.name().equals(member.name()));
    }

    // --- rows ---------------------------------------------------------------------------------------------------

    /** A row: its text, its buttons at the right, and the refusal of its last edit under it. */
    Node row(String key, String text, Button... buttons) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        Region gap = new Region();
        HBox line = new HBox(6);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getChildren().add(label);
        line.getChildren().add(gap);
        line.getChildren().addAll(buttons);
        String refusal = refused.get(key);
        if (refusal == null) return line;
        Label why = new Label(refusal);
        why.setWrapText(true);
        why.getStyleClass().addAll("dialog-status", "dialog-status--error");
        return new VBox(2, line, why);
    }

    static Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(e -> action.run());
        return button;
    }

    private Optional<String> ask(String title, String header, String initial) {
        return ask(title, header, initial, false);
    }

    /** Asks one line; empty when cancelled. A blank answer is sent only when {@code blankAllowed}, else refused here. */
    private Optional<String> ask(String title, String header, String initial, boolean blankAllowed) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.initOwner(owner);
        ThemedWindows.apply(dialog);
        Button ok = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        if (!blankAllowed) ok.disableProperty().bind(dialog.getEditor().textProperty().map(String::isBlank));
        return dialog.showAndWait().map(String::strip);
    }

    static Label section(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-subheading");
        return label;
    }

    static Label hint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("dialog-hint");
        label.setWrapText(true);
        return label;
    }

    /** {@code Greeting::to(String)}, as a person reads a member; a type its simple name. */
    static String shown(Member member) {
        return member.isType() ? simple(member.owner()) : simple(member.owner()) + "::" + member.name()
                + member.parameters();
    }

    private static String names(List<Member> members) {
        return members.stream().map(TypePage::shown).collect(Collectors.joining(", "));
    }

    static String simple(String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('.') + 1).replace('$', '.');
    }
}
