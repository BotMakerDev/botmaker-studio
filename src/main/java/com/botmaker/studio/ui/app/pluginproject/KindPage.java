// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.KindView;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The plugin window by kind of glue (plan {@code 2026-12-19-plugin-project.md} phase 7): tabs Overview, then one per
 * {@link KindView} (Types, Palette, Refs, Call facts, Values, Windows &amp; toolbar), each titled with its gap count,
 * its gaps first. The Overview ({@link OverviewPage}) is also the first entry of the window by type.
 */
final class KindPage {

    /** What a row asks of the window beside an edit: a type's page, or a step's line in the plugin's code. */
    interface Moves {
        void goToType(String type);

        /** A type's page on its tab {@code tab} ({@link TypePage#of}'s order). */
        default void goToType(String type, int tab) {
            goToType(type);
        }

        void showLine(GlueStep step);
    }

    /** The row key of <i>Fix the easy ones</i>, under which its refusal shows. */
    static final String EASY = "overview:easy";

    private KindPage() {
    }

    /**
     * The tabs by kind of {@code view}, the tab {@code tab} selected (0, the Overview, when out of range).
     *
     * @param overview the Overview tab's content, the window by type's first entry ({@link OverviewPage})
     */
    static TabPane of(PluginView view, Map<String, String> refused, TypePage.Edits edits, Window owner, Moves moves,
                      int tab, Node overview) {
        TypePage rows = TypePage.rows(refused, edits, owner);
        List<Tab> tabs = new ArrayList<>();
        tabs.add(new Tab("Overview", overview));
        for (KindView kind : view.byKind()) {
            tabs.add(tab(kind.kind().displayName() + (kind.gaps().isEmpty() ? "" : " (" + kind.gaps().size() + ")"),
                    kind(kind, rows, moves)));
        }
        TabPane pane = new TabPane(tabs.toArray(Tab[]::new));
        pane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        pane.getSelectionModel().select(tab >= 0 && tab < tabs.size() ? tab : 0);
        return pane;
    }

    /**
     * The Overview's lower part ({@link OverviewPage}): the counts by gap kind, <i>Fix the easy ones</i> (every gap the
     * engine fixes alone, one edit), the read-only steps with their line, and the dismissals that dismiss nothing.
     */
    static List<Node> details(PluginView view, TypePage rows, TypePage.Edits edits, Moves moves) {
        List<Node> out = new ArrayList<>();
        int open = view.counts().values().stream().mapToInt(Integer::intValue).sum();
        out.add(TypePage.section("Gaps"));
        if (!view.failure().isEmpty()) {
            // A plugin that does not build has no counts: nothing to say of its gaps, nothing to edit.
            out.add(TypePage.hint("Doesn't build: " + view.failure() + ". Fix it in the code, then look again."));
            return out;
        }
        if (open == 0) {
            out.add(TypePage.hint(view.noLibrary().isEmpty() ? "No gap: the plugin covers its library."
                    : "No library to compare: " + view.noLibrary()));
        }
        view.counts().entrySet().stream().filter(e -> e.getValue() > 0).sorted(Map.Entry.comparingByKey())
                .forEach(e -> out.add(TypePage.hint(e.getKey().displayName() + ": " + e.getValue())));
        List<Gap> easy = view.easy();
        if (open > 0) {
            Button fix = TypePage.button("Fix the easy ones (" + easy.size() + ")",
                    () -> edits.send(EASY, easy.stream().<GlueEdit>map(GlueEdit.Fix::new).toList()));
            fix.setDisable(easy.isEmpty());
            out.add(rows.row(EASY, easy.isEmpty() ? "None the engine can write alone: each needs you."
                    : easy.size() + " of " + open + " the engine writes alone; the rest need you.", fix));
        }
        if (!view.readOnly().isEmpty()) {
            out.add(TypePage.section("Read-only (values, windows, toolbar)"));
            for (GlueStep step : view.readOnly()) {
                out.add(rows.row("line:" + step.file() + ":" + step.line(),
                        step.kind().displayName() + " · " + text(step),
                        TypePage.button("Show line", () -> moves.showLine(step))));
            }
        }
        if (!view.stale().isEmpty()) {
            out.add(TypePage.section("Dismissals that dismiss nothing"));
            for (CheckFile.Finding finding : view.stale()) {
                out.add(TypePage.hint("check.txt line " + finding.line().number() + ": " + finding.why()));
            }
        }
        return out;
    }

    /** One kind's tab: its gaps, then its steps, each with its type's page (an editable kind) and its line. */
    private static List<Node> kind(KindView kind, TypePage rows, Moves moves) {
        List<Node> out = new ArrayList<>(rows.gaps(kind.gaps()));
        if (!kind.gaps().isEmpty() && !kind.steps().isEmpty()) out.add(TypePage.section("Written"));
        if (kind.gaps().isEmpty() && kind.steps().isEmpty()) out.add(TypePage.hint("Nothing of this kind yet."));
        for (GlueStep step : kind.steps()) {
            List<Button> buttons = new ArrayList<>();
            if (kind.kind().editable() && !step.type().isEmpty()) {
                buttons.add(TypePage.button("Open type", () -> moves.goToType(step.type())));
            }
            buttons.add(TypePage.button("Show line", () -> moves.showLine(step)));
            out.add(rows.row("line:" + step.file() + ":" + step.line(),
                    (step.type().isEmpty() ? "" : TypePage.simple(step.type()) + " · ") + text(step),
                    buttons.toArray(Button[]::new)));
        }
        return out;
    }

    /** {@code writtenAs(Greeting::to(String))  —  Types.java:12}: a step as its members, else its words. */
    static String text(GlueStep step) {
        String inside = step.members().isEmpty() ? String.join(", ", step.words())
                : step.members().stream().map(TypePage::shown).collect(Collectors.joining(", "));
        String file = step.file().substring(step.file().lastIndexOf('/') + 1);
        return step.step() + (inside.isEmpty() ? "" : "(" + inside + ")") + "  —  " + file + ":" + step.line();
    }

    private static Tab tab(String title, List<Node> rows) {
        return new Tab(title, scrolled(rows));
    }

    private static ScrollPane scrolled(List<Node> rows) {
        VBox box = new VBox(6);
        box.setPadding(new Insets(10));
        box.getChildren().setAll(rows);
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return scroll;
    }
}
