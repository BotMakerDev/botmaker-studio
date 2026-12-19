// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The plugin window's Overview (plan {@code 2026-12-19-plugin-window-guidance.md} phase 3): what a bot's author gets
 * (the view's {@linkplain PluginView#inventory inventory} as tiles), the one <i>Recommended next</i> step from the
 * view's {@linkplain PluginView#next queue}, the last edit's one line with its full report behind a link, then the
 * counts, <i>Fix the easy ones</i>, the read-only steps and the stale dismissals ({@link KindPage#details}).
 */
final class OverviewPage {

    /** The row key of <i>Do it</i>, before its gap's {@linkplain #key key}: its refusal shows under that gap's card. */
    static final String NEXT = "overview:next:";

    /** The plural of each status, as the head counts them. */
    private static final Map<GapStatus, String> COUNTED = Map.of(GapStatus.PROBLEM, "problem",
            GapStatus.SUGGESTION, "suggestion", GapStatus.CHOICE, "choice");

    private final PluginView view;
    private final Map<String, String> refused;
    private final TypePage.Edits edits;
    private final KindPage.Moves moves;
    /** The {@linkplain #key keys} of the gaps skipped in this window, oldest first: the window's list, added to here. */
    private final List<String> skipped;
    private final VBox card = new VBox(6);

    private OverviewPage(PluginView view, Map<String, String> refused, TypePage.Edits edits, KindPage.Moves moves,
                         List<String> skipped) {
        this.view = view;
        this.refused = refused;
        this.edits = edits;
        this.moves = moves;
        this.skipped = skipped;
    }

    /**
     * The Overview of {@code view}, scrolled.
     *
     * @param skipped the {@linkplain #key keys} of the gaps <i>Skip</i> sent to the queue's end in this window;
     *                <i>Skip</i> adds to it
     * @param said    the last edit's one line (and a try's), empty before any edit
     * @param report  the last edit's whole report, shown only in its dialog
     * @param pick    what a category's tile does when clicked: the window's list filtered to that category's id
     */
    static Node of(PluginView view, Map<String, String> refused, TypePage.Edits edits, Window owner,
                   KindPage.Moves moves, List<String> skipped, List<String> said, List<String> report,
                   Consumer<String> pick) {
        OverviewPage page = new OverviewPage(view, refused, edits, moves, skipped);
        List<Node> rows = new ArrayList<>();
        if (view.failure().isEmpty()) {
            List<PluginView.Shelf> shelves = view.inventory();
            if (!shelves.isEmpty()) {
                rows.add(TypePage.section("What a bot's author gets"));
                rows.add(tiles(shelves, pick));
            }
            rows.add(TypePage.section("Recommended next"));
            page.drawCard();
            rows.add(page.card);
        }
        if (!said.isEmpty()) rows.add(lastEdit(said, report, owner));
        rows.addAll(KindPage.details(view, TypePage.rows(refused, edits, owner), edits, moves));
        VBox box = new VBox(8);
        box.setPadding(new Insets(10));
        box.getChildren().setAll(rows);
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return scroll;
    }

    /** {@code 108 problems · 53 suggestions · 116 choices}: the open gaps by status, the head's line. */
    static String byStatus(PluginView view) {
        Map<GapStatus, Integer> counts = new EnumMap<>(GapStatus.class);
        view.counts().forEach((kind, n) -> counts.merge(kind.status(), n, Integer::sum));
        return Stream.of(GapStatus.PROBLEM, GapStatus.SUGGESTION, GapStatus.CHOICE)
                .filter(s -> counts.getOrDefault(s, 0) > 0)
                .map(s -> counts.get(s) + " " + COUNTED.get(s) + (counts.get(s) == 1 ? "" : "s"))
                .collect(Collectors.joining(" · "));
    }

    /** The queue as this window orders it: the view's, each skipped gap moved to the end in the order skipped. */
    List<Gap> queue() {
        List<Gap> next = view.next();
        List<Gap> out = new ArrayList<>(next.stream().filter(g -> !skipped.contains(key(g))).toList());
        for (String skip : skipped) {
            next.stream().filter(g -> key(g).equals(skip)).findFirst().ifPresent(out::add);
        }
        return out;
    }

    /**
     * A gap as a skip and its refusal know it, its kind and member: an edit may reword a gap's {@code why} without
     * closing it, and the gap stays the one skipped.
     */
    static String key(Gap gap) {
        return gap.kind().id() + ":" + gap.member();
    }

    /** {@code skipped} less the gaps {@code view} no longer queues: a closed gap's skip goes with it. */
    static void prune(List<String> skipped, PluginView view) {
        List<String> open = view.next().stream().map(OverviewPage::key).toList();
        skipped.retainAll(open);
    }

    /** The card of the queue's first: title, why it matters, Do it, Skip, Why?, and "1 of N". */
    private void drawCard() {
        card.getStyleClass().setAll("pw-next");
        card.setPadding(new Insets(10));
        List<Gap> queue = queue();
        if (queue.isEmpty()) {
            card.getChildren().setAll(TypePage.hint(view.noLibrary().isEmpty()
                    ? "Nothing is owed: every problem and suggestion is closed. What is left are choices, which either"
                    + " way is right." : "No library to compare: " + view.noLibrary()));
            return;
        }
        Gap gap = queue.getFirst();
        Label title = new Label(title(gap));
        title.getStyleClass().add("pw-next-title");
        title.setWrapText(true);
        Label status = new Label(gap.kind().status().displayName());
        status.getStyleClass().add("pw-dot-" + gap.kind().status().id());
        Label matters = new Label(gap.kind().whyItMatters());
        matters.setWrapText(true);
        Label here = TypePage.hint("Here: " + gap.why());
        here.setVisible(false);
        here.setManaged(false);
        boolean easy = view.easy().contains(gap);
        Button doIt = TypePage.button("Do it", () -> {
            if (easy) {
                edits.send(NEXT + key(gap), new GlueEdit.Fix(gap));
            } else {
                moves.goToType(gap.member().owner(), tabOf(gap.kind()));
            }
        });
        doIt.setTooltip(new Tooltip(easy ? "The engine writes this fix alone." : "This one needs you: opens "
                + TypePage.simple(gap.member().owner()) + "'s page on the tab that edits it."));
        Button skip = TypePage.button("Skip", () -> {
            skipped.remove(key(gap));
            skipped.add(key(gap));
            drawCard();
        });
        skip.setDisable(queue.size() == 1);
        Button why = TypePage.button("Why?", () -> {
            here.setVisible(!here.isVisible());
            here.setManaged(here.isVisible());
        });
        Label position = TypePage.hint("1 of " + queue.size());
        HBox buttons = new HBox(6, doIt, skip, why, position);
        buttons.setAlignment(Pos.CENTER_LEFT);
        HBox head = new HBox(8, status, title);
        head.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().setAll(head, matters, here, buttons);
        // Keyed by the gap: a refusal of one gap's Do it never shows under the next one's card.
        String refusal = refused.get(NEXT + key(gap));
        if (refusal != null) {
            Label no = new Label(refusal);
            no.setWrapText(true);
            no.getStyleClass().addAll("dialog-status", "dialog-status--error");
            card.getChildren().add(no);
        }
    }

    /** {@code Greeting::to(String) — Factory with no shape}; a type's gap names the type alone. */
    static String title(Gap gap) {
        return TypePage.shown(gap.member()) + " — " + gap.kind().displayName();
    }

    /** The tab of a type's page ({@link TypePage#of}) that edits a gap of {@code kind}: Gaps, Written as or Palette. */
    static int tabOf(GapKind kind) {
        return switch (kind) {
            case UNSHAPED_FACTORY, UNSHAPED_BUILDER, UNREADABLE_TYPE -> 1;
            case NOT_IN_PALETTE -> 3;
            case NO_REF, UNKNOWN -> 0;
        };
    }

    /** The tiles; a category's shows its types when clicked, values and windows are counts only. */
    private static Node tiles(List<PluginView.Shelf> shelves, Consumer<String> pick) {
        FlowPane pane = new FlowPane(8, 8);
        for (PluginView.Shelf shelf : shelves) {
            Label count = new Label(Integer.toString(shelf.count()));
            count.getStyleClass().add("pw-tile-count");
            VBox tile = new VBox(2, count, TypePage.hint(shelf.label()));
            tile.getStyleClass().add("pw-tile");
            tile.setPadding(new Insets(6, 10, 6, 10));
            if (!shelf.category().isEmpty()) {
                tile.getStyleClass().add("pw-tile-link");
                Tooltip.install(tile, new Tooltip("Show the types offered under " + shelf.label()));
                tile.setOnMouseClicked(e -> pick.accept(shelf.category()));
            }
            pane.getChildren().add(tile);
        }
        return pane;
    }

    /** The last edit's one line and <i>Full report</i>, which opens the whole report in a scrolled dialog. */
    private static Node lastEdit(List<String> said, List<String> report, Window owner) {
        Label line = TypePage.hint("Last edit: " + String.join(" · ", said));
        HBox.setHgrow(line, Priority.ALWAYS);
        Hyperlink full = new Hyperlink("Full report");
        full.setOnAction(e -> showReport(report, owner));
        full.setDisable(report.isEmpty());
        HBox row = new HBox(6, line, full);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static void showReport(List<String> report, Window owner) {
        TextArea text = new TextArea(String.join("\n", report));
        text.setEditable(false);
        text.setWrapText(false);
        text.setPrefSize(720, 420);
        Alert alert = new Alert(Alert.AlertType.NONE, "", ButtonType.CLOSE);
        alert.initOwner(owner);
        alert.setTitle("The last edit's report");
        alert.setHeaderText(null);
        alert.getDialogPane().setContent(text);
        alert.setResizable(true);
        ThemedWindows.apply(alert);
        alert.show();
    }
}
