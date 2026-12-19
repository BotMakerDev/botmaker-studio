// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.EditStage;
import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.project.PluginModules;
import com.botmaker.core.config.AppVersion;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.event.CoreEvent;
import com.botmaker.core.project.ProjectKind;
import com.botmaker.core.project.ProjectManager;
import com.botmaker.core.project.ProjectPreferences;
import com.botmaker.core.server.CoreClient;
import com.botmaker.core.server.CoreLauncher;
import com.botmaker.core.server.CoreLink;
import com.botmaker.studio.services.CoreEdits;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * A plugin project's window (plan {@code 2026-12-19-plugin-project.md} phases 5 to 7): what the core reads of the
 * plugin, told again after each read, by type (an Overview entry, then each type's page, {@link TypePage}) or by kind
 * of glue ({@link KindPage}). Every action is sent as {@code Request.PluginEdit} and waits for the view the core tells
 * after it.
 *
 * <p>It holds a channel of its own to the core, which looks at the plugin ({@code Request.PluginLook}) and ends with
 * the window; the plugin stays open in the core until {@code close_project}.
 */
public final class PluginWindow {

    /** The open windows, by repository: opening one again brings it to the front. FX thread only. */
    private static final Map<Path, PluginWindow> OPEN = new ConcurrentHashMap<>();
    /** The type list's first entry, the Overview; no type has an empty name. */
    static final PluginView.TypeView OVERVIEW = new PluginView.TypeView("", null, null, null, null, null, null);

    private final Path repository;
    private final Stage stage = new Stage();
    private final Label state = new Label("Reading the plugin…");
    private final Label counts = new Label();
    private final ListView<PluginView.TypeView> types = new ListView<>();
    private final BorderPane page = new BorderPane();
    private final BorderPane body = new BorderPane();
    private final SplitPane split = new SplitPane();
    private final ToggleButton byType = new ToggleButton("By type");
    private final ToggleButton byKind = new ToggleButton("By kind");
    /** The refusals of the last edit, by the row that sent it; cleared by the next send. FX thread. */
    private final Map<String, String> refused = new HashMap<>();
    /** The last view told; null before the first. FX thread. */
    private PluginView view;
    /** The gaps the Overview's Skip sent to the queue's end, for this window only. FX thread. */
    private final List<String> skipped = new ArrayList<>();
    /** The last edit's one line and whole report, as its view told them; empty before an edit. FX thread. */
    private List<String> said = List.of();
    private List<String> report = List.of();
    /** The type picked, kept across redraws and the switch by kind and back; null for the Overview. FX thread. */
    private String pickedType;
    /** The tab the user is on in a type's page, and in the window by kind, kept across redraws. FX thread. */
    private int typeTab;
    private int kindTab;
    /** The type list being refilled by {@link #redraw}, whose selection events show no page. FX thread. */
    private boolean filling;
    /**
     * The edit sent and not yet done: done once the core both accepted it and told its view, whichever comes first;
     * null with none. The pages stay live meanwhile: what they send waits in {@link #queued}. FX thread.
     */
    private Flight flight;
    /** The edits sent while one goes, in order: the next goes when the one before is done, at its view's version. FX. */
    private final Deque<Queued> queued = new ArrayDeque<>();
    /** Where the edit in flight is, as the core last told it. FX thread. */
    private EditStage stageNow = EditStage.UNKNOWN;
    /** The line of an edit refused before its view came, which that view keeps; null with none. FX thread. */
    private String failed;
    /** Sends an edit to the core instead of this window's tie: a test's; null for the tie. */
    private EditSender sender;
    /** The version of the last view told; an edit names it, so one begun on an older read is refused. */
    private volatile long version;
    private volatile CoreLink link;
    private volatile boolean closed;
    private final Button tryIn = new Button("Try in a bot…");
    private final Button leave = new Button("Leave the try");
    private final Label tried = new Label();
    /** The folder of the bot the plugin is tried in, as the last view told; empty with none. FX thread. */
    private String trying = "";
    /** Opens a bot a try moved onto the local build, beside this window. */
    private Consumer<Path> openBot = bot -> { };
    private final Button versionsButton = new Button("Versions…");
    private final Button assistantButton = new Button("Assistant…");
    /** The plugin's Versions window and Assistant (phase 9), made on first use; null before. FX thread. */
    private PluginVersions versions;
    private PluginAssistant assistant;
    /**
     * The showcase bot the <i>Looks like</i> tab draws against (phase 8), opened once the core told its folder; null
     * before. What the tab says meanwhile, and whether it was asked for and is opening. FX thread.
     */
    private ShowcaseBot showcase;
    private String showcaseState = "Making the showcase bot: the plugin's local build, installed and bound…";
    private boolean showcaseAsked;
    private boolean showcaseOpening;
    /** The filter bar above the list and the tabs by kind, whose filter {@link #redraw} applies. */
    private final FilterBar bar;
    /** The types the accepted edits were about this session, the latest first: the sort <i>Last edited</i>. FX. */
    private final List<String> edited = new ArrayList<>();
    /** The types of the edit sent and not yet answered; empty with none. FX thread. */
    private List<String> sentTypes = List.of();

    /** Sends one edit of the plugin's glue on the version {@code seen}; the core's answer. Off the FX thread. */
    interface EditSender {
        EditResult edit(List<GlueEdit> edits, long seen) throws IOException;
    }

    /** An edit sent while another went: the row that sent it and its edits. */
    private record Queued(String row, List<GlueEdit> edits) {
    }

    /**
     * The edit in flight: the version it was sent on, and which of its two ends (the core's accept, its view) came. Its
     * view is an edit's (said something) and newer than {@code seen}: a look's or a late one of an edit before is not.
     */
    private static final class Flight {
        final long seen;
        boolean accepted;
        boolean viewed;

        Flight(long seen) {
            this.seen = seen;
        }
    }

    /** Where a plugin window keeps its filter: Studio's settings of this computer, or nowhere (a test's). */
    interface FilterStore {
        PluginFilter load();

        void save(PluginFilter filter);

        /** Kept for the window's life only. */
        FilterStore NONE = new FilterStore() {
            @Override
            public PluginFilter load() {
                return PluginFilter.DEFAULT;
            }

            @Override
            public void save(PluginFilter filter) {
            }
        };

        /** Kept in Studio's settings of this computer, by the plugin repository's folder. */
        static FilterStore of(Path repository) {
            return new FilterStore() {
                @Override
                public PluginFilter load() {
                    return PluginFilter.of(ProjectPreferences.pluginFilter(repository));
                }

                @Override
                public void save(PluginFilter filter) {
                    ProjectPreferences.savePluginFilter(repository,
                            filter.isDefault() ? Map.of() : filter.fields());
                }
            };
        }
    }

    private PluginWindow(Path repository, FilterStore store) {
        this.repository = repository;
        this.bar = new FilterBar(store.load(), filter -> {
            store.save(filter);
            redraw();
        });
    }

    /** The window of the plugin repository {@code repository}, opened or brought to the front. On the FX thread. */
    public static void show(Path repository) {
        show(repository, bot -> { });
    }

    /**
     * {@link #show(Path)}, where {@code openBot} opens the bot a try moved onto the plugin's local build (phase 8), beside
     * this window. On the FX thread.
     */
    public static void show(Path repository, Consumer<Path> openBot) {
        Path given = repository.toAbsolutePath().normalize();
        // The core tells its views by the repository, given its -plugin module too.
        Path at = ProjectKind.pluginRepository(given).orElse(given);
        PluginWindow open = OPEN.get(at);
        if (open != null) {
            open.stage.toFront();
            return;
        }
        PluginWindow window = detached(at, FilterStore.of(at));
        window.openBot = openBot;
        window.stage.show();
        OPEN.put(at, window);
        window.look();
    }

    /** A window built and tied to nothing, keeping its filter nowhere: a test's, which draws views itself. FX thread. */
    static PluginWindow detached(Path repository) {
        return detached(repository, FilterStore.NONE);
    }

    /** A window built and tied to nothing, its filter kept in {@code store}: {@link #show}'s. FX thread. */
    static PluginWindow detached(Path repository, FilterStore store) {
        PluginWindow window = new PluginWindow(repository, store);
        window.build();
        return window;
    }

    private void build() {
        Label name = new Label(repository.getFileName() + "");
        name.getStyleClass().add("runner-title");
        Label where = new Label(repository.toString());
        where.getStyleClass().add("dialog-hint");
        state.setWrapText(true);
        state.getStyleClass().add("dialog-status");
        counts.getStyleClass().add("dialog-hint");
        counts.setWrapText(true);
        ToggleGroup mode = new ToggleGroup();
        byType.setToggleGroup(mode);
        byKind.setToggleGroup(mode);
        byType.setSelected(true);
        // A toggle group lets the selected button be pressed off: one of the two stays on.
        mode.selectedToggleProperty().addListener((o, was, now) -> {
            if (now == null) {
                mode.selectToggle(was);
            } else {
                redraw();
            }
        });
        tryIn.setOnAction(e -> pickBot());
        tryIn.setTooltip(new Tooltip("Load this plugin's local build in one of your bots, in dev mode: installed again"
                + " and reloaded there after each edit."));
        leave.setOnAction(e -> sendTry(Optional.empty()));
        leave.setTooltip(new Tooltip("Put back the bot's pin of the plugin and its dev mode as they were."));
        tried.getStyleClass().add("dialog-hint");
        showTry();
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        versionsButton.setOnAction(e -> showVersions());
        versionsButton.setTooltip(new Tooltip("Save, compare and restore versions of the plugin, and publish it."));
        assistantButton.setOnAction(e -> showAssistant());
        assistantButton.setTooltip(new Tooltip("An AI tool in the plugin's folder, with BotMaker's plugin_engine."));
        HBox switcher = new HBox(6, new HBox(0, byType, byKind), versionsButton, assistantButton, gap, tried, tryIn,
                leave);
        switcher.setAlignment(Pos.CENTER_LEFT);
        VBox head = new VBox(4, name, where, state, counts, switcher);
        head.setPadding(new Insets(12, 12, 8, 12));

        types.setCellFactory(list -> new TypeCell());
        types.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            // Refilling the list clears its selection first: that null is no pick; redraw shows the page itself.
            if (now == null || filling) return;
            pickedType = now == OVERVIEW ? null : now.name();
            showType(now);
        });
        types.setPrefWidth(280);
        page.setPadding(new Insets(8, 12, 12, 12));
        split.getItems().setAll(types, page);
        split.setDividerPositions(0.32);
        body.setCenter(split);
        Node filters = bar.node();
        BorderPane.setMargin(filters, new Insets(0, 12, 8, 12));
        body.setTop(filters);

        BorderPane root = new BorderPane(body);
        root.setTop(head);
        stage.setTitle(repository.getFileName() + " — plugin");
        stage.setScene(ThemedWindows.scene(root, 960, 640));
        stage.setOnHidden(e -> close());
    }

    /** Ties to the core off the FX thread and looks at the plugin; a new core is looked at again. */
    private void look() {
        Thread.ofVirtual().name("plugin-window").start(() -> {
            try {
                CoreLink tied = CoreLink.connect(CoreEdits.coreDir(), AppVersion.label(), CoreLauncher.process(),
                        this::told, call -> { }, new CoreLink.Listener() {
                            @Override
                            public void stopped() {
                                say("BotMaker's core stopped; starting it again…", false);
                            }

                            @Override
                            public void restarted() {
                                // The rejoin looks again; its view says the rest.
                            }

                            @Override
                            public void lost(IOException why) {
                                say("Lost BotMaker's core: " + why.getMessage() + ". Reopen the window to try again.",
                                        true);
                            }
                        });
                tied.rejoin(this::lookOn);
                if (closed) {
                    tied.close();
                    return;
                }
                link = tied;
                // A close between the check above and the line before found no link to close.
                if (closed) {
                    link = null;
                    tied.close();
                    return;
                }
                lookOn(tied.client());
            } catch (IOException e) {
                say("Could not reach BotMaker's core: " + e.getMessage(), true);
            }
        });
    }

    private void lookOn(CoreClient client) throws IOException {
        if (client.pluginLook(repository) instanceof EditResult.Refused refused) {
            say(refused.reason(), true);
        }
    }

    /** A core event, on the channel's thread: only this plugin's views are drawn, and its edit's stages said. */
    void told(CoreEvent event) {
        if (event instanceof CoreEvent.PluginViewed viewed && viewed.plugin().equals(repository.toString())) {
            Platform.runLater(() -> draw(viewed));
        } else if (event instanceof CoreEvent.PluginChecking checking
                && checking.plugin().equals(repository.toString())) {
            Platform.runLater(() -> {
                if (closed) return;
                stageNow = checking.stage();
                // A look's own reading has no edit to say: the head keeps the view's counts.
                if (flight != null) showStage();
            });
        }
    }

    /** The head while an edit goes: its stage, and how many wait behind it. FX thread. */
    private void showStage() {
        int waiting = queued.size();
        setState(stageNow.displayName() + (waiting == 0 ? "" : "  —  " + waiting + " more waiting"), false);
    }

    /** Draws a view the core told: the head's state and counts, then the window by type or by kind. FX thread. */
    void draw(CoreEvent.PluginViewed viewed) {
        if (closed) return;
        version = viewed.version();
        if (flight != null && !viewed.said().isEmpty() && viewed.version() > flight.seen) flight.viewed = true;
        view = viewed.view();
        trying = viewed.trying();
        showTry();
        if (!viewed.showcase().isEmpty()) openShowcase(Path.of(viewed.showcase()));
        // A view no edit caused (a look, a rejoin) keeps the last edit's line and report on the Overview.
        if (!viewed.said().isEmpty()) {
            said = viewed.said();
            report = viewed.report();
            // The answer of the edit sent: its types lead the sort Last edited.
            for (String type : sentTypes.reversed()) {
                edited.remove(type);
                edited.addFirst(type);
            }
            sentTypes = List.of();
        }
        // A plugin that does not build queues nothing: its skips wait for the next view that reads.
        if (view.failure().isEmpty()) OverviewPage.prune(skipped, view);
        if (failed != null) {
            // A refusal answered before its view: the view keeps the refusal's line, once.
            setState(failed, true);
            failed = null;
        } else if (!view.failure().isEmpty()) {
            setState("Doesn't build: " + view.failure(), true);
        } else if (!view.noLibrary().isEmpty()) {
            setState(view.noLibrary(), false);
        } else {
            String byStatus = OverviewPage.byStatus(view);
            boolean problems = view.counts().entrySet().stream()
                    .anyMatch(e -> e.getValue() > 0 && e.getKey().status() == GapStatus.PROBLEM);
            setState(byStatus.isEmpty() ? "No gaps: the plugin covers its library." : byStatus, problems);
        }
        // The head counts; an edit's answer is the Overview's, never the head's.
        counts.setText(String.join("  —  ", Stream.of(
                view.readOnly().isEmpty() ? "" : view.readOnly().size() + " read-only steps (values, windows, toolbar)",
                view.stale().isEmpty() ? "" : view.stale().size() + " stale dismissals")
                .filter(s -> !s.isEmpty()).toList()));
        redraw();
        advance();
    }

    /**
     * The window by type or by kind over the last view as the filter shows it, the pick and tabs kept; the Overview
     * shows the whole plugin. FX thread.
     */
    private void redraw() {
        if (view == null) return;
        PluginView shown = bar.filter().apply(view, edited);
        bar.show(view, shown);
        if (byKind.isSelected()) {
            TabPane tabs = KindPage.of(shown, refused, edits(), stage, moves(), kindTab, overview());
            tabs.getSelectionModel().selectedIndexProperty().addListener((o, was, now) -> kindTab = now.intValue());
            body.setCenter(tabs);
            return;
        }
        body.setCenter(split);
        String picked = pickedType;
        PluginView.TypeView select = shown.types().stream().filter(t -> t.name().equals(picked)).findFirst()
                .orElse(OVERVIEW);
        filling = true;
        try {
            types.getItems().setAll(Stream.concat(Stream.of(OVERVIEW), shown.types().stream()).toList());
            types.getSelectionModel().select(select);
        } finally {
            filling = false;
        }
        // The same type read again is an equal record: the selection may not change, the page must.
        showType(select);
    }

    /** The page of {@code type}, or the Overview: its name, then its tabs, the tab shown kept. */
    private void showType(PluginView.TypeView type) {
        if (type == null || view == null) {
            page.setTop(null);
            page.setCenter(null);
            return;
        }
        Label name = new Label(type == OVERVIEW ? "Overview" : type.name());
        name.getStyleClass().add("dialog-heading");
        name.setWrapText(true);
        BorderPane.setMargin(name, new Insets(0, 0, 6, 0));
        page.setTop(name);
        Node shown;
        if (type == OVERVIEW) {
            shown = overview();
        } else {
            TabPane tabs = TypePage.of(type, refused, edits(), stage, typeTab,
                    () -> LooksPage.of(type, view.failure(), showcaseState, showcase));
            tabs.getSelectionModel().selectedIndexProperty().addListener((obs, was, now) -> {
                typeTab = now.intValue();
                if (typeTab == TypePage.LOOKS_LIKE) askShowcase();
            });
            if (typeTab == TypePage.LOOKS_LIKE) askShowcase();
            shown = tabs;
        }
        page.setCenter(shown);
    }

    /**
     * Where a page drawn now sends: each edit names the version this page was drawn from, so one asked in a dialog a
     * redraw outlived is refused.
     */
    TypePage.Edits edits() {
        long drawn = version;
        return new TypePage.Edits() {
            @Override
            public void send(String row, List<GlueEdit> edits) {
                PluginWindow.this.send(row, edits, drawn);
            }

            @Override
            public void refuse(String row, String why) {
                refused.put(row, why);
                redraw();
            }
        };
    }

    /** The Overview over the last view, with this window's skips and the last edit's answer. */
    private Node overview() {
        return OverviewPage.of(view, refused, edits(), stage, moves(), skipped, said, report, this::pickCategory);
    }

    /**
     * A category's tile clicked: the list by type, filtered to the types offered under {@code category} in every
     * package, as the tile counts them; the other filters cleared, so the click never lands on "No type matches".
     */
    private void pickCategory(String category) {
        bar.send(PluginFilter.DEFAULT.withPackages(PluginFilter.PackageScope.ALL, "").withCategory(category));
        byType.setSelected(true);
    }

    /** A move to {@code type}, which the filter hides: the filters cleared, every package shown, so it opens. */
    private void reveal(String type) {
        if (view == null) return;
        boolean hidden = view.types().stream().anyMatch(t -> t.name().equals(type) && !bar.filter().test(t));
        if (hidden) bar.send(PluginFilter.DEFAULT.withPackages(PluginFilter.PackageScope.ALL, ""));
    }

    KindPage.Moves moves() {
        return new KindPage.Moves() {
            @Override
            public void goToType(String type) {
                pickedType = type;
                reveal(type);
                byType.setSelected(true);
            }

            @Override
            public void goToType(String type, int tab) {
                pickedType = type;
                typeTab = tab;
                reveal(type);
                // Already by type, the toggle does not redraw: the Overview's Do it moves within the window by type.
                if (byType.isSelected()) {
                    redraw();
                } else {
                    byType.setSelected(true);
                }
            }

            @Override
            public void showLine(GlueStep step) {
                CodeAt.show(stage, PluginModules.local(repository).resolve(step.file()), step.line());
            }
        };
    }

    /**
     * Sends {@code edits} as one {@code Request.PluginEdit} on the version {@code seen}, or, while another edit goes,
     * queues it to go once that one is done, at the version it produced (the core applies one at a time). A refusal
     * shows under {@code row}.
     */
    private void send(String row, List<GlueEdit> edits, long seen) {
        if (flight != null) {
            queued.add(new Queued(row, edits));
            showStage();
            return;
        }
        refused.clear();
        go(row, edits, seen);
    }

    /** Sends one edit now; done when the core accepted it and told its view ({@link #advance}). FX thread. */
    private void go(String row, List<GlueEdit> edits, long seen) {
        EditSender to = sender != null ? sender : tiedSender();
        if (to == null) {
            fail(row, "Not connected to BotMaker's core yet: try again in a moment.");
            return;
        }
        Flight sent = new Flight(seen);
        failed = null;
        flight = sent;
        sentTypes = edits.stream().map(GlueEdit::type).distinct().toList();
        stageNow = EditStage.UNKNOWN;
        showStage();
        Thread.ofVirtual().name("plugin-edit").start(() -> {
            String why;
            try {
                why = to.edit(edits, seen) instanceof EditResult.Refused refusal ? refusal.reason() : null;
            } catch (IOException | RuntimeException e) {
                // Any failure ends the wait: a thread that died silently would hold the queue for good.
                why = "Could not reach BotMaker's core: " + e.getMessage();
            }
            String refusal = why;
            Platform.runLater(() -> {
                if (closed || flight != sent) return;
                if (refusal != null) {
                    fail(row, refusal);
                    return;
                }
                sent.accepted = true;
                advance();
            });
        });
    }

    /** The tie's sender, or null before the core is reached. */
    private EditSender tiedSender() {
        CoreLink tied = link;
        return tied == null ? null : (edits, seen) -> tied.client().pluginEdit(repository, edits, seen);
    }

    /** The edit in flight done once both its ends came: the next queued one goes, at the version now told. FX. */
    private void advance() {
        if (flight == null || !flight.accepted || !flight.viewed) return;
        flight = null;
        Queued next = queued.poll();
        if (next != null) go(next.row(), next.edits(), version);
    }

    /** An edit refused under {@code row}: what waited behind it is dropped, since it was asked of what was refused. */
    private void fail(String row, String why) {
        int dropped = queued.size();
        queued.clear();
        // A refusal before its view: that view, still to come, keeps this line.
        boolean viewPending = flight != null && !flight.viewed;
        flight = null;
        refused.put(row, why);
        sentTypes = List.of();
        String line = "Not written: the reason is under its row." + (dropped == 0 ? ""
                : " The " + (dropped == 1 ? "edit" : dropped + " edits") + " waiting behind it "
                + (dropped == 1 ? "was" : "were") + " dropped.");
        failed = viewPending ? line : null;
        setState(line, true);
        redraw();
    }

    /** The head's try: the bot tried in and <i>Leave the try</i>, or <i>Try in a bot…</i> alone. FX thread. */
    private void showTry() {
        boolean on = !trying.isEmpty();
        tried.setText(on ? "Tried in " + Path.of(trying).getFileName() : "");
        tried.setVisible(on);
        tried.setManaged(on);
        leave.setVisible(on);
        leave.setManaged(on);
        tryIn.setText(on ? "Try in another bot…" : "Try in a bot…");
    }

    /** Asks which of the user's bots to try the plugin in, then sends the try. FX thread. */
    private void pickBot() {
        List<Path> bots = new ProjectManager().listProjects().stream()
                .map(p -> p.projectPath().toAbsolutePath().normalize())
                .filter(d -> ProjectKind.of(d) != ProjectKind.PLUGIN).toList();
        if (bots.isEmpty()) {
            setState("You have no bot to try the plugin in: make one on Home first.", true);
            return;
        }
        Map<String, Path> byName = new LinkedHashMap<>();
        bots.forEach(b -> byName.putIfAbsent(b.getFileName() + "", b));
        List<String> names = List.copyOf(byName.keySet());
        ChoiceDialog<String> dialog = new ChoiceDialog<>(names.getFirst(), names);
        dialog.initOwner(stage);
        dialog.setTitle("Try in a bot");
        dialog.setHeaderText("Load " + repository.getFileName() + "'s local build in a bot that uses it");
        dialog.setContentText("Bot:");
        ThemedWindows.apply(dialog);
        dialog.showAndWait().map(byName::get).ifPresent(bot -> sendTry(Optional.of(bot)));
    }

    /**
     * Sends the try in {@code bot}, or its end when empty, and opens the bot once the core moved it onto the local
     * build; a refusal shows in the head. The view the core tells after it redraws the head.
     */
    private void sendTry(Optional<Path> bot) {
        CoreLink tied = link;
        if (tied == null) {
            setState("Not connected to BotMaker's core yet: try again in a moment.", true);
            return;
        }
        setState(bot.isPresent() ? "Installing the plugin and moving " + bot.get().getFileName() + " onto it…"
                : "Putting the bot back…", false);
        tryIn.setDisable(true);
        leave.setDisable(true);
        Thread.ofVirtual().name("plugin-try").start(() -> {
            String why;
            try {
                why = tied.client().pluginTry(repository, bot) instanceof EditResult.Refused refusal
                        ? refusal.reason() : null;
            } catch (IOException | RuntimeException e) {
                why = "Could not reach BotMaker's core: " + e.getMessage();
            }
            String refusal = why;
            Platform.runLater(() -> {
                if (closed) return;
                tryIn.setDisable(false);
                leave.setDisable(false);
                if (refusal != null) {
                    setState(refusal, true);
                } else if (bot.isPresent()) {
                    openBot.accept(bot.get());
                }
            });
        });
    }

    /**
     * Asks the core for the plugin's showcase bot, once a page's <i>Looks like</i> tab is shown; the view it tells
     * then names the folder ({@link #openShowcase}). A refusal is what the tab says. FX thread.
     */
    private void askShowcase() {
        if (showcaseAsked) return;
        CoreLink tied = link;
        if (tied == null) return;
        showcaseAsked = true;
        Thread.ofVirtual().name("plugin-showcase").start(() -> {
            String why;
            try {
                why = tied.client().pluginShowcase(repository) instanceof EditResult.Refused refusal
                        ? refusal.reason() : null;
            } catch (IOException | RuntimeException e) {
                why = "Could not reach BotMaker's core: " + e.getMessage();
            }
            if (why == null) return;
            String refusal = "No showcase bot: " + why;
            Platform.runLater(() -> {
                if (closed) return;
                showcaseState = refusal;
                // Asked again the next time the tab is shown: a plugin that did not build may build by then.
                showcaseAsked = false;
                redraw();
            });
        });
    }

    /**
     * Opens the showcase in {@code folder} in Studio, off the FX thread, once the tab asked for it; its redraws draw
     * the page again. A showcase the core moved elsewhere is opened anew. FX thread.
     */
    private void openShowcase(Path folder) {
        if (!showcaseAsked || showcaseOpening || closed) return;
        if (showcase != null && showcase.folder().equals(folder.toAbsolutePath().normalize())) return;
        ShowcaseBot before = showcase;
        showcase = null;
        if (before != null) Thread.ofVirtual().name("plugin-showcase-close").start(before::close);
        showcaseOpening = true;
        showcaseState = "Opening the showcase bot…";
        Thread.ofVirtual().name("plugin-showcase-open").start(() -> {
            ShowcaseBot opened = null;
            String why = null;
            try {
                opened = ShowcaseBot.open(folder);
            } catch (RuntimeException e) {
                why = "The showcase bot did not open: " + e.getMessage();
            }
            ShowcaseBot bot = opened;
            String failure = why;
            Platform.runLater(() -> {
                showcaseOpening = false;
                if (closed) {
                    if (bot != null) Thread.ofVirtual().name("plugin-showcase-close").start(bot::close);
                    return;
                }
                if (bot == null) {
                    showcaseState = failure;
                } else {
                    showcase = bot;
                    bot.show(this::redraw);
                }
                redraw();
            });
        });
    }

    private void say(String text, boolean bad) {
        Platform.runLater(() -> setState(text, bad));
    }

    private void setState(String text, boolean bad) {
        state.setText(text);
        state.getStyleClass().removeAll("dialog-status--ok", "dialog-status--error");
        state.getStyleClass().add(bad ? "dialog-status--error" : "dialog-status--ok");
    }

    /** The Versions window of this plugin, made on first use; it goes with this window. FX thread. */
    private void showVersions() {
        if (versions == null) versions = new PluginVersions(repository);
        versions.show();
    }

    /** The Assistant of this plugin, made on first use, reaching the core through this window's tie. FX thread. */
    private void showAssistant() {
        if (assistant == null) {
            assistant = new PluginAssistant(repository, () -> Optional.ofNullable(link).map(CoreLink::address));
        }
        assistant.show();
    }

    private void close() {
        closed = true;
        OPEN.remove(repository, this);
        if (versions != null) versions.close();
        if (assistant != null) assistant.close();
        ShowcaseBot shown = showcase;
        showcase = null;
        if (shown != null) Thread.ofVirtual().name("plugin-showcase-close").start(shown::close);
        CoreLink tied = link;
        link = null;
        if (tied == null) return;
        if (trying.isEmpty()) {
            tied.close();
            return;
        }
        // Closing the window ends its try: no bot is left on the plugin's local build behind a closed window.
        Thread.ofVirtual().name("plugin-try-end").start(() -> {
            try {
                tied.client().pluginTry(repository, Optional.empty());
            } catch (IOException | RuntimeException e) {
                System.err.println("[Studio] the try in " + trying + " was not put back: " + e.getMessage());
            } finally {
                tied.close();
            }
        });
    }

    // --- for tests ----------------------------------------------------------------------------------------------

    /** The type picked in the window by type, null for the Overview. */
    String pickedType() {
        return pickedType;
    }

    void showByKind(boolean kind) {
        (kind ? byKind : byType).setSelected(true);
    }

    ListView<PluginView.TypeView> typeList() {
        return types;
    }

    FilterBar filterBar() {
        return bar;
    }

    /** Sends edits through {@code to} instead of a tie to the core. */
    void sendThrough(EditSender to) {
        sender = to;
    }

    /** The edits waiting behind the one in flight. */
    int waiting() {
        return queued.size();
    }

    /** The head's state line. */
    String stateText() {
        return state.getText();
    }

    Node body() {
        return body.getCenter();
    }

    /** The head's try, as shown: the bot tried in, empty when Leave the try is hidden. */
    String tried() {
        return leave.isVisible() ? tried.getText() : "";
    }

    /**
     * The Overview, then each type: a dot coloured by its {@linkplain PluginView.TypeView#status status} (style class
     * {@code pw-dot-<status id>}: a problem red, a suggestion amber, a choice grey, fine green), its simple name and
     * its gap count.
     */
    static final class TypeCell extends ListCell<PluginView.TypeView> {
        private final Label dot = new Label("●");

        @Override
        protected void updateItem(PluginView.TypeView type, boolean empty) {
            super.updateItem(type, empty);
            if (empty || type == null || type == OVERVIEW) {
                setGraphic(null);
                setText(empty || type == null ? null : "Overview");
                return;
            }
            dot.getStyleClass().setAll("label", "pw-dot-" + type.status().id());
            setGraphic(dot);
            String simple = type.name().substring(type.name().lastIndexOf('.') + 1);
            setText(simple + (type.gaps().isEmpty() ? "" : "  (" + type.gaps().size() + ")"));
        }

        /** The dot's style classes, for tests. */
        List<String> dotClasses() {
            return List.copyOf(dot.getStyleClass());
        }
    }
}
