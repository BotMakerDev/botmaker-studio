// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.events;

import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.events.ApplicationEvent;
import com.botmaker.studio.core.AbstractCodeBlock;
import com.botmaker.studio.core.CodeBlock;
import com.botmaker.core.project.UserLibrary;
import com.botmaker.core.run.trial.TrialAsk;
import com.botmaker.java.edit.palette.BlockType;
import com.botmaker.studio.ui.dnd.DropInfo;
import com.botmaker.studio.ui.dnd.ExpressionDropInfo;
import com.botmaker.studio.ui.dnd.MoveBlockInfo;
import org.eclipse.lsp4j.Diagnostic;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public class CoreApplicationEvents {

    // --- Editing / UI ---

    /**
     * The <em>active</em> file's text changed, the one the canvas is showing: a notice for the window's listeners,
     * published once the state holds {@code newCode}. The overlay re-probes on it and Edit Variable opens after a
     * declaration's insert on it; it drives no redraw and no history: since 2026-11-05 (plan phase 6e) the canvas is
     * redrawn from the core's {@code MethodsChanged} and history is the core's, which also took the label and the other
     * files an edit wrote that this event carried until then.
     */
    public record CodeUpdatedEvent(String newCode, String previousCode) implements ApplicationEvent {
    }

    /**
     * A plugin of this Studio wrote the bot's values, through the core (plan phase 10c): what reads them again, the
     * toolbar's labels, does. The core recorded the step; the files are on disk and in the mirror.
     */
    public record PluginWroteEvent() implements ApplicationEvent {
    }

    /**
     * Asks the window to open {@code file} and land on the block at {@code offset} — what a use listed in a
     * refusal ({@code RefusalDialog}) does when clicked, from a block that has no handle on the navigation.
     */
    public record RevealRequestedEvent(java.nio.file.Path file, int offset) implements ApplicationEvent {}

    public record DiagnosticsUpdatedEvent(List<Diagnostic> diagnostics) implements ApplicationEvent {
        public DiagnosticsUpdatedEvent {
            diagnostics = diagnostics != null ? List.copyOf(diagnostics) : List.of();
        }
    }

    /** Published when a palette block is dropped onto a body/class drop zone (add a new block). */
    public record BlockDropRequestedEvent(DropInfo info) implements ApplicationEvent {}
    /** Published when an existing block is dropped onto a drop zone (reorder/move). */
    public record BlockMoveRequestedEvent(MoveBlockInfo info) implements ApplicationEvent {}
    /** Published when a block is dropped onto an expression slot (fill the slot, not the body). */
    public record ExpressionDropRequestedEvent(ExpressionDropInfo info) implements ApplicationEvent {}

    public record UIRefreshRequestedEvent(String code) implements ApplicationEvent {}
    public record BlockHighlightEvent(CodeBlock block) implements ApplicationEvent {}
    /** The block a debug or Follow session is on: the canvas brings it into view, gently. */
    public record ExecutionFollowedEvent(CodeBlock block) implements ApplicationEvent {}
    /** Asks the editor to show another source file, as a click in the explorer would. */
    public record FileOpenRequestedEvent(java.nio.file.Path path) implements ApplicationEvent {}
    public record UIBlocksUpdatedEvent(AbstractCodeBlock rootBlock) implements ApplicationEvent {}
    public record BlockAddedEvent(BlockType blockType) implements ApplicationEvent {}

    /** Whether ↶/↷ are available, and what each would take back — the menu items say so by name. */
    public record HistoryStateChangedEvent(boolean canUndo, boolean canRedo,
                                           String undoLabel, String redoLabel) implements ApplicationEvent {}

    /** Published after the project's user libraries have been changed and the classpath re-resolved. */
    public record LibrariesChangedEvent(List<UserLibrary> libraries) implements ApplicationEvent {
        public LibrariesChangedEvent {
            libraries = libraries != null ? List.copyOf(libraries) : List.of();
        }
    }

    // ActivitiesChangedEvent stood here and is deleted (2026-09-11). It announced that Studio had rewritten
    // activities.json — which Studio no longer writes, reads or holds a parse of, the file being the SDK
    // plugin's. There is deliberately no plugin-data-changed event to replace it: the host cannot know what
    // a plugin has written, and inventing an event a plugin has to remember to fire would put the editor
    // back in the business of tracking one plugin's file. Every window over that data asks for its rows when
    // it opens.

    /**
     * Published after the project's {@link com.botmaker.core.project.StudioProjectSettings} change
     * (e.g. capture targets added/removed or the default target switched).
     */
    public record SettingsChangedEvent(com.botmaker.core.project.StudioProjectSettings settings)
            implements ApplicationEvent {}

    // ResourcesChangedEvent was published after a picture was added, renamed or deleted, "so open template
    // pickers can refresh". It was deleted on 2026-08-31: it had four publishers and never a subscriber, and
    // no picker needed one — each re-reads the library when it opens its gallery.

    // OpenResourceManagerEvent went the same way on 2026-09-05, and for a reason one line stronger: it had
    // lost its only *subscriber* on 2026-09-01 (the manager is the SDK plugin's 🖼 Manage Pictures now) and
    // it never had a publisher afterwards either. It was kept "for a publisher that has not been repointed
    // yet"; four days later there was none, and an event nothing raises and nothing answers is a promise the
    // host cannot keep — it fires, nothing happens, and nothing says so.

    /**
     * Request to close and re-open the current project from disk — used after a VCS rollback rewrites the
     * working tree, since the in-memory ASTs are now stale and would otherwise be written back over the
     * restored files on the next save. Handled by {@code BotMakerStudio}, which re-runs its open path.
     *
     * <p>{@code filesOnly} is a branch switch that changed files (2026-10-25): the editor stays in view, dimmed,
     * under a small box rather than the whole loading page.
     */
    public record ProjectReloadRequestedEvent(Optional<BranchSwitch> filesOnly) implements ApplicationEvent {

        /** A reload for anything but a branch switch: the loading page. */
        public ProjectReloadRequestedEvent() {
            this(Optional.empty());
        }
    }

    /** A switch to {@code branch} that changed {@code changedFiles} files. */
    public record BranchSwitch(String branch, int changedFiles) {}

    /**
     * Request to close the current project and open the new one at {@code projectDir} in its place, as New
     * Project does — raised by the assistant's {@code create_project}. Handled by {@code BotMakerStudio}.
     */
    public record OpenProjectRequestedEvent(java.nio.file.Path projectDir) implements ApplicationEvent {}

    /**
     * A source file of the bot was created, renamed or deleted ({@code ClassFiles}), from the explorer or the
     * assistant. The explorer re-reads its tree.
     */
    public record ProjectFilesChangedEvent() implements ApplicationEvent {}

    // --- Status / output ---

    public record StatusMessageEvent(String message) implements ApplicationEvent {}
    public record OutputAppendedEvent(String text) implements ApplicationEvent {}
    public record OutputClearedEvent() implements ApplicationEvent {}

    /**
     * One telemetry frame from the running bot, as bytes Studio does not read (a match, a click: the runtime's
     * vocabulary), relayed to plugins through {@code Runs.onTelemetry}. Was {@code ViewFeedbackEvent}, holding
     * the decoded event, until 2026-09-29 ({@code docs/refactor/40-run-trace.md}). Published off the FX thread.
     *
     * @param runId the run it came from, as {@code CoreEvent.RunFrame#runId}
     * @param lone  the project's one run: only such a frame reaches {@code Runs.onTelemetry}; another is one of several
     *              runs started at once (2026-12-15)
     */
    public record TelemetryFrameEvent(String runId, boolean lone, byte[] frame) implements ApplicationEvent {}

    /**
     * One line of the running bot's trace, read off its telemetry channel: the Run tab's Trace shows it and
     * {@code Runs.onTrace} relays it. Published off the FX thread.
     */
    public record TraceLineEvent(com.botmaker.plugin.api.TraceLine line) implements ApplicationEvent {}

    /**
     * Published when the running bot asks its user a question over its telemetry socket ({@code Ask.choice(…)}),
     * off the FX thread, with the plugin's card when it carries one (2026-11-29). It is answered in place, in the
     * editor's bar, the bot's run page on Home or a plugin's status view, never a modal dialog; a kind this Studio does not know
     * (a bot built against a newer SDK) is asked as plain text rather than not at all.
     */
    public record InputRequestedEvent(CoreEvent.InputAsked ask) implements ApplicationEvent {}

    /**
     * Ask {@code id} was answered, here or by another client (the Remote Pilot's phone), so every surface drops it
     * (2026-11-29). Published off the FX thread.
     */
    public record InputClosedEvent(long id) implements ApplicationEvent {}

    /**
     * How the core's own run goes, as one of its plugins told it (2026-11-29): the editor's bar, the status bar's chip
     * and the bot's run page show it before the registry is read again. Published off the FX thread.
     */
    public record RunStatusEvent(CoreEvent.RunStatus status) implements ApplicationEvent {}
    /**
     * Published by the UI with the user's answer to the question {@code id}, sent back on the run's telemetry
     * socket; {@code value} is null when they cancelled.
     */
    public record InputAnsweredEvent(long id, String value) implements ApplicationEvent {}

    // --- Execution lifecycle ---

    public record CompilationRequestedEvent() implements ApplicationEvent {}
    /** ▶ Run the bot, its row dealt with {@code pins} (empty: the dealer's pick, as the toolbar asks it). */
    public record ExecutionRequestedEvent(List<String> pins) implements ApplicationEvent {

        public ExecutionRequestedEvent {
            pins = pins == null ? List.of() : List.copyOf(pins);
        }

        public ExecutionRequestedEvent() {
            this(List.of());
        }
    }
    /**
     * Run a plugin's declared run {@code title} instead of the bot's {@code main} (2026-11-03): {@code mainClass}
     * is the JVM's main, the bot's value holders its arguments, and {@code arguments} what {@code RunEntry.arguments}
     * checked ({@code ""}: none, as a button starts it), its row dealt with {@code pins} (empty: the dealer's pick). A
     * run like ▶ Run's in every other way.
     */
    public record EntryRunRequestedEvent(String title, String mainClass, String arguments, List<String> pins)
            implements ApplicationEvent {

        public EntryRunRequestedEvent {
            arguments = arguments == null ? "" : arguments;
            pins = pins == null ? List.of() : List.copyOf(pins);
        }

        /** A start with no arguments: a toolbar button's, a plugin window's. */
        public EntryRunRequestedEvent(String title, String mainClass) {
            this(title, mainClass, "", List.of());
        }
    }
    public record StopRunRequestedEvent() implements ApplicationEvent {}

    /** ● Record pressed (2026-12-15): record the run that goes, else the next one, as a video; or stop and save it. */
    public record RecordRequestedEvent(boolean on, CoreEvent.Recording.Look look) implements ApplicationEvent {}

    /** The core's recording of a run turned, or saved a video ({@code recording.file()}) or failed to. */
    public record RecordingEvent(CoreEvent.Recording recording) implements ApplicationEvent {}
    public record ProgramStartedEvent() implements ApplicationEvent {}
    public record ProgramStoppedEvent() implements ApplicationEvent {}
    /**
     * The bot's own process ended after a run (▶ Run, never a try or a debug session), published off the FX thread
     * after {@link ProgramStoppedEvent}: its run folder is written, and its problems can be reported
     * ({@code ui/app/reports/RunEndReports}). {@code run} is its folder, read before the next run could start; null
     * when it kept no log.
     */
    public record BotRunEndedEvent(Path run) implements ApplicationEvent {}

    /**
     * ▶ Try {@code statement} on its own (2026-10-06): from the canvas's right-click or an overlay row's ⋮. The
     * owner is the window its dialog opens over. {@code ui/app/trial/Trials} plans it and asks for its locals.
     */
    public record TryRequestedEvent(org.eclipse.jdt.core.dom.Statement statement, javafx.stage.Window owner)
            implements ApplicationEvent {}

    /**
     * ▶ Run this activity: the no-argument static {@code className.method()}, through the trial entry. The package
     * is given apart, since a nested class's qualified name does not say where its package ends.
     */
    public record MethodRunRequestedEvent(String packageName, String className, String method, boolean valued,
                                          javafx.stage.Window owner) implements ApplicationEvent {}

    /** A try, asked: the core plans it, writes its caller beside the bot and runs it as a run (plan phase 10c). */
    public record TrialRunRequestedEvent(TrialAsk trial, String label) implements ApplicationEvent {}

    // --- User history requests ---

    public record UndoRequestedEvent() implements ApplicationEvent {}
    public record RedoRequestedEvent() implements ApplicationEvent {}
    public record CopyRequestedEvent() implements ApplicationEvent {}
    public record PasteRequestedEvent() implements ApplicationEvent {}

    /** A block's right-click Go to Definition: the highlighted block names what to go to. */
    public record GoToDefinitionRequestedEvent() implements ApplicationEvent {}

    /** Project ▸ Migrate…, the canvas's banner, the Review row, an upgrade's Migrate first: open Migrate. */
    public record MigrateRequestedEvent() implements ApplicationEvent {}

    /** The assistant's {@code migration} tool wrote the bot: the Review list and the canvas's banner read it again. */
    public record MigratedEvent() implements ApplicationEvent {}

    /** A managed value's right-click Migrate type…: open the migration window on its type's values. */
    public record MigrateTypeRequestedEvent(Class<?> from) implements ApplicationEvent {}

    /** A retired value's right-click Switch uses: point the bot's uses of {@code name} at its migrated copy. */
    public record SwitchUsesRequestedEvent(Class<?> from, String name) implements ApplicationEvent {}

    // --- Breakpoints ---

    public record BreakpointToggledEvent(CodeBlock block, boolean enabled) implements ApplicationEvent {}

    // --- Debug control requests (user-initiated). Subscribe to the family to receive all. ---

    public sealed interface DebugControlRequest extends ApplicationEvent
            permits DebugStartRequestedEvent, FollowStartRequestedEvent, DebugStepOverRequestedEvent,
                    DebugContinueRequestedEvent, DebugStopRequestedEvent {}

    public record DebugStartRequestedEvent() implements DebugControlRequest {}
    /**
     * Request to launch in "follow" (trace) mode: attach like debug but auto-resume past every executed
     * block, highlighting each live and never pausing at breakpoints. Handled by {@code DebuggingService}.
     */
    public record FollowStartRequestedEvent() implements DebugControlRequest {}
    public record DebugStepOverRequestedEvent() implements DebugControlRequest {}
    public record DebugContinueRequestedEvent() implements DebugControlRequest {}
    public record DebugStopRequestedEvent() implements DebugControlRequest {}

    // --- Debug session lifecycle (engine-initiated). Subscribe to the family to receive all. ---

    public sealed interface DebugSessionEvent extends ApplicationEvent
            permits DebugSessionStartedEvent, DebugSessionResumedEvent,
                    DebugSessionFinishedEvent, DebugSessionPausedEvent {}

    public record DebugSessionStartedEvent() implements DebugSessionEvent {}
    public record DebugSessionResumedEvent() implements DebugSessionEvent {}
    public record DebugSessionFinishedEvent() implements DebugSessionEvent {}
    public record DebugSessionPausedEvent(int lineNumber, CodeBlock block) implements DebugSessionEvent {}

    /**
     * The paused thread's frames and variables, read while the VM was suspended — published just before the
     * {@link DebugSessionPausedEvent} of the same pause. Not in the session family: a subscriber to that family
     * switches over it, and this is data for the Debug tab, not a state change.
     */
    public record DebugSnapshotEvent(com.botmaker.core.run.debug.DebugSnapshot snapshot)
            implements ApplicationEvent {}
}
