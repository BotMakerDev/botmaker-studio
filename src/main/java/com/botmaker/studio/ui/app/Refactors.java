// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.edit.CanvasEdit;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.run.values.ValueRenames;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.java.index.nav.Refactor;
import com.botmaker.java.index.nav.Usages;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.project.ProjectFile;
import com.botmaker.core.project.managed.ManagedRenames;
import com.botmaker.java.index.BotIndex;
import com.botmaker.core.services.BotSources;
import com.botmaker.studio.services.CodeEditorService;
import javafx.scene.Node;
import javafx.stage.Window;
import org.eclipse.jdt.core.dom.SimpleName;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The canvas's side of {@link Refactor}: a rename asked for on a block, planned against the whole bot, written
 * as one ↶ step ({@code CodeEditor.applyRefactor}) or refused through {@link RefusalDialog} with whatever fix
 * the refactor could vouch for.
 *
 * <p>Every name a block lets the user retype that other code can refer to comes here — a field, an enum and
 * its constants. They each renamed the declaration alone until 2026-09-27, so a used one was refused by the
 * compile check at best, and the user was never told why.
 */
public final class Refactors {

    private Refactors() {}

    /**
     * Renames what {@code name} declares, in the open file, and every use of it in the bot.
     *
     * @param anchor the control the new name was typed into, for the refusal's owner window
     */
    public static void rename(CodeEditorService context, Node anchor, SimpleName name, String newName) {
        ProjectFile active = context.getState().getActiveFile();
        if (active == null || active.getPath() == null || name == null) return;
        BotIndex index = BotSources.index(context.getConfig(), context.getState());
        // A plugin's set member is renamed as its plugin would have it, past the lock on the plugin's file.
        Optional<Refactor.Outcome> managed = ManagedRenames.plan(index, active.getPath(), name.getStartPosition(),
                newName, PluginHost.managedValues(), PluginHost.grammar());
        if (managed.isPresent()) {
            switch (managed.get()) {
                case Refactor.Planned plan -> HostPluginValues.applyRename(plan)
                        .ifPresent(refused -> RefusalDialog.show(windowOf(anchor),
                                name.getIdentifier() + " wasn't renamed", new Refactor.Refused(refused, List.of(),
                                        List.of()), reveal(context), fix -> {}));
                case Refactor.Refused refused -> RefusalDialog.show(windowOf(anchor),
                        name.getIdentifier() + " wasn't renamed", refused, reveal(context),
                        fix -> HostPluginValues.applyRename(fix));
            }
            return;
        }
        Refactor.Outcome outcome = Refactor.rename(index, active.getPath(), name.getStartPosition(), newName);
        switch (outcome) {
            case Refactor.Planned plan -> {
                // Planned while the stored values still bind against the bot as it is; written once it landed.
                ValueRenames.Pending values = ValueRenames.plan(context.getConfig(), index, active.getPath(),
                        name.getStartPosition(), newName.strip());
                if (!(context.edit(name, id -> CanvasEdit.ApplyRefactor.of(id, plan)) instanceof EditResult.Refused)) {
                    values.apply().ifPresent(why -> RefusalDialog.show(windowOf(anchor),
                            "The values on this PC still spell " + name.getIdentifier(),
                            new Refactor.Refused(why, List.of(), List.of()), reveal(context), fix -> {}));
                }
            }
            case Refactor.Refused refused -> RefusalDialog.show(windowOf(anchor),
                    name.getIdentifier() + " wasn't renamed", refused, reveal(context),
                    fix -> context.edit(name, id -> CanvasEdit.ApplyRefactor.of(id, fix)));
        }
    }

    /** Lands on a use: opens its file and scrolls to its block, through the window's navigation. */
    public static Consumer<Usages.Usage> reveal(CodeEditorService context) {
        return use -> context.getEventBus().publish(
                new CoreApplicationEvents.RevealRequestedEvent(use.file(), use.start()));
    }

    private static Window windowOf(Node node) {
        return node == null || node.getScene() == null ? null : node.getScene().getWindow();
    }
}
