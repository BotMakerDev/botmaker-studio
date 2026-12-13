// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.plugin;

import com.botmaker.java.types.ResolvedType;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.studio.core.ValueSlot;
import com.botmaker.studio.parser.EditorFixture;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.stage.Stage;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A canvas slot gives a plugin's editor its expression and takes the edited one back (plan phase 3). */
class HostSlotExprTest extends FxHeadlessTest {

    private static final String SOURCE = """
            package com.mybot;
            public class Subject {
                public static void run() {
                    int a = Math.max(3, 4);
                }
            }
            """;

    @Override
    public void start(Stage stage) {
        // No scene: an edit's announcement only needs Platform.runLater to have somewhere to run.
    }

    private static HostSlotContext slot(EditorFixture fixture) {
        MethodInvocation[] found = new MethodInvocation[1];
        fixture.state.getCompilationUnit().orElseThrow().accept(new ASTVisitor() {
            @Override
            public boolean visit(MethodInvocation node) {
                found[0] = node;
                return true;
            }
        });
        Expression argument = (Expression) found[0].arguments().get(1);
        return new HostSlotContext(fixture.context(), ValueSlot.at(() -> argument),
                ResolvedType.of(found[0].resolveMethodBinding().getParameterTypes()[1]),
                found[0].resolveMethodBinding(), 1, null);
    }

    @Test
    void theSlotsExpressionReadsItsValue() {
        assertEquals(4, slot(new EditorFixture(SOURCE)).expression(Integer.class).value());
    }

    @Test
    void anEditedExpressionLandsInTheFile() {
        EditorFixture fixture = new EditorFixture(SOURCE);

        assertEquals(Optional.empty(), slot(fixture).set(Expr.of(7)));

        assertTrue(fixture.state.getCurrentCode().contains("Math.max(3, 7)"), fixture.state.getCurrentCode());
    }
}
