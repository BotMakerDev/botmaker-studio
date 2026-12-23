// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What Studio's packages may use (the user's rule, 2026-12-23), read from the compiled classes. */
class ArchitectureTest {

    private static final String ROOT = "com.botmaker.studio.";

    /** The logic of Studio: {@code ui} uses these packages, never the other way round. */
    private static final Set<String> LOGIC =
            Set.of("assist", "core", "events", "parser", "plugin", "project", "services");

    /**
     * The uses of {@code ui} that were there when the rule came. The list only gets shorter: take a line out once its
     * use is gone, and don't add one.
     */
    private static final Set<String> USES_OF_2026_12_23 = Set.of(
            "assist.OnScreen -> ui.render.theme.ThemedWindows",
            "assist.UiTools -> ui.Choosers",
            "assist.UiTools -> ui.app.KeepRunDialog",
            "core.AbstractCodeBlock -> ui.dnd.BlockDragAndDropManager",
            "core.AbstractCodeBlock -> ui.dnd.BlockEvent",
            "core.AbstractCodeBlock -> ui.render.components.BlockUIComponents",
            "core.AbstractCodeBlock -> ui.render.layout.BlockLayout",
            "core.AbstractCodeBlock -> ui.render.layout.ComponentLayoutBuilder",
            "core.AbstractCodeBlock -> ui.render.layout.StackLayoutBuilder",
            "core.AbstractCodeBlock -> ui.render.menu.ExpressionMenu",
            "core.AbstractExpressionBlock -> ui.render.components.BlockUIComponents",
            "core.AbstractExpressionBlock -> ui.render.components.SelectorComponents",
            "core.AbstractExpressionBlock -> ui.render.layout.SentenceLayoutBuilder",
            "core.AbstractExpressionBlock -> ui.render.menu.ExpressionMenu",
            "core.AbstractExpressionBlock -> ui.render.menu.TypePicker",
            "core.AbstractStatementBlock -> ui.render.components.BlockUIComponents",
            "core.AbstractStatementBlock -> ui.render.components.LayoutComponents",
            "core.AbstractStatementBlock -> ui.render.components.PlaceholderComponents",
            "core.AbstractStatementBlock -> ui.render.menu.ExpressionMenu",
            "core.BodyBlock -> ui.app.vars.DeclareVariableDialog",
            "core.BodyBlock -> ui.app.vars.DefineEnumDialog",
            "core.BodyBlock -> ui.app.vars.EditVariableDialog",
            "core.BodyBlock -> ui.app.vars.NamingPreference",
            "core.BodyBlock -> ui.dnd.BlockDragAndDropManager",
            "core.BodyBlock -> ui.dnd.InsertGlide",
            "core.BodyBlock -> ui.render.menu.StatementMenu",
            "core.render.GutterDecorator -> ui.render.theme.BlockTheme",
            "core.render.GutterDecorator -> ui.render.theme.Spacing",
            "core.render.InteractionDecorator -> ui.app.MigrationMenu",
            "core.render.InteractionDecorator -> ui.app.trial.TrialMenu",
            "core.render.InteractionDecorator -> ui.render.menu.MenuTracker",
            "events.CoreApplicationEvents -> ui.dnd.DropInfo",
            "events.CoreApplicationEvents -> ui.dnd.ExpressionDropInfo",
            "events.CoreApplicationEvents -> ui.dnd.MoveBlockInfo",
            "parser.BlockConverter -> ui.dnd.BlockDragAndDropManager",
            "plugin.FxUi -> ui.Choosers",
            "plugin.FxUi -> ui.render.theme.ThemedWindows",
            "project.BotProject -> ui.app.reports.RunEndReports",
            "project.BotProject -> ui.app.run.RunOverlay",
            "project.BotProject -> ui.dnd.BlockDragAndDropManager",
            "project.StudioContext -> ui.dnd.BlockDragAndDropManager",
            "services.CodeEditorService -> ui.dnd.BlockDragAndDropManager",
            "services.CodeEditorService -> ui.dnd.DropInfo",
            "services.CodeEditorService -> ui.dnd.ExpressionDropInfo",
            "services.CodeEditorService -> ui.dnd.MoveBlockInfo",
            "services.CoreRuns -> ui.FxThread",
            "services.DebugOnBus -> ui.FxThread",
            "services.capture.ScreenOverlay -> ui.render.theme.ThemedWindows");

    @Test
    void logicDoesNotUseTheUi() {
        Set<String> uses = new TreeSet<>();
        for (JavaClass user : new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("com.botmaker.studio")) {
            if (!LOGIC.contains(topPackage(user))) continue;
            for (Dependency dependency : user.getDirectDependenciesFromSelf()) {
                JavaClass used = dependency.getTargetClass().getBaseComponentType();
                if ("ui".equals(topPackage(used))) uses.add(fileOf(user) + " -> " + fileOf(used));
            }
        }

        Set<String> added = new TreeSet<>(uses);
        added.removeAll(USES_OF_2026_12_23);
        assertEquals(Set.of(), added, "logic that uses the interface: pass it in, or send an event the ui listens to");

        Set<String> gone = new TreeSet<>(USES_OF_2026_12_23);
        gone.removeAll(uses);
        assertEquals(Set.of(), gone, "no longer used: take them out of the list");
    }

    /** {@code services} for a class of {@code com.botmaker.studio.services} or below; empty for any other. */
    private static String topPackage(JavaClass type) {
        String name = type.getPackageName() + ".";
        return name.startsWith(ROOT) && name.length() > ROOT.length()
                ? name.substring(ROOT.length(), name.indexOf('.', ROOT.length())) : "";
    }

    /** {@code services.CoreRuns} for that class and every class nested in it. */
    private static String fileOf(JavaClass type) {
        String name = type.getName().substring(ROOT.length());
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }
}
