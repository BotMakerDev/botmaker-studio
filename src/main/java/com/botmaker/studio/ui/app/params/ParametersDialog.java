// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.bot.params.Param;
import com.botmaker.plugin.api.source.RunParameter;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.plugin.host.PluginCoordinate;
import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.project.params.SharedGroups;
import javafx.scene.control.TitledPane;
import java.io.IOException;
import java.util.LinkedHashMap;
import com.botmaker.core.project.managed.ManagedHolders;
import com.botmaker.core.project.params.ParameterRow;
import com.botmaker.java.index.nav.Usages;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.ProjectState;
import com.botmaker.core.project.RunWritten;
import com.botmaker.core.project.params.BotRecords;
import com.botmaker.core.project.params.ClockSwitch;
import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.plugin.HostParamScope;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.ValueWire;
import com.botmaker.core.project.params.JavaChoices;
import com.botmaker.core.project.params.JavaPools;
import com.botmaker.core.project.params.PoolEdits;
import com.botmaker.core.project.params.ThisPcValues;
import com.botmaker.core.run.CodeExecutionService;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.core.run.variant.Identities;
import javafx.application.Platform;
import com.botmaker.java.index.PoolReader;
import com.botmaker.plugin.api.run.PluginPool;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import com.botmaker.java.edit.palette.ApiDocs;
import com.botmaker.java.grammar.JavaValue;
import org.eclipse.jdt.core.dom.Name;
import com.botmaker.java.grammar.ValueTypes;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.studio.services.LibraryService;
import com.botmaker.core.state.SnapshotHistory;
import com.botmaker.studio.ui.app.RefusalDialog;
import com.botmaker.studio.ui.app.StudioWindow;
import com.botmaker.studio.ui.app.params.ParamCards.Chip;
import com.botmaker.studio.ui.app.params.ParamCards.Filter;
import com.botmaker.studio.ui.app.params.ParamCards.From;
import com.botmaker.studio.ui.app.params.ParamCards.Item;
import com.botmaker.studio.ui.app.params.ParamCards.When;
import com.botmaker.studio.ui.app.params.ParamValueWidgets.ValueEditor;
import com.botmaker.core.edit.TypeCatalog;
import com.botmaker.studio.ui.render.components.types.TypeChooser;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.lang.reflect.Type;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The one place a bot's parameters are defined: what each is called, what it holds, and what it is set to.
 *
 * <h2>Cards, filtered (layout A, 2026-11-05)</h2>
 *
 * <p>A grid of small cards, one per parameter — name, type, the value, and when a run last wrote it — under a
 * heading per group class, in a section per plugin and one for the bot ({@link ParamCards}). Two rows of chips
 * narrow it: <i>When</i> (outside or during a run) and <i>From</i> (the bot or one plugin), each chip counting what
 * it would show, plus a search box. The window was one long row per parameter with Category / Value / Note lines
 * until then, too wide to read a bot's parameters at a glance.
 *
 * <p><b>The class is the category</b> (2026-11-05). A heading is a group class; <i>+ New group…</i> writes one,
 * {@code params/bot/<Name>.java}. The category rail, its drag and <i>Move parameters to…</i>
 * went with the free-text categories.
 *
 * <p><b>A card opens its editor in the side panel</b> ({@link ParamPanel}, 2026-11-28, option B; a popover dialog
 * with OK and Cancel until then): the value's own editor, the same one the canvas uses, a plugin's included, with the
 * name, type, note, when it changes and its starting value beside it. Each change there is written as it is made,
 * one step ↶ (Ctrl+Z) takes back; Esc closes it, another card switches it; <i>Open in code</i> lands on the
 * declaration. A value the bot writes during a run is read-only there, the user's call on 2026-11-05.
 *
 * <h2>Nothing to save</h2>
 *
 * <p>Every change is written as it is made — the parameter is rewritten in its own file, buffer and disk both.
 * There is no Save button, because there is nothing here holding an unwritten state. What is left is ↶ and ↷,
 * which replay the rows as they were as further edits; see {@link #restore}.
 */
public final class ParametersDialog {

    private final Window owner;
    private final ProjectConfig config;

    /**
     * The open buffers. Required rather than optional: a parameter is read from the file's editor buffer where there
     * is one and a rewrite is written to both copies, so a window holding only the {@link ProjectConfig} would show a
     * project as it was ten minutes ago and then overwrite it.
     */
    private final ProjectState state;

    /**
     * Declares the plugin contract before a parameter is added, when the project cannot compile {@code @Param} yet —
     * a blank project names no plugin, so nothing else brings it.
     */
    private final LibraryService libraries;

    /**
     * A bot not open (its run page, plan 2026-11-29 phase 5b): whether its pom names the contract, and what a first
     * parameter does when it does not — added in the editor, which declares the contract. Null while the bot is open.
     */
    private BooleanSupplier hasContract = () -> true;
    private Runnable addInEditor;
    private ApiDocs docs = ApiDocs.EMPTY;

    private final HBox whenChips = new HBox(6);
    private final HBox fromChips = new HBox(6);
    private final TextField search = new TextField();
    private final VBox cardColumn = new VBox(6);
    private final ComboBox<String> intoPicker = new ComboBox<>();
    private final Label statusLabel = new Label();
    /** Lands on a use a refusal lists, or a declaration, after this window closes; null offers no link. */
    private final Consumer<Usages.Usage> reveal;

    /** What the project currently declares, in scan order — re-read after every change. */
    private final List<JavaParameter> rows = new ArrayList<>();

    /** Each row with where it comes from, re-read with the rows. */
    private final List<Item> items = new ArrayList<>();

    /** When a run last wrote each during-a-run parameter, by {@link JavaParameter#qualified()}. */
    private final Map<String, Instant> keptAt = new HashMap<>();

    /** The bot's kept values, and when each was written as the rows were last read: see {@link #tick()}. */
    private Optional<BotValues> kept = Optional.empty();
    private Map<Path, FileTime> seen = Map.of();
    /** What the field with the focus held when it got it: see {@link #typing()}. */
    private String focusedText = "";

    /** Readers for the value widgets on screen, which only the open popover has; re-created whenever it is redrawn. */
    private final List<ValueEditor> valueEditors = new ArrayList<>();

    /** The records the bot declares, for a value cell over one of them. Re-read with the rows. */
    private BotRecords records = BotRecords.none();

    /** The bot's {@code @Pools} groups' pools, read; re-read with the rows (2026-11-16). */
    private List<PoolReader.Reading> pools = List.of();

    /**
     * The names runs on this PC have seen, by the qualified name of each list parameter a {@code @Choices} class ranks
     * (2026-12-18); re-read with the rows.
     */
    private final Map<String, List<String>> offered = new HashMap<>();

    /** The values on this PC no parameter takes any more (2026-12-04); re-read with the rows. */
    private List<BotValues.Orphan> orphans = List.of();

    /** The name of the plugin whose pool fills each plugin parameter, by its {@code ManagedParam} id. */
    private final Map<String, String> pluginPools = new HashMap<>();

    /** The bot's identities, once read; empty while unread or when it has none. */
    private Optional<Identities.Picker> picker = Optional.empty();
    /** The identity whose values this window shows and edits, bound around each of its calls by {@link #mine}. */
    private Optional<ThisPcValues.Pick> pick = Optional.empty();
    /** <i>This PC</i>, then each identity of {@link #picker}. */
    private final ComboBox<String> identityBox = new ComboBox<>();
    /** The identity parameter's group and name, {@code Class.method}; re-read with the rows. */
    private final Set<String> identityParameter = new HashSet<>();

    /**
     * The bot and the bots it calls, read once per window off the UI thread (plan params-variants phase 7): every bot
     * is built to read its plugins' shapes. Empty while unread, or when the bot calls none.
     */
    private List<SharedGroups.Bot> treeBots = List.of();
    /** Whether {@link #treeBots} is still being read. */
    private boolean treeReading;
    /** Why a bot of the tree was left out, said under <i>Bots it calls</i>. */
    private final List<String> treeSkipped = new ArrayList<>();
    /** The tree as the cards show it, rebuilt from {@link #treeBots} when {@link #treeStale}: the values only. */
    private ParamCards.Tree tree = ParamCards.Tree.NONE;
    /** Whether a value may have changed since {@link #tree} was read: set by a reload and by every write of the tree. */
    private boolean treeStale = true;
    /** Each row's key, by {@link JavaParameter#qualified()}; re-read with the rows. */
    private final Map<String, ParamKey> keys = new HashMap<>();
    /** Whether <i>Bots it calls</i> is unfolded, kept across redraws. */
    private boolean calledOpen;
    /** The side panel's card when it shows bots of the tree rather than a row ({@link #memberCardId}); else null. */
    private String memberCard;

    /** The open popover's pool elements editor, read when the window records what was typed; null while none. */
    private Runnable poolElements;

    private Filter filter = Filter.NONE;

    /** Which group a newly added parameter is declared in: {@code Parameters} until the bot has another. */
    private String selectedClass = JavaParameters.DEFAULT_CLASS;
    private Stage stage;

    /** The window's layout, whose right slot holds the side panel while one is open. */
    private final BorderPane root = new BorderPane();
    /** The side panel and the parameter it edits, by class and name; null while none is open. */
    private ParamPanel panel;
    private String detailClass;
    private String detailName;
    /** True while a rename is being written, so the redraw it makes cannot start another. */
    private boolean renaming;

    /**
     * Undo/redo over the rows, in the {@linkplain SnapshotHistory#SnapshotHistory(Consumer) restore-only} form: this
     * dialog knows both halves of every step, because it decides when one has happened (see {@link #commitPending}).
     */
    private final SnapshotHistory<List<JavaParameter>> history = new SnapshotHistory<>(this::restore);

    /** The rows as of the last recorded step — the "before" the next one is measured against. */
    private List<JavaParameter> committed = List.of();

    /**
     * Typing is not an event this dialog can hear. The value widgets are twenty shapes with twenty different change
     * signals, so instead of listening, the state is compared against {@link #committed} on a slow tick: identical,
     * nothing happened; different, that is one step. A burst of typing therefore becomes one ↶.
     */
    private static final Duration TYPING_TICK = Duration.millis(700);
    private Timeline typingWatch;

    private static final KeyCombination UNDO = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination REDO = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN,
            KeyCombination.SHIFT_DOWN);
    private static final KeyCombination REDO_Y = new KeyCodeCombination(KeyCode.Y, KeyCombination.SHORTCUT_DOWN);

    /** A card's width: three across in the window's default size, one on a narrow one. */
    private static final double CARD_WIDTH = 220;

    private static final DateTimeFormatter TODAY = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter EARLIER = DateTimeFormatter.ofPattern("d MMM HH:mm");

    public ParametersDialog(Window owner, ProjectConfig config, ProjectState state, LibraryService libraries) {
        this(owner, config, state, libraries, null);
    }

    /** @param reveal opens the block a use is in, after this window closes; null offers no link */
    public ParametersDialog(Window owner, ProjectConfig config, ProjectState state, LibraryService libraries,
                            Consumer<Usages.Usage> reveal) {
        this.owner = owner;
        this.config = config;
        this.state = state;
        this.libraries = libraries;
        this.reveal = reveal;
    }

    /** The plugins' javadoc a chain's call rows describe their calls by; none until given. */
    public ParametersDialog docs(ApiDocs docs) {
        this.docs = docs == null ? ApiDocs.EMPTY : docs;
        return this;
    }

    /**
     * For a bot that is not open: a first parameter while {@code hasContract} answers false runs {@code addInEditor}
     * instead of being added here.
     */
    public ParametersDialog notOpen(BooleanSupplier hasContract, Runnable addInEditor) {
        this.hasContract = hasContract;
        this.addInEditor = addInEditor;
        return this;
    }

    public void show() {
        // The directory, not only the project: an edit here is written to that directory's files.
        StudioWindow window = StudioWindow.modal("parameters", "Parameters — " + config.displayDirectory(), owner)
                .size(1000, 640).minSize(420, 400);
        stage = window.stage();
        build(true);
        typingWatch.play();
        stage.setOnHidden(e -> showing(false));
        window.show(root);
    }

    /**
     * The same cards as a node of a bot's run page (plan 2026-11-29 phase 5b), with no Close: the page folds it. It
     * records typing only while {@linkplain #showing shown}.
     */
    public Node embedded() {
        build(false);
        return root;
    }

    /**
     * The embedded cards are brought on screen, read again from the sources, or left, what was typed recorded. A
     * re-read is the state undo starts from: the files may have changed while the cards were away.
     */
    public void showing(boolean shown) {
        if (typingWatch == null) return;
        if (shown) {
            reload();
            redraw();
            committed = List.copyOf(rows);
            typingWatch.play();
        } else {
            typingWatch.stop();
            commitPending("the value you typed");
            // The window opens again on This PC's values.
            pick = Optional.empty();
            identityBox.getSelectionModel().selectFirst();
        }
    }

    /** The window a question is asked over: this one's, or the run page's. */
    private Window window() {
        if (stage != null) return stage;
        return root.getScene() != null ? root.getScene().getWindow() : owner;
    }

    /** Closes the window before something takes the user elsewhere; embedded, there is nothing to close. */
    private void leave() {
        if (stage != null) stage.close();
    }

    private void build(boolean closes) {
        reload();
        readTree();
        root.setTop(buildFilterBar());
        root.setCenter(buildCardPane());
        // The add bar is pinned above the buttons rather than at the end of the scrolling column, where a bot with
        // twenty parameters hid it.
        root.setBottom(new VBox(buildAddRow(), buildBottomBar(closes)));

        redraw();

        // Wired after the rows are read, so opening the project does not read as an edit by the user: the rows as
        // they were opened are the state undo bottoms out at.
        committed = List.copyOf(rows);
        typingWatch = new Timeline(new KeyFrame(TYPING_TICK, e -> tick()));
        typingWatch.setCycleCount(Animation.INDEFINITE);
        root.sceneProperty().flatMap(Scene::focusOwnerProperty)
                .addListener((o, was, is) -> focusedText = textOf(is));

        // Esc closes the panel before anything in it hears the key; Ctrl+Z bubbles, so a text field's own undo
        // answers first while it has focus.
        root.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            // An open popup (a combo's list, a date picker) takes its own Esc.
            if (e.getTarget() instanceof ComboBoxBase<?> box && box.isShowing()) return;
            if (e.getCode() == KeyCode.ESCAPE && panel != null) {
                closeDetail();
                e.consume();
            }
        });
        root.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (UNDO.match(e)) undo();
            else if (REDO.match(e) || REDO_Y.match(e)) redo();
            else return;
            e.consume();
        });
    }

    /**
     * Re-reads every parameter from the bot's sources, with where each comes from and when a run last wrote it.
     *
     * <p>Asked on every change rather than kept in step by this window: the sources may store something other than
     * what was handed — a canonical spelling from the grammar — so what is on screen after a change has to be what
     * they hold. It is also what makes a file edited behind this window's back cost nothing worse than a stale screen.
     */
    private void reload() {
        // Before the values are read, so that one written meanwhile is news to the next tick.
        kept = ThisPcValues.of(config, state).map(ThisPcValues::values);
        Map<Path, FileTime> now = writtenNow();
        // An editor on screen holds the value from before an outside write: read back, it would undo that write.
        if (!now.equals(seen)) valueEditors.clear();
        seen = now;
        rows.clear();
        // A plugin's conditional parameter is listed only while it applies (ManagedParam.ConditionStep.when, 2026-10-12).
        HostParamScope scope = HostParamScope.over(HostPluginValues.live());
        mine(() -> JavaParameters.scan(config, state)).stream().filter(scope::shown).forEach(rows::add);
        items.clear();
        for (JavaParameter entry : rows) items.add(new Item(entry, fromOf(entry)));
        keptAt.clear();
        for (RunParameter run : JavaParameters.duringRun(config, state, PluginHost.grammar())) {
            run.keptAt().ifPresent(at -> keptAt.put(run.group() + "." + run.name(), at));
        }
        // Read once per reload, beside the rows they belong to: a value cell for a parameter typed with one of the
        // bot's own records needs that record's components, and a per-cell scan would read every file once per row.
        records = BotRecords.scan(config, state, PluginHost.grammar());
        pools = JavaParameters.pools(config, state);
        offered.clear();
        offered.putAll(JavaChoices.offered(config, state, rows));
        orphans = mine(() -> JavaParameters.orphans(config, state));
        pluginPools.clear();
        for (LoadedPlugin plugin : PluginHost.plugins()) {
            for (PluginPool<?> pool : plugin.plugin().pools()) {
                pool.parameter().ifPresent(filled -> pluginPools.put(filled.id(), plugin.name()));
            }
        }
        treeStale = true;
        keys.clear();
        ThisPcValues.of(config, state).ifPresent(mine -> {
            for (JavaParameter entry : rows) {
                mine.declaration(config, entry).ifPresent(declared -> keys.put(entry.qualified(), declared.key()));
            }
        });
        identityParameter.clear();
        picker.ifPresent(p -> ThisPcValues.of(config, state).ifPresent(mine -> {
            for (JavaParameter entry : rows) {
                mine.declaration(config, entry).filter(declared -> declared.key().equals(p.parameter()))
                        .ifPresent(declared -> identityParameter.add(entry.className() + "." + entry.name()));
            }
        }));
    }

    /**
     * Where {@code entry} comes from: the bot, or the plugin whose folder holds it — {@code params/<group>/<artifact>/}
     * for a group, {@code plugins/<group>/<artifact>/} for an old field — named as the loaded plugin is.
     */
    private From fromOf(JavaParameter entry) {
        if (!entry.declaredByPlugin()) return From.BOT;
        String segment = entry.group() ? groupSegment(entry.file()) : ManagedHolders.segmentOf(entry.file());
        if (segment == null) return new From("plugins", "Plugins");
        for (LoadedPlugin plugin : PluginHost.plugins()) {
            if (segment.equals(ManagedHolders.segment(plugin.coordinate()))) return new From(segment, plugin.name());
        }
        return new From(segment, segment);
    }

    /** The folders between params/ and {@code file}, dotted: a plugin's segment; null for a file directly in params/. */
    private String groupSegment(Path file) {
        Path root = config.parametersPackageDir().toAbsolutePath().normalize();
        Path dir = file.toAbsolutePath().normalize().getParent();
        if (dir == null || !dir.startsWith(root) || dir.equals(root)) return null;
        return root.relativize(dir).toString().replace(File.separatorChar, '.');
    }

    // --- top: the chips and the search box ------------------------------------------------------------------

    /** Built once: the chips are redrawn inside their rows, and the search box is never moved, so typing keeps focus. */
    private Node buildFilterBar() {
        search.setPromptText("Search…");
        search.setPrefWidth(180);
        search.textProperty().addListener((o, was, is) -> {
            filter = filter.searching(is);
            redraw();
        });
        whenChips.setAlignment(Pos.CENTER_LEFT);
        fromChips.setAlignment(Pos.CENTER_LEFT);
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox when = new HBox(6, whenChips, spacer, identityPicker(), search);
        when.setAlignment(Pos.CENTER_LEFT);
        VBox bar = new VBox(4, when, fromChips);
        bar.setPadding(new Insets(10, 14, 4, 14));
        return bar;
    }

    /**
     * <b>Values of</b> (spec {@code 2026-12-04-params-variants-design.md} § Values per account): this PC's values, or one
     * identity's own edits over them, the bot's identity parameter's value now then its pools' candidates. Hidden while
     * the bot has no identity parameter, or no compile to read it from; read off the FX thread, its pools asked.
     */
    private Node identityPicker() {
        Label caption = new Label("Values of");
        caption.getStyleClass().add("dialog-hint-text");
        HBox box = new HBox(6, caption, identityBox);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setVisible(false);
        box.managedProperty().bind(box.visibleProperty());
        identityBox.setTooltip(new Tooltip("An identity's values lie over this PC's for its runs; its pool row wins."));
        identityBox.setOnAction(e -> {
            int picked = identityBox.getSelectionModel().getSelectedIndex();
            Optional<ThisPcValues.Pick> identity = picker.filter(p -> picked > 0 && picked <= p.choices().size())
                    .map(p -> new ThisPcValues.Pick(p.parameter(), p.choices().get(picked - 1).folder()));
            if (identity.equals(pick)) return;
            commitPending("the value you typed");
            pick = identity;
            reload();
            redraw();
            committed = List.copyOf(rows);
        });
        // No state (a test's window over files alone): no classpath, so no identity to read.
        List<String> jars = state == null ? List.of() : List.copyOf(state.getResolvedClasspath());
        Thread.ofVirtual().name("parameters-identities").start(() -> {
            Optional<Identities.Picker> read;
            try {
                read = CodeExecutionService.identities(config, jars);
            } catch (RuntimeException | LinkageError e) {
                read = Optional.empty();
            }
            Optional<Identities.Picker> found = read.filter(p -> !p.choices().isEmpty());
            Platform.runLater(() -> {
                picker = found;
                List<String> names = new ArrayList<>(List.of("This PC"));
                found.ifPresent(p -> p.choices().forEach(choice -> names.add(choice.java())));
                identityBox.getItems().setAll(names);
                identityBox.getSelectionModel().selectFirst();
                box.setVisible(found.isPresent());
            });
        });
        return box;
    }

    /**
     * Why {@code entry} is not edited for the picked identity: the identity parameter says who a run is, and a pooled
     * parameter's value is its row's whoever runs; empty when it is, or no identity is picked.
     */
    private Optional<String> notPerIdentity(JavaParameter entry) {
        if (pick.isEmpty()) return Optional.empty();
        if (identityParameter.contains(entry.className() + "." + entry.name())) {
            return Optional.of("It says which identity a run is: set it for This PC.");
        }
        boolean pooled = (entry.group() && pluginPools.containsKey(entry.managedId())) || ownPool(entry).isPresent();
        return pooled ? Optional.of("A pool deals it to each run: no identity's value is used.") : Optional.empty();
    }

    /** {@code work} on the picked identity's values, This PC's when none: no other window sees the pick. */
    private <T> T mine(Supplier<T> work) {
        return ThisPcValues.as(pick, work);
    }

    /** {@link #mine(Supplier)} of work that answers nothing. */
    private void mine(Runnable work) {
        ThisPcValues.as(pick, work);
    }

    /** The two chip rows, redrawn with the counts. */
    private void redrawChips() {
        chipRow(whenChips, "When", ParamCards.whenChips(items, filter), chosen -> filter = filter.with(chosen));
        chipRow(fromChips, "From", ParamCards.fromChips(items, filter), chosen -> filter = filter.with(chosen));
    }

    private <T> void chipRow(HBox row, String caption, List<Chip<T>> chips, Consumer<T> choose) {
        Label label = new Label(caption);
        label.getStyleClass().add("dialog-hint-text");
        label.setMinWidth(44);
        row.getChildren().setAll(label);
        ToggleGroup group = new ToggleGroup();
        for (Chip<T> chip : chips) {
            ToggleButton button = new ToggleButton(chip.label() + "  " + chip.count());
            button.getStyleClass().add("param-chip");
            button.setToggleGroup(group);
            button.setSelected(chip.on());
            button.setOnAction(e -> {
                choose.accept(chip.key());
                redraw();
            });
            row.getChildren().add(button);
        }
    }

    // --- centre: the cards -----------------------------------------------------------------------------------

    private Node buildCardPane() {
        cardColumn.setPadding(new Insets(6, 14, 14, 14));
        ScrollPane scroll = new ScrollPane(cardColumn);
        scroll.setFitToWidth(true);
        return scroll;
    }

    /** Redraws the chips, the cards and the add bar's groups, and the open popover over the rows as they are now. */
    private void redraw() {
        flushValues();
        valueEditors.clear();
        redrawChips();
        cardColumn.getChildren().clear();
        if (!orphans.isEmpty()) cardColumn.getChildren().add(orphanStrip());
        List<ParamCards.Section> sections = ParamCards.sections(items, JavaParameters.ownGroups(config), filter);
        if (treeStale) {
            // Values read from disk: only after a change, never on a search keystroke.
            try {
                tree = ParamCards.Tree.of(treeBots);
            } catch (RuntimeException unread) {
                // A values file that does not read leaves the cards as they are without the tree's.
                tree = ParamCards.Tree.NONE;
            }
            treeStale = false;
        }
        // Split cards are set on This PC and have no During/Outside of their own: shown on This PC, every When.
        boolean splitShown = pick.isEmpty() && filter.when() == When.ALL;
        List<SharedGroups.Group> splitLeft = new ArrayList<>(splitShown ? tree.split() : List.of());
        for (ParamCards.Section section : sections) {
            Label heading = new Label(section.from().displayName());
            heading.getStyleClass().add("param-section-heading");
            cardColumn.getChildren().add(heading);
            if (section.groups().isEmpty()) {
                cardColumn.getChildren().add(hintLabel(
                        "No parameter yet — make a group, then add one in the bar at the bottom."));
            }
            for (ParamCards.Group group : section.groups()) {
                Label name = new Label(group.className());
                name.getStyleClass().add("param-group-heading");
                cardColumn.getChildren().add(name);
                if (group.cards().isEmpty()) {
                    cardColumn.getChildren().add(hintLabel("Nothing here yet — add one in the bar at the bottom."));
                    continue;
                }
                FlowPane grid = new FlowPane(8, 8);
                grid.getStyleClass().add("param-card-grid");
                for (JavaParameter entry : group.cards()) grid.getChildren().add(card(entry));
                cardColumn.getChildren().add(grid);
            }
            // Beside the plugin's own cards, those of called bots on another shape of its type (layout A).
            List<SharedGroups.Group> here = splitLeft.stream()
                    .filter(split -> section.from().id().equals(segmentOf(split.key().owner()))).toList();
            splitLeft.removeAll(here);
            splitGrid(here).ifPresent(cardColumn.getChildren()::add);
        }
        // A plugin the top shows no card of here: a section of its own, under All or that plugin's From chip.
        Map<Coordinate, List<SharedGroups.Group>> byPlugin = new LinkedHashMap<>();
        for (SharedGroups.Group split : splitLeft) {
            if (filter.from().admits(new From(segmentOf(split.key().owner()), ""))) {
                byPlugin.computeIfAbsent(split.key().owner(), any -> new ArrayList<>()).add(split);
            }
        }
        boolean[] drawn = {false};
        byPlugin.forEach((plugin, splits) -> splitGrid(splits).ifPresent(grid -> {
            Label heading = new Label(pluginName(plugin));
            heading.getStyleClass().add("param-section-heading");
            cardColumn.getChildren().addAll(heading, grid);
            drawn[0] = true;
        }));
        if (sections.isEmpty() && !drawn[0]) cardColumn.getChildren().add(hintLabel("No parameter matches."));
        calledSection().ifPresent(cardColumn.getChildren()::add);
        refreshGroups();
        refreshDetail();
    }

    /**
     * One parameter's card: name, when it changes, value, and when a run last wrote it. Click to edit.
     *
     * <p>The value as its editor draws it (2026-11-28, spec parameters-side-panel): the type's preview, else a plain
     * value's own editor on the card, else its Java, read-only. No type line.
     */
    private Node card(JavaParameter entry) {
        ParameterRow v = entry.row();
        Label name = new Label(v.name());
        name.getStyleClass().add("param-card-name");
        Label when = new Label(v.duringRun() ? "during" : "outside");
        when.getStyleClass().add("dialog-hint-text");
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(4, name, spacer, when);
        head.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(3, head, cardValue(entry));
        // Shared with the bots it calls (phase 7): which bots its edit sets, or, when they differ, what each runs on.
        sharedOf(entry).ifPresent(group -> card.getChildren().add(group.mixed()
                ? styled("mixed · " + ParamCards.values(group), "param-card-mixed")
                : styled(ParamCards.bots(group), "param-card-bots")));
        Instant at = keptAt.get(entry.qualified());
        if (at != null) card.getChildren().add(hintLabel("written by a run · " + when(at)));
        poolStrip(entry).ifPresent(card.getChildren()::add);
        card.getStyleClass().add("param-card");
        card.setPrefWidth(CARD_WIDTH);
        card.setUserData(entry.qualified());
        card.setFocusTraversable(true);
        String tip = v.description().isBlank() ? "" : v.description() + "\n";
        Tooltip.install(card, new Tooltip(tip + (entry.declaredByPlugin() ? entry.owner() : "Click to edit.")));
        if (panel != null && entry.is(detailClass, detailName)) card.getStyleClass().add("param-card-picked");
        // Focus first: an editor that writes on focus loss hands over what was typed before the panel switches.
        card.setOnMouseClicked(e -> {
            card.requestFocus();
            openDetail(entry);
        });
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) openDetail(entry);
        });
        return card;
    }

    /**
     * What a card shows of its value. A plain value's editor edits on the card only while the side panel is closed: an
     * editor left untouched reads back the value it was drawn with, so one beside the panel's would write that back
     * over the panel's change on the next flush. Beside the panel it is drawn frozen, its look kept.
     */
    private Node cardValue(JavaParameter entry) {
        ParameterRow v = entry.row();
        String text = entry.editable() ? v.valueText() : entry.initializer();
        if (entry.editable() && ValueTypes.isLeaf(entry.form()) && notPerIdentity(entry).isEmpty()) {
            Optional<Node> preview = ValueEditors.previewFor(entry.form(), text, ValueEditors.Context.of(config));
            if (preview.isPresent()) return preview.get();
            if (!v.duringRun() && ParamCards.editsOnCard(entry.form())) {
                List<ValueEditor> built = new ArrayList<>();
                Node editor = ParamValueWidgets.build(entry.className(), v, entry.form(), config, docs, records,
                        built);
                if (panel != null) {
                    // Beside the panel the card shows its widget frozen (2026-12-01): no reader is kept, so it never
                    // writes back over the panel, and a click goes to the card, which opens that parameter.
                    editor.setDisable(true);
                    editor.setMouseTransparent(true);
                    editor.getStyleClass().add("param-card-frozen");
                    return editor;
                }
                // Written only once changed: an editor that respells the value it was drawn with (1 for 1.0, a
                // blank row's fresh value) would otherwise write on the first tick, untouched, and on every tick.
                for (ValueEditor drawn : built) {
                    Optional<JavaValue> seed = drawn.read().get();
                    valueEditors.add(new ValueEditor(drawn.group(), drawn.name(), () -> drawn.read().get()
                            .filter(now -> seed.filter(now::sameJava).isEmpty())));
                }
                // A click or a key in the editor is the editor's, not the card's (which opens the popover).
                editor.addEventHandler(MouseEvent.MOUSE_CLICKED, Event::consume);
                editor.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
                    if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) e.consume();
                });
                return editor;
            }
        }
        String shown = entry.editable()
                ? ParamValueWidgets.listWords(v, entry.form(), ValueEditors.Context.of(config)).orElse(text) : text;
        Label value = new Label(shown.isBlank() ? "—" : shortened(shown));
        value.getStyleClass().add("param-card-value");
        value.setWrapText(true);
        value.setMaxWidth(Double.MAX_VALUE);
        value.setTooltip(new Tooltip(text));
        return value;
    }

    /** The card's word on several runs (mockup 6A): the pool that fills it; nothing when none does. */
    private Optional<Node> poolStrip(JavaParameter entry) {
        String plugin = entry.group() ? pluginPools.get(entry.managedId()) : null;
        Optional<PoolReader.Reading> own = ownPool(entry);
        String text;
        if (plugin != null) {
            text = PoolCards.pluginStrip(plugin);
        } else if (own.isPresent()) {
            text = PoolEdits.Shape.of(own.get()).map(PoolCards::strip)
                    .orElseGet(() -> PoolCards.unread(own.get().problem()));
        } else {
            return Optional.empty();
        }
        Label strip = new Label(text);
        strip.getStyleClass().add("param-pool-strip");
        strip.setWrapText(true);
        strip.setMaxWidth(Double.MAX_VALUE);
        return Optional.of(strip);
    }

    private static String shortened(String text) {
        String one = text.strip().replaceAll("\\s+", " ");
        return one.length() <= 80 ? one : one.substring(0, 79) + "…";
    }

    private static String when(Instant at) {
        ZonedDateTime local = at.atZone(ZoneId.systemDefault());
        return (local.toLocalDate().equals(LocalDate.now()) ? TODAY : EARLIER).format(local);
    }

    // --- the popover: one parameter's editor ------------------------------------------------------------------

    /**
     * Shows {@code entry}'s editor in the side panel (2026-11-28, spec parameters-side-panel §3), opening the panel
     * when it is closed. Every change there is written as it is made, like the rest of the window; there is nothing to
     * keep or cancel, ↶ takes a change back.
     *
     * <p>What was typed for the parameter shown before is recorded first, as its own step: the panel's editors name
     * their parameter, so the text lands on the one it was typed for, never on {@code entry}.
     */
    private void openDetail(JavaParameter entry) {
        if (panel != null && memberCard == null && entry.is(detailClass, detailName)) return;
        leavePanel();
        commitPending(panel == null || detailName == null ? "the value you typed" : "the value of " + detailName);
        poolElements = null;
        // A panel of bots of the tree has no Open in code: built again for a row.
        boolean wasMembers = memberCard != null;
        memberCard = null;
        detailClass = entry.className();
        detailName = entry.name();
        if (panel == null || wasMembers) {
            panel = new ParamPanel(this::closeDetail, reveal == null ? null : this::openInCode);
            root.setRight(panel);
        }
        error("");
        redraw();
    }

    /** Closes the side panel, recording what was typed in it first. */
    private void closeDetail() {
        if (panel == null) return;
        leavePanel();
        commitPending(detailName == null ? "the value you typed" : "the value of " + detailName);
        panel = null;
        poolElements = null;
        detailClass = null;
        detailName = null;
        memberCard = null;
        root.setRight(null);
        redraw();
    }

    /** Opens the side panel on bots of the tree, {@code id} a {@link #memberCardId}: a split card or a called bot's own. */
    private void openMembers(String id) {
        if (panel != null && id.equals(memberCard)) return;
        leavePanel();
        commitPending(panel == null || detailName == null ? "the value you typed" : "the value of " + detailName);
        poolElements = null;
        // A row's panel offers Open in code, which means nothing here: built again without it.
        boolean wasRow = memberCard == null;
        detailClass = null;
        detailName = null;
        memberCard = id;
        if (panel == null || wasRow) {
            panel = new ParamPanel(this::closeDetail, null);
            root.setRight(panel);
        }
        error("");
        redraw();
    }

    /**
     * Takes focus out of the side panel while it still shows its parameter, so a field that writes on focus loss (the
     * name) writes now, against that parameter, and not in the middle of the switch or the close.
     */
    private void leavePanel() {
        if (panel != null && panel.getScene() != null && isInside(panel.getScene().getFocusOwner(), panel)) {
            root.requestFocus();
        }
    }

    private static boolean isInside(Node node, Node container) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at == container) return true;
        }
        return false;
    }

    /** Closes this window and opens the shown parameter's declaration. */
    private void openInCode() {
        commitPending("the value of " + detailName);
        JavaParameter now = find(detailClass, detailName);
        Optional<Usages.Usage> at = now == null ? Optional.empty() : JavaParameters.declaration(state, now);
        if (at.isEmpty()) {
            error(detailName + " is no longer in its file.");
            return;
        }
        leave();
        reveal.accept(at.get());
    }

    /** The panel's body over the rows as they are now; said gone once its parameter is. */
    private void refreshDetail() {
        if (panel == null) return;
        if (memberCard != null) {
            if (pick.isPresent()) {
                panel.show("This PC only", hintLabel("The bots it calls are set for This PC: pick This PC above."));
                return;
            }
            List<SharedGroups.Member> members = membersOf(memberCard);
            if (members.isEmpty()) {
                panel.show("Gone", hintLabel("This parameter is no longer in the bots it calls."));
                return;
            }
            String name = members.getFirst().declared().name();
            panel.show(name, new VBox(8, hintLabel(members.size() > 1
                    ? "One value for these bots, set each on its own:" : "Kept for this bot as the bot you run calls it."),
                    memberRows(members, Optional.empty())));
            return;
        }
        JavaParameter entry = find(detailClass, detailName);
        if (entry == null) {
            panel.show(detailName, hintLabel(detailName + " is gone. ↶ puts it back."));
            return;
        }
        Node detail = buildParamDetail(entry);
        Optional<SharedGroups.Group> shared = sharedOf(entry);
        if (shared.isPresent()) {
            // The editor above sets all of them; below, one bot set apart, or put back on its author's default.
            int count = shared.get().members().size();
            VBox block = new VBox(10, detail, new Separator(),
                    hintLabel("A change above sets all " + count + " bots. Or set one:"));
            Optional<JavaValue> mine = entry.row().value();
            if (shared.get().mixed() && mine.isPresent()) {
                // Mixed: the top's value as it stands is no change of the editor, so giving it to all is asked here.
                Button all = new Button("Give all " + count + " bots this value");
                all.setOnAction(e -> {
                    setShared(entry, shared.get(), mine.get());
                    redraw();
                });
                block.getChildren().add(all);
            }
            block.getChildren().add(memberRows(shared.get().members(), Optional.of(tree.top())));
            detail = block;
        }
        panel.show(entry.qualified(), detail);
    }

    // --- the bots it calls (plan params-variants phase 7, layout A) -------------------------------------------

    /** Reads the bot and the bots it calls off the UI thread, then redraws with their cards. */
    private void readTree() {
        treeReading = true;
        Thread.ofVirtual().name("parameters-tree").start(() -> {
            List<String> skipped = new ArrayList<>();
            List<SharedGroups.Bot> read;
            try {
                read = JavaParameters.tree(config, skipped);
            } catch (IOException | RuntimeException | LinkageError e) {
                read = List.of();
                skipped.add("The bots it calls were not read: " + e.getMessage());
            }
            List<SharedGroups.Bot> got = read;
            Platform.runLater(() -> {
                treeBots = got;
                treeStale = true;
                treeReading = false;
                treeSkipped.clear();
                treeSkipped.addAll(skipped);
                redraw();
            });
        });
    }

    /** The group {@code entry}'s card heads with the bots it calls; empty when the top's alone or an identity is picked. */
    private Optional<SharedGroups.Group> sharedOf(JavaParameter entry) {
        if (pick.isPresent()) return Optional.empty();
        return Optional.ofNullable(keys.get(entry.qualified())).flatMap(tree::shared);
    }

    /** The From id of {@code plugin}'s section: its folder segment, as {@link #fromOf} names it. */
    private static String segmentOf(Coordinate plugin) {
        return ManagedHolders.segment(new PluginCoordinate(plugin.groupId(), plugin.artifactId()));
    }

    /** {@code plugin}'s name as loaded here; its artifact id when not. */
    private static String pluginName(Coordinate plugin) {
        for (LoadedPlugin loaded : PluginHost.plugins()) {
            if (loaded.coordinate().groupId().equals(plugin.groupId())
                    && loaded.coordinate().artifactId().equals(plugin.artifactId())) {
                return loaded.name();
            }
        }
        return plugin.artifactId();
    }

    /** The side panel's card id of a split card, or of one called bot's own parameter. */
    private static String memberCardId(SharedGroups.Group split) {
        return "split|" + split.key() + "|" + split.shape();
    }

    private static String memberCardId(SharedGroups.Member own) {
        return "own|" + own.bot() + "|" + own.declared().key();
    }

    /** The members {@code id} names in the tree as it is now; empty when gone. */
    private List<SharedGroups.Member> membersOf(String id) {
        for (SharedGroups.Group split : tree.split()) {
            if (memberCardId(split).equals(id)) return split.members();
        }
        for (ParamCards.Called called : tree.called()) {
            for (SharedGroups.Member own : called.own()) {
                if (memberCardId(own).equals(id)) return List.of(own);
            }
        }
        return List.of();
    }

    /** The cards of {@code splits} the search leaves, each tagged with its bots and plugin version; empty when none. */
    private Optional<Node> splitGrid(List<SharedGroups.Group> splits) {
        FlowPane grid = new FlowPane(8, 8);
        grid.getStyleClass().add("param-card-grid");
        for (SharedGroups.Group split : splits) {
            if (split.members().stream().noneMatch(member -> ParamCards.finds(filter, member))) continue;
            SharedGroups.Member first = split.members().getFirst();
            Node value = split.mixed() ? styled("mixed · " + ParamCards.values(split), "param-card-mixed")
                    : new Label(first.java().orElse("—"));
            grid.getChildren().add(memberCard(memberCardId(split), first.declared().name(),
                    styled(ParamCards.tag(split, ParametersDialog::pluginName), "param-card-tag"), value));
        }
        return grid.getChildren().isEmpty() ? Optional.empty() : Optional.of(grid);
    }

    /** <i>Bots it calls</i>, folded: each called bot's own parameters, kept in this bot's values of it. */
    private Optional<Node> calledSection() {
        if (!treeReading && tree.called().isEmpty() && treeSkipped.isEmpty()) return Optional.empty();
        if (!filter.from().equals(From.ALL)) return Optional.empty();
        VBox body = new VBox(6);
        if (treeReading) body.getChildren().add(hintLabel("Reading the bots it calls…"));
        for (String why : treeSkipped) body.getChildren().add(hintLabel(why));
        // Their values are this PC's: an account's values are the bot's own cards only.
        if (pick.isPresent()) {
            body.getChildren().add(hintLabel("The bots it calls are set for This PC: pick This PC above."));
        }
        for (ParamCards.Called called : pick.isPresent() ? List.<ParamCards.Called>of() : tree.called()) {
            Label heading = new Label(ParamCards.heading(called));
            heading.getStyleClass().add("param-group-heading");
            body.getChildren().add(heading);
            FlowPane grid = new FlowPane(8, 8);
            grid.getStyleClass().add("param-card-grid");
            for (SharedGroups.Member own : called.own()) {
                if (!ParamCards.finds(filter, own)) continue;
                grid.getChildren().add(memberCard(memberCardId(own), own.declared().name(), null,
                        new Label(own.java().orElse("—"))));
            }
            body.getChildren().add(!grid.getChildren().isEmpty() ? grid
                    : hintLabel(called.own().isEmpty() ? "Nothing of its own: it runs on the plugin cards above."
                    : "None matches the search."));
        }
        TitledPane section = new TitledPane(treeReading ? "Bots it calls" : ParamCards.calledTitle(tree), body);
        section.setExpanded(calledOpen);
        section.expandedProperty().addListener((o, was, is) -> calledOpen = is);
        return Optional.of(section);
    }

    /** A card of bots of the tree: its name, an optional tag, its value. Click to edit them in the side panel. */
    private Node memberCard(String id, String name, Node tag, Node value) {
        Label title = new Label(name);
        title.getStyleClass().add("param-card-name");
        VBox card = new VBox(3, title);
        if (tag != null) card.getChildren().add(tag);
        card.getChildren().add(value);
        card.getStyleClass().add("param-card");
        if (id.equals(memberCard)) card.getStyleClass().add("param-card-picked");
        card.setPrefWidth(CARD_WIDTH);
        card.setFocusTraversable(true);
        card.setOnMouseClicked(e -> {
            card.requestFocus();
            openMembers(id);
        });
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) openMembers(id);
        });
        return card;
    }

    /**
     * A row per member of {@code members} but {@code skip}: its bot, its Java (the user's own typing, written on Enter
     * or on leaving the field) and <i>Default</i>, back on its author's value.
     */
    private Node memberRows(List<SharedGroups.Member> members, Optional<Coordinate> skip) {
        VBox rowsBox = new VBox(8);
        for (SharedGroups.Member member : members) {
            if (skip.filter(member.bot()::equals).isPresent()) continue;
            String version = member.version().isEmpty() ? "" : " " + member.version();
            Label bot = new Label(member.bot().artifactId() + version
                    + (member.body().isEmpty() ? " · its author's default" : ""));
            bot.getStyleClass().add("param-card-bots");
            TextField java = new TextField(member.java().orElse(""));
            // Written once: the redraw after it drops this field, whose focus loss would otherwise write it again.
            boolean[] written = {false};
            Runnable write = () -> {
                String typed = java.getText().strip();
                if (written[0] || typed.isEmpty() || member.java().filter(typed::equals).isPresent()) return;
                Optional<String> refused = written(() -> member.set(typed, "Set " + member.declared().name() + " for "
                        + member.bot().artifactId()));
                panel.say(refused.orElse(""));
                written[0] = refused.isEmpty();
                treeStale = true;
                if (written[0]) Platform.runLater(this::redraw);
            };
            java.setOnAction(e -> write.run());
            java.focusedProperty().addListener((o, was, is) -> {
                if (!is) write.run();
            });
            Button reset = new Button("Default");
            reset.setTooltip(new Tooltip("Back on its author's value"));
            reset.setDisable(member.body().isEmpty());
            reset.setOnAction(e -> {
                Optional<String> refused = written(() -> member.follow("Put " + member.declared().name() + " of "
                        + member.bot().artifactId() + " back on its default"));
                panel.say(refused.orElse(""));
                treeStale = true;
                redraw();
            });
            HBox.setHgrow(java, Priority.ALWAYS);
            rowsBox.getChildren().add(new VBox(2, bot, new HBox(6, java, reset)));
        }
        return rowsBox;
    }

    private static Label styled(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(true);
        return label;
    }

    /** One parameter's editor: what it is called, what it holds, what it is for, when it changes. */
    private Node buildParamDetail(JavaParameter entry) {
        ParameterRow v = entry.row();
        // A plugin's parameter (2026-10-11): its name, type, note and audience are the plugin's, which the bot's code
        // reads by name; only its value is the user's.
        boolean mine = !entry.declaredByPlugin();
        // A group's parameter (2026-11-04) keeps its type here; its name (a rename rule keeps its value on every
        // copy), value, note and when it changes are edited, and the menu sets its starting value.
        boolean declarable = mine && !entry.group();
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);

        Node name;
        if (mine) {
            TextField field = new TextField(v.name());
            field.focusedProperty().addListener((o, was, is) -> {
                if (!is) commitRename(entry, field);
            });
            field.setOnAction(e -> {
                commitRename(entry, field);
                e.consume();   // Enter commits the name here and goes no further
            });
            name = field;
        } else {
            Label label = new Label(v.name());
            label.getStyleClass().add("param-card-name");
            name = label;
        }

        // The type is the whole rule about the value (2026-10-29): no choices and no range beside it.
        ValueGrammar grammar = PluginHost.grammar();
        Node type;
        if (declarable) {
            TypeChooser picker = typeChooser();
            picker.setType(entry.form());
            picker.setPrefWidth(180);
            picker.typeProperty().addListener((o, was, is) -> {
                if (is == null || is.equals(entry.form())) return;
                retype(entry, is);
            });
            type = picker;
        } else {
            type = new Label(ValueTypes.shownName(entry.form()));
        }

        // The panel is narrow: the name gives its width to the buttons, and the type and the two-sided bar have a line
        // each, or the bar's two sides are cut to "...".
        HBox head = new HBox(8, name);
        HBox.setHgrow(name, Priority.ALWAYS);
        if (entry.group()) head.getChildren().add(rowMenu(entry));
        HBox typed = new HBox(8, type);
        typed.setAlignment(Pos.CENTER_LEFT);
        if (declarable) {
            ClockSwitch.other(entry.form()).filter(grammar::known)
                    .ifPresent(other -> typed.getChildren().add(clockBar(entry)));
        }
        if (mine) {
            Button drop = new Button("✕");
            drop.getStyleClass().add("row-icon-button");
            drop.setTooltip(new Tooltip("Remove this parameter. The declaration goes; the places your bot reads it "
                    + "are left alone and stop compiling, which is where you decide what they should say."));
            drop.setOnAction(e -> removeParameter(entry));
            head.getChildren().add(drop);
        }
        head.setAlignment(Pos.CENTER_LEFT);
        if (name instanceof Region region) region.setMaxWidth(Double.MAX_VALUE);
        grid.add(head, 0, 0, 2, 1);
        grid.add(typed, 0, 1, 2, 1);

        int row = 2;
        if (entry.group()) grid.add(changedBar(entry, mine), 0, row++, 2, 1);
        if (!mine) {
            // Said in the editor, not only in a tooltip: every greyed part of it follows from this one fact.
            grid.add(hintLabel("🔒 Declared by a plugin: only its value is yours. " + entry.owner()), 0, row, 2, 1);
            row++;
        }
        grid.add(new Label("Group"), 0, row);
        grid.add(hintLabel(entry.className()), 1, row);
        row++;

        grid.add(new Label("Value"), 0, row);
        Node widget = valueCell(entry);
        grid.add(widget, 1, row);
        GridPane.setHgrow(widget, Priority.ALWAYS);
        row++;

        Node note;
        if (mine) {
            TextField description = new TextField(v.description());
            description.setPromptText("what this is for (shown as a tooltip, and to the user)");
            // On focus loss rather than per keystroke: every letter would otherwise rewrite the source file.
            description.focusedProperty().addListener((o, was, is) -> {
                if (is || description.getText().equals(entry.row().description())) return;
                edit(entry, "the note", current -> current.toBuilder().description(description.getText()).build());
            });
            note = description;
        } else {
            note = hintLabel(v.description());
        }
        grid.add(new Label("Note"), 0, row);
        grid.add(note, 1, row);
        GridPane.setHgrow(note, Priority.ALWAYS);
        row++;
        // No audience since 2026-11-22: the Runner lists every editable parameter, so there is no tick to show.
        Optional<Node> pool = poolSection(entry);
        if (pool.isPresent()) grid.add(pool.get(), 0, row, 2, 1);
        return grid;
    }

    // --- the popover's pool: several runs (2026-11-16, mockup 6A) ------------------------------------------------

    /**
     * The popover's part on several runs: a plugin's pool said read-only, the bot's own edited in plain words, an
     * offer to add one on a parameter of the bot's own groups, and nothing on an old field.
     */
    private Optional<Node> poolSection(JavaParameter entry) {
        String plugin = entry.group() ? pluginPools.get(entry.managedId()) : null;
        if (plugin != null) {
            return Optional.of(poolBand(hintLabel(PoolCards.pluginStrip(plugin)
                    + ". How it deals is the plugin's; the value above is the one a single run uses.")));
        }
        if (entry.declaredByPlugin() || !entry.group()) return Optional.empty();
        Optional<PoolReader.Reading> reading = ownPool(entry);
        if (reading.isEmpty()) {
            Button add = new Button("+ Add a pool for several runs");
            add.setTooltip(new Tooltip("Several runs at once are each dealt one value from a pool. It starts with this"
                    + " value; list the others there."));
            add.setOnAction(e -> putPool(freshPool(entry)));
            return Optional.of(poolBand(add));
        }
        Optional<PoolEdits.Shape> shape = PoolEdits.Shape.of(reading.get());
        if (shape.isEmpty()) return Optional.of(poolBand(hintLabel(PoolCards.unread(reading.get().problem()))));
        if (!JavaPools.editable(config, reading.get())) {
            return Optional.of(poolBand(hintLabel(PoolCards.strip(shape.get()) + " — in "
                    + reading.get().group() + ", changed in code only.")));
        }
        return Optional.of(poolEditor(entry, shape.get()));
    }

    /** The pool's settings, each written as it changes; the Java they write, small, under them. */
    private Node poolEditor(JavaParameter entry, PoolEdits.Shape pool) {
        Label title = new Label("Several runs: a pool");
        title.getStyleClass().add("param-card-name");
        Button remove = new Button("Remove the pool");
        remove.getStyleClass().add("row-icon-button");
        remove.setTooltip(new Tooltip("Every run uses the value above again."));
        remove.setOnAction(e -> {
            // Let go of the elements' reader first: the redraw would otherwise write what was typed back.
            poolElements = null;
            JavaPools.remove(config, state, pool.group(), pool.name());
            reload();
            redraw();
        });
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, title, spacer, remove);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox band = new VBox(6, head, hintLabel((pool.take() > 0 ? "Each run is dealt " + pool.take()
                : "Each run is dealt one") + " of these; the value above is used by a single run."));

        Type listed = ValueTypes.listOf(pool.element());
        List<JavaValue> held = pool.elements().stream().flatMap(source -> JavaValue.parse(source).stream()).toList();
        ValueEditors.Editor elements = ParamValueWidgets.valueEditor(listed,
                ValueWire.compose(listed, held).map(JavaValue::written), config, docs, records);
        elements.node().setDisable(pool.all());
        // The pool with what is typed in its elements now: a setting changed builds on it, so nothing typed is lost.
        Supplier<PoolEdits.Shape> typed = () -> {
            Optional<JavaValue> value = pool.all() ? Optional.empty() : elements.read().get();
            if (value.isEmpty()) return pool;
            List<String> sources = new ArrayList<>();
            List<Name> imports = new ArrayList<>();
            for (ValueGrammar.Part part : ValueWire.partsOrNone(listed, value.get().written())) {
                JavaValue element = JavaValue.kept(part.written());
                sources.add(element.source());
                imports.addAll(element.imports());
            }
            return sources.equals(pool.elements()) ? pool : pool.withElements(sources, imports);
        };
        // Read when the window records what was typed (flushValues), as the value cells are.
        poolElements = () -> {
            PoolEdits.Shape now = typed.get();
            if (!now.equals(pool)) putPool(now);
        };
        if (PoolCards.offersAll(pool)) {
            CheckBox all = new CheckBox("All, new ones included");
            all.setSelected(pool.all());
            all.setOnAction(e -> putPool(typed.get().withAll(all.isSelected())));
            band.getChildren().add(all);
        }
        band.getChildren().add(elements.node());

        GridPane settings = new GridPane();
        settings.setHgap(8);
        settings.setVgap(6);
        int row = 0;
        if (PoolCards.isList(pool.parameter()) && pool.take() > 0) {
            int most = pool.all() || pool.elements().isEmpty() ? 99 : pool.elements().size();
            settings.add(new Label("Each run takes"), 0, row);
            settings.add(count(pool.take(), most, n -> putPool(typed.get().withTake(n)), ""), 1, row++);
        }
        settings.add(new Label("Runs sharing one"), 0, row);
        settings.add(count(pool.each(), 99, n -> putPool(typed.get().withEach(n)), "at once"), 1, row++);
        ToggleGroup first = new ToggleGroup();
        RadioButton last = new RadioButton("The one it had last time");
        RadioButton least = new RadioButton("The least recently used");
        last.setToggleGroup(first);
        least.setToggleGroup(first);
        (pool.rotates() ? least : last).setSelected(true);
        last.setOnAction(e -> putPool(typed.get().withRotates(false)));
        least.setOnAction(e -> putPool(typed.get().withRotates(true)));
        settings.add(new Label("Which one first"), 0, row);
        settings.add(new VBox(4, last, least), 1, row);
        band.getChildren().add(settings);

        PoolEdits.shown(pool).ifPresent(java -> {
            Label line = new Label(java);
            line.getStyleClass().addAll("dialog-hint-text", "param-pool-java");
            line.setWrapText(true);
            band.getChildren().add(line);
        });
        band.getStyleClass().add("param-pool-section");
        return band;
    }

    /** A whole number from one to {@code most}, written when it changes; {@code unit} beside it. */
    private static Node count(int value, int most, Consumer<Integer> changed, String unit) {
        Spinner<Integer> spinner = new Spinner<>(1, Math.max(1, most), Math.max(1, Math.min(value, most)));
        spinner.setEditable(true);
        spinner.setPrefWidth(70);
        spinner.valueProperty().addListener((o, was, is) -> {
            if (is != null && !is.equals(was)) changed.accept(is);
        });
        HBox box = new HBox(6, spinner);
        if (!unit.isEmpty()) box.getChildren().add(hintLabel(unit));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Node poolBand(Node content) {
        VBox band = new VBox(6, content);
        band.getStyleClass().add("param-pool-section");
        return band;
    }

    /**
     * A new pool for {@code entry}, holding its value: one element of its type, or, for a list, its list's elements,
     * each run taking as many.
     */
    private PoolEdits.Shape freshPool(JavaParameter entry) {
        Optional<Type> element = PoolCards.listElement(entry.form());
        List<String> sources = new ArrayList<>();
        List<Name> imports = new ArrayList<>();
        entry.row().value().ifPresent(value -> {
            List<JavaValue> parts = element.isEmpty() ? List.of(value) : ValueWire.partsOrNone(entry.form(),
                    value.written()).stream().map(part -> JavaValue.kept(part.written())).toList();
            for (JavaValue part : parts) {
                sources.add(part.source());
                imports.addAll(part.imports());
            }
        });
        return new PoolEdits.Shape(JavaPools.groupFor(entry.className()), entry.name(), entry.className(),
                entry.name(), entry.form(), element.orElse(entry.form()), false, sources, imports,
                element.isPresent() ? Math.max(1, sources.size()) : 0, 1, false);
    }

    /** Writes {@code pool} into both copies and redraws over what the sources hold now. */
    private void putPool(PoolEdits.Shape pool) {
        poolElements = null;
        JavaPools.put(config, state, pool);
        reload();
        redraw();
    }

    /** The bot's pool filling {@code entry}, a parameter of the bot's own groups; none for a plugin's. */
    private Optional<PoolReader.Reading> ownPool(JavaParameter entry) {
        return entry.group() && pluginPools.containsKey(entry.managedId()) ? Optional.empty()
                : JavaPools.filling(config, pools, entry.className(), entry.name());
    }

    /**
     * The value cell: the type's own editor — the same one the canvas uses, a plugin's included — or, for a value
     * this window cannot rewrite, the expression exactly as its author wrote it and why. A value the bot writes during
     * a run is one: read-only here (the user's call, 2026-11-05); Forget sets it back.
     */
    private Node valueCell(JavaParameter entry) {
        Optional<String> notHere = notPerIdentity(entry);
        if (notHere.isPresent()) {
            Label value = new Label(entry.row().valueText());
            Label why = new Label(notHere.get());
            why.getStyleClass().add("dialog-hint-text");
            why.setWrapText(true);
            return new VBox(2, value, why);
        }
        if (entry.editable()) {
            return ParamValueWidgets.build(entry.className(), entry.row(), entry.form(), config, docs, records,
                    offered.getOrDefault(entry.qualified(), List.of()), valueEditors);
        }
        Label written = new Label(entry.initializer());
        written.getStyleClass().add("dialog-hint-text");
        written.setTooltip(new Tooltip("Shown as written, not editable here: " + entry.note()));
        Label why = new Label(entry.note());
        why.getStyleClass().add("dialog-hint-text");
        why.setWrapText(true);
        return new VBox(2, written, why);
    }

    /**
     * <b>Outside a run | During a run</b> (layout-v3): when a group's parameter changes. During a run the bot writes
     * it and the value cell is read-only. A plugin's is shown, not switched.
     */
    private Node changedBar(JavaParameter entry, boolean mine) {
        ToggleGroup group = new ToggleGroup();
        HBox bar = new HBox();
        bar.getStyleClass().add("choice-mode-bar");
        Param.Changes[] sides = Param.Changes.values();
        for (int i = 0; i < sides.length; i++) {
            Param.Changes side = sides[i];
            ToggleButton button = new ToggleButton(side.displayName());
            button.setToggleGroup(group);
            button.setSelected(entry.row().changes() == side);
            // A fact's group is the run's whole (@Facts): it changes during a run, never switched here.
            button.setDisable(!mine || RunWritten.declaredIn(entry.file()));
            button.getStyleClass().add(i == 0 ? "choice-mode-first" : "choice-mode-last");
            button.setTooltip(new Tooltip(side == Param.Changes.DURING_RUN
                    ? "The bot writes it during a run; here it is read-only."
                    : "You set it here; the bot only reads it."));
            button.setOnAction(e -> {
                if (entry.row().changes() == side) {
                    button.setSelected(true);
                    return;
                }
                edit(entry, "when it changes", current -> current.toBuilder().changes(side).build());
            });
            bar.getChildren().add(button);
        }
        return bar;
    }

    /**
     * The values on this PC that no parameter takes any more (spec {@code 2026-12-04-params-variants-design.md}
     * § Orphans): each with why, and <i>Match to…</i> a parameter of the bot's or <i>Discard</i>. Never dropped by
     * itself.
     */
    private Node orphanStrip() {
        VBox strip = new VBox(4);
        strip.getStyleClass().add("param-orphans");
        int n = orphans.size();
        strip.getChildren().add(hintLabel(n + (n == 1 ? " value" : " values") + " you set on this PC "
                + (n == 1 ? "matches" : "match") + " no parameter now. Match each to a parameter, or discard it."));
        for (BotValues.Orphan orphan : orphans) {
            Label what = new Label(orphan.method() + " = " + shortened(orphan.java()) + "  ("
                    + (orphan.reason() == BotValues.Reason.SHAPE ? "its type changed" : "its parameter is gone")
                    + ")");
            MenuButton match = new MenuButton("Match to…");
            for (JavaParameter entry : rows) {
                if (!entry.group()) continue;
                MenuItem to = new MenuItem(entry.qualified());
                to.setOnAction(e -> change("matching " + orphan.method() + " to " + entry.name(), () -> {
                    Optional<String> refused = mine(() -> JavaParameters.matchOrphan(config, state, orphan, entry));
                    error(refused.orElse(""));
                    reload();
                    redraw();
                }));
                match.getItems().add(to);
            }
            Button discard = new Button("Discard");
            discard.setOnAction(e -> change("discarding " + orphan.method(), () -> {
                error(mine(() -> JavaParameters.discardOrphan(config, state, orphan)).orElse(""));
                reload();
                redraw();
            }));
            HBox row = new HBox(8, what, match, discard);
            row.setAlignment(Pos.CENTER_LEFT);
            strip.getChildren().add(row);
        }
        return strip;
    }

    /** A group parameter's menu: make this computer's value the one the bot ships with, or go back to that one. */
    private Node rowMenu(JavaParameter entry) {
        MenuItem starting = new MenuItem("Make this the starting value");
        starting.setOnAction(e -> change("making " + entry.name() + "'s value its starting one", () -> {
            flushValues();
            JavaParameter now = find(entry.className(), entry.name());
            if (pick.isPresent()) {
                error("Make this the starting value from This PC's values: an account's value is its own.");
                return;
            }
            if (!JavaParameters.makeStarting(config, state, now == null ? entry : now)) {
                error(entry.name() + " already starts at this value.");
                return;
            }
            error("");
        }));
        MenuItem forget = new MenuItem("Forget (back to its starting value)");
        forget.setOnAction(e -> change("forgetting " + entry.name(), () -> {
            if (mine(() -> JavaParameters.forget(config, state, entry)).isEmpty()) {
                error(entry.name() + " could not be found. It may have been changed in the meantime.");
                return;
            }
            error("");
            reload();
            redraw();
        }));
        MenuButton menu = new MenuButton("⋯", null, starting, forget);
        menu.getStyleClass().add("row-icon-button");
        menu.setTooltip(new Tooltip("Its starting value: what a fresh copy of the bot begins with."));
        return menu;
    }

    /** The chooser every type on this window is picked with: what a picker can write, and the bot's records. */
    private TypeChooser typeChooser() {
        return new TypeChooser(() -> TypeCatalog.current(TypeCatalog.Purpose.VALUE, records));
    }

    /** A value this window may show but not change — a plugin's note, a group's name. */
    private static Label hintLabel(String text) {
        Label label = new Label(text == null || text.isBlank() ? "—" : text);
        label.getStyleClass().add("dialog-hint-text");
        label.setWrapText(true);
        return label;
    }

    /**
     * Removes a parameter's declaration — or, while the bot still uses it, says where and removes nothing.
     *
     * <p>The uses are not rewritten behind the user's back: what one should become is a judgement, so they are the
     * user's to change, exactly as a function still called cannot be deleted. What the refusal may offer is the one
     * rewrite that is no judgement at all, the parameter's own constant written where it was read (2026-09-27).
     */
    private void removeParameter(JavaParameter entry) {
        change("removing " + entry.row().name(), () -> {
            if (JavaParameters.remove(config, state, entry) instanceof JavaParameters.Outcome.Refused refused) {
                refuse(entry.row().name() + " wasn't removed", refused);
                return;
            }
            error("");
            reload();
            redraw();
        });
    }

    /**
     * <b>Local | UTC</b> beside a time of day's type: the other one retypes the field between {@code LocalTime} and
     * {@code OffsetTime} and keeps the clock reading ({@link ClockSwitch}).
     */
    private Node clockBar(JavaParameter entry) {
        boolean local = entry.form() == java.time.LocalTime.class;
        ToggleGroup group = new ToggleGroup();
        HBox bar = new HBox();
        bar.getStyleClass().add("choice-mode-bar");
        String[][] sides = {{"Local", "This computer's clock, wherever the bot runs."},
                {"UTC", "A time at an offset from UTC — the same moment everywhere, like a game's daily reset."}};
        for (int i = 0; i < sides.length; i++) {
            boolean isLocal = i == 0;
            ToggleButton button = new ToggleButton(sides[i][0]);
            button.setToggleGroup(group);
            button.setSelected(isLocal == local);
            button.getStyleClass().add(isLocal ? "choice-mode-first" : "choice-mode-last");
            button.setTooltip(new Tooltip(sides[i][1] + " Switching keeps the hours and minutes."));
            button.setOnAction(e -> {
                button.setSelected(true);
                if (isLocal == local) return;
                change("the clock of " + entry.row().name(), () -> {
                    JavaParameter held = find(entry.className(), entry.row().name());
                    if (held == null || ClockSwitch.flip(config, state, held, PluginHost.grammar()).isEmpty()) {
                        error("“" + entry.row().name() + "” could not be switched.");
                    }
                    reload();
                    redraw();
                });
            });
            bar.getChildren().add(button);
        }
        return bar;
    }

    /**
     * Retypes {@code entry} to {@code form}. The value is reset to the new type's fresh one: a value written for one
     * type is not a value of another, and carrying it across would leave a bot that does not compile.
     */
    private void retype(JavaParameter entry, Type form) {
        edit(entry, "the type", UnaryOperator.identity(), null, form);
    }

    // --- bottom: + New group… and the add bar --------------------------------------------------------------------

    /**
     * <i>+ New group…</i>, then a new parameter's name, type and group. A parameter Studio adds changes during a run
     * (2026-11-05, the user's call). A plugin's group takes none: its parameters are the plugin's.
     */
    private Node buildAddRow() {
        Button newGroup = new Button("+ New group…");
        newGroup.setTooltip(new Tooltip("A group of parameters, which is their category: params/bot/<Name>.java."));
        newGroup.setOnAction(e -> askNewGroup());

        TextField name = new TextField();
        name.setPromptText("parameter name");
        HBox.setHgrow(name, Priority.ALWAYS);
        TypeChooser type = typeChooser();
        type.setType(String.class);
        type.setPrefWidth(160);
        Button add = new Button("Add parameter");
        add.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        intoPicker.valueProperty().addListener((o, was, is) -> {
            if (is != null) selectedClass = is;
        });
        intoPicker.setTooltip(new Tooltip("Which of your groups the parameter is declared in."));

        Runnable addParameter = () -> {
            String candidate = name.getText() == null ? "" : name.getText().trim();
            if (!isValidIdentifier(candidate)) {
                error("Enter a valid name (letters, digits, _; not starting with a digit).");
                return;
            }
            // A bot not open, without the contract yet: its first parameter is added in its editor, which declares it.
            if (libraries == null && addInEditor != null && !hasContract.getAsBoolean()) {
                addInEditor.run();
                return;
            }
            change("adding " + candidate, () -> {
                boolean fresh = !JavaParameters.classes(config, state).contains(selectedClass)
                        && !JavaParameters.ownGroups(config).contains(selectedClass);
                Type form = type.type();
                if (PluginHost.grammar().freshSpelling(form).isEmpty()) {
                    error("“" + candidate + "” was not written: its type has no blank value to put in the starting"
                            + " copy, which is published.");
                    return;
                }
                Optional<ParameterRow> stored = JavaParameters.add(config, state, selectedClass, candidate,
                        form, PluginHost.grammar().freshSpelling(form).orElse(null), "",
                        Param.Changes.DURING_RUN);  // a bot parameter Studio adds changes during a run, 2026-11-05
                if (stored.isEmpty()) {
                    error("“" + candidate + "” was not written — " + selectedClass + " may already declare "
                            + "a parameter of that name, or no installed plugin declares this type.");
                    return;
                }
                // After the parameter, not before: a name refused above must not cost the project a dependency.
                boolean declared = libraries != null && libraries.ensureContract();
                String created = fresh ? "Created " + selectedClass + ".java for it." : "";
                error(declared ? (created + " Added botmaker-studio-api to pom.xml for @Param.").trim() : created);
                name.clear();
                reload();
                redraw();
            });
        };
        add.setOnAction(e -> addParameter.run());
        name.setOnAction(e -> {
            addParameter.run();
            e.consume();
        });

        HBox row = new HBox(6, newGroup, new Separator(Orientation.VERTICAL), new Label("New"), name, type,
                intoPicker, add);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(10, 10, 0, 10));
        return row;
    }

    /** The add bar's groups: the bot's own, an empty one too; {@code Parameters} while it has none. */
    private void refreshGroups() {
        Set<String> groups = new LinkedHashSet<>(JavaParameters.ownClasses(config, state));
        groups.addAll(JavaParameters.ownGroups(config));
        if (groups.isEmpty()) groups.add(JavaParameters.DEFAULT_CLASS);
        List<String> choices = List.copyOf(groups);
        String keep = choices.contains(selectedClass) ? selectedClass : choices.getFirst();
        if (!intoPicker.getItems().equals(choices)) intoPicker.getItems().setAll(choices);
        intoPicker.setValue(keep);
        selectedClass = keep;
    }

    /** Asks for a group's name and writes it; the add bar then adds into it. */
    private void askNewGroup() {
        TextInputDialog ask = new TextInputDialog();
        ThemedWindows.apply(ask);
        ask.initOwner(window());
        ask.setTitle("New group");
        ask.setHeaderText("A group of parameters, in params/bot/");
        ask.setContentText("Name:");
        ask.showAndWait().map(String::strip).filter(text -> !text.isEmpty()).ifPresent(this::createGroup);
    }

    /** Writes the group {@code name} and makes it the add bar's; says why when nothing was written. */
    void createGroup(String name) {
        Optional<String> refused = JavaParameters.newGroup(config, state, name);
        if (refused.isPresent()) {
            error(refused.get());
            return;
        }
        error("Created " + name + ".java.");
        selectedClass = name;
        reload();
        redraw();
    }

    // --- declaring, which is every change but a value ---------------------------------------------------------

    /**
     * Whether {@code s} can be written into Java as-is — a parameter's name reaches a bot's source as a method or a
     * field, so a name this refuses is a name nobody could read back.
     */
    private static boolean isValidIdentifier(String s) {
        if (s == null || s.isEmpty() || !Character.isJavaIdentifierStart(s.charAt(0))) return false;
        for (int i = 1; i < s.length(); i++) {
            if (!Character.isJavaIdentifierPart(s.charAt(i))) return false;
        }
        return true;
    }

    private void commitRename(JavaParameter entry, TextField field) {
        // The redraw a rename makes takes the old name field off the screen, whose focus loss lands here again with
        // the row as it was: that is no second rename, nor is one of a row that is no longer there.
        if (renaming || find(entry.className(), entry.row().name()) == null) return;
        String candidate = field.getText() == null ? "" : field.getText().trim();
        if (candidate.equals(entry.row().name())) return;
        if (!isValidIdentifier(candidate)) {
            error("Invalid parameter name — reverted.");
            field.setText(entry.row().name());
            return;
        }
        error("");
        // The popover follows the parameter to its new name; it goes back if nothing was written.
        boolean followed = entry.is(detailClass, detailName);
        if (followed) detailName = candidate;
        boolean stored;
        renaming = true;
        try {
            stored = edit(entry, "the name", UnaryOperator.identity(), candidate);
        } finally {
            renaming = false;
        }
        if (!stored) {
            if (followed) {
                detailName = entry.row().name();
                refreshDetail();
            }
            error("“" + candidate + "” was not written — the group may already declare a parameter of that name.");
            field.setText(entry.row().name());
        }
    }

    /**
     * Declares {@code change} applied to the row {@code entry} names, and redraws.
     *
     * <p><b>By the pair, and the change is a function, not a finished record.</b> Flushing the on-screen widgets
     * first replaces the row a control captured when it was built, so looking it up by equality found nothing; and a
     * pre-built row would carry the stale value back in with it, undoing the flush it was queued behind.
     */
    private void edit(JavaParameter entry, String what, UnaryOperator<ParameterRow> change) {
        edit(entry, what, change, null);
    }

    /** The same, optionally renaming to {@code newName}. Answers whether the sources stored anything. */
    private boolean edit(JavaParameter entry, String what, UnaryOperator<ParameterRow> change, String newName) {
        return edit(entry, what, change, newName, null);
    }

    /** The same, optionally retyping to {@code newForm} as well. */
    private boolean edit(JavaParameter entry, String what, UnaryOperator<ParameterRow> change, String newName,
                         Type newForm) {
        boolean[] stored = {false};
        change(what + " of " + entry.row().name(), () -> stored[0] = declare(entry, current -> {
            ParameterRow changed = change.apply(current);
            return newName == null ? changed : rename(changed, newName);
        }, newForm));
        return stored[0];
    }

    /**
     * One row, as the source reads it back after the change — or {@code false} when nothing was written. The
     * parameter is looked up again rather than trusted: an earlier edit in the same gesture may have moved it, and an
     * undo replaying an old snapshot lands here too. {@code newForm} is null for an edit that keeps the type.
     */
    private boolean declare(JavaParameter entry, UnaryOperator<ParameterRow> change, Type newForm) {
        JavaParameter held = find(entry.className(), entry.row().name());
        if (held == null) return false;
        ParameterRow wanted = change.apply(held.row());
        JavaParameters.Outcome outcome = mine(() -> JavaParameters.declare(config, state, held, wanted,
                newForm == null ? held.form() : newForm));
        if (outcome instanceof JavaParameters.Outcome.Refused refused) {
            refuse(held.row().name() + " wasn't changed", refused);
        }
        // A change written answers what was said about the last one refused.
        if (outcome.stored().isPresent()) error("");
        reload();
        redraw();
        return outcome.stored().isPresent();
    }

    private static ParameterRow rename(ParameterRow row, String name) {
        return ParameterRow.named(name, row.typeName())
                .value(row.value())
                .description(row.description())
                .category(row.category())
                .changes(row.changes())
                .build();
    }

    /**
     * One recorded step: whatever was typed and not yet recorded becomes its own step first, then {@code body} runs
     * and becomes the next one. The editors are dropped between them: a redraw must not flush the old type's widget
     * onto the new type's default.
     */
    private void change(String label, Runnable body) {
        commitPending("the value you typed");
        valueEditors.clear();
        body.run();
        commitPending(label);
    }

    /**
     * Records everything the rows have picked up since the last step, under {@code label} — and does nothing at all
     * when they have picked up nothing, which is what makes it safe to call on a timer.
     */
    private void commitPending(String label) {
        flushValues();
        List<JavaParameter> now = List.copyOf(rows);
        if (now.equals(committed)) return;
        history.record(label, committed, now);
        committed = now;
    }

    /**
     * Puts a snapshot back: ↶ and ↷ land here.
     *
     * <p><b>An undo is replayed as edits, because this window stores nothing.</b> Every row of the snapshot is put
     * back the way the edit that made it would have been made, and a parameter the snapshot does not hold is removed.
     * One the snapshot holds and the project does not is written back in full, which is how ↶ after a delete and ↷
     * after an add both land.
     */
    private void restore(List<JavaParameter> snapshot) {
        valueEditors.clear();
        // A rename first, as a rename: one parameter the snapshot lacks and one it holds that the project lacks, in
        // the same class, are the two ends of it. Replayed as a remove and an add it would be refused whenever the bot
        // uses it, and would lose every use's name even when it was not.
        for (JavaParameter extra : List.copyOf(rows)) {
            if (snapshot.stream().anyMatch(kept -> kept.is(extra.className(), extra.row().name()))) continue;
            List<JavaParameter> extras = rows.stream().filter(e -> e.className().equals(extra.className())
                    && snapshot.stream().noneMatch(kept -> kept.is(e.className(), e.row().name()))).toList();
            List<JavaParameter> missing = snapshot.stream().filter(kept -> kept.className().equals(extra.className())
                    && find(kept.className(), kept.row().name()) == null).toList();
            if (extras.size() == 1 && missing.size() == 1) {
                // The side panel follows its parameter back to the name it had.
                if (extra.is(detailClass, detailName)) detailName = missing.getFirst().row().name();
                mine(() -> JavaParameters.declare(config, state, extra, missing.getFirst().row(), missing.getFirst().form()));
                reload();
            }
        }
        for (JavaParameter entry : List.copyOf(rows)) {
            if (snapshot.stream().noneMatch(kept -> kept.is(entry.className(), entry.row().name()))) {
                JavaParameters.remove(config, state, entry);
            }
        }
        for (JavaParameter entry : snapshot) {
            ParameterRow row = entry.row();
            JavaParameter held = find(entry.className(), row.name());
            if (held == null) {
                // The snapshot's value is Java this file held, so it goes back as that expression, kept.
                JavaParameters.add(config, state, entry.className(), row.name(), entry.form(),
                        row.value().orElse(null), row.description(), row.changes());
                held = find(entry.className(), row.name());
            }
            if (held == null) continue;
            JavaParameter restored = held;
            mine(() -> JavaParameters.declare(config, state, restored, row, entry.form()));
            reload();
        }
        reload();
        committed = List.copyOf(rows);
        redraw();
    }

    /**
     * The parameter called {@code name} in the class {@code group}, or null. The pair, not the name: two groups may
     * both declare a {@code timeout}.
     */
    private JavaParameter find(String group, String name) {
        for (JavaParameter entry : rows) {
            if (entry.is(group, name)) return entry;
        }
        return null;
    }

    /** Hands the on-screen value widgets' values to the sources they were read from. */
    private void flushValues() {
        written(() -> {
            flushParameterValues();
            // After the value cells: a pool written redraws, which rebuilds them (and putPool lets go of this reader).
            if (poolElements != null) poolElements.run();
            return null;
        });
    }

    /** Runs {@code write}, this window's own: no news to its {@link #tick()}, while one made elsewhere before still is. */
    private <T> T written(Supplier<T> write) {
        boolean upToDate = writtenNow().equals(seen);
        T answer = write.get();
        if (upToDate) seen = writtenNow();
        return answer;
    }

    /** When each of the bot's kept values was last written; empty for a bot that keeps none. */
    private Map<Path, FileTime> writtenNow() {
        return kept.map(BotValues::writtenAt).orElse(Map.of());
    }

    /**
     * The slow tick: records what was typed, then shows a value set elsewhere (a phone, an assistant, another window)
     * since the last reading, as a step ↶ takes back. It waits while a field is being typed in, which the redraw would
     * replace.
     */
    private void tick() {
        commitPending("the value you typed");
        if (typing() || writtenNow().equals(seen)) return;
        // Drawn with the value before: none of them may be read back over the new one.
        valueEditors.clear();
        reload();
        redraw();
        commitPending("the value set elsewhere");
    }

    /** Whether the field with the focus holds other text than when it got it. */
    private boolean typing() {
        return root.getScene() != null && !textOf(root.getScene().getFocusOwner()).equals(focusedText);
    }

    /** The text {@code node} takes typing in; empty for one that takes none. */
    private static String textOf(Node node) {
        String text = switch (node) {
            case TextInputControl field -> field.getText();
            case Spinner<?> spinner -> spinner.getEditor().getText();
            case ComboBox<?> box when box.isEditable() -> box.getEditor().getText();
            case null, default -> "";
        };
        return text == null ? "" : text;
    }

    /**
     * Sets {@code value} for every bot of {@code shared}, {@code entry}'s card, and takes its row as stored; says why a
     * bot was not written, those before it keeping the value.
     */
    private void setShared(JavaParameter entry, SharedGroups.Group shared, JavaValue value) {
        JavaParameters.SharedSet set = JavaParameters.setShared(config, state, entry, shared, value);
        set.row().ifPresent(row -> stored(entry, row));
        treeStale = true;
        set.refused().or(() -> set.row().isEmpty()
                        ? Optional.of(entry.name() + "'s value could not be written.") : Optional.empty())
                .ifPresent(this::error);
    }

    /**
     * Takes {@code row}, as stored, for {@code entry} in both the rows and the cards' items: the cards draw from the
     * items, so a value written from the side panel showed its old value until the window was opened again.
     */
    private void stored(JavaParameter entry, ParameterRow row) {
        JavaParameter now = entry.withRow(row);
        int at = rows.indexOf(entry);
        if (at >= 0) rows.set(at, now);
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).parameter().equals(entry)) items.set(i, new Item(now, items.get(i).from()));
        }
        // Written on the timer's flush, which redraws nothing: beside the panel, the card's frozen value is redrawn
        // here. With the panel closed the card's own editor wrote it, and already shows it.
        if (panel != null) redrawCardValue(now);
    }

    private void redrawCardValue(JavaParameter entry) {
        for (Node section : cardColumn.getChildren()) {
            if (!(section instanceof FlowPane grid)) continue;
            for (Node card : grid.getChildren()) {
                if (card instanceof VBox box && entry.qualified().equals(box.getUserData())
                        && box.getChildren().size() > 1) {
                    box.getChildren().set(1, cardValue(entry));
                    return;
                }
            }
        }
    }

    private void flushParameterValues() {
        if (valueEditors.isEmpty()) return;
        for (ValueEditor editor : valueEditors) {
            for (int i = 0; i < rows.size(); i++) {
                JavaParameter entry = rows.get(i);
                if (!editor.describes(entry.className(), entry.row().name())) continue;
                // Empty means this cell has no Java for what is in it, and writing nothing is the only honest answer
                // to that. A value shown exactly as the row holds it is not an edit.
                Optional<JavaValue> typed = editor.read().get();
                if (typed.isEmpty() || entry.row().value().filter(typed.get()::sameJava).isPresent()) break;
                // The answer is the row as stored, which may differ from what was typed — a canonical spelling from
                // the grammar — so the next redraw shows what the bot will actually get.
                // A card shared with the bots it calls sets every one of them, one commit (phase 7).
                Optional<SharedGroups.Group> shared = sharedOf(entry);
                if (shared.isPresent()) {
                    setShared(entry, shared.get(), typed.get());
                    break;
                }
                Optional<ParameterRow> stored = mine(() -> JavaParameters.setValue(config, state, entry, typed.get()));
                stored.ifPresentOrElse(row -> stored(entry, row),
                        () -> error(entry.name() + "'s value could not be written."));
                break;
            }
        }
    }

    // --- the bottom bar ----------------------------------------------------------------------------------------

    /** ↶ ↷, what the last change said, and Close: there is nothing to save. */
    private Node buildBottomBar(boolean closes) {
        statusLabel.getStyleClass().add("dialog-error-text");

        Button close = new Button("Close");
        close.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        close.setOnAction(e -> {
            commitPending("the value you typed");
            stage.close();
        });

        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        statusLabel.setWrapText(true);
        HBox bar = new HBox(10, undoButton(), redoButton(), new Separator(Orientation.VERTICAL),
                statusLabel, spacer);
        // Embedded on a run page, the page's own fold closes it.
        if (closes) bar.getChildren().add(close);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10));
        return bar;
    }

    private Button undoButton() {
        Button undo = new Button("↶");
        Runnable shown = () -> {
            undo.setDisable(!history.canUndo());
            undo.setTooltip(new Tooltip(labelled("Undo", history.undoLabel())));
        };
        shown.run();
        history.addListener(shown);
        undo.setOnAction(e -> undo());
        return undo;
    }

    /** ↶: what is on screen but not yet recorded is part of what it takes back, so it becomes a step first. */
    private void undo() {
        commitPending("the value you typed");
        if (history.canUndo()) history.undo();
    }

    /** ↷: what was typed and not yet recorded is a new step first, which leaves nothing to redo. */
    private void redo() {
        commitPending("the value you typed");
        if (history.canRedo()) history.redo();
    }

    private Button redoButton() {
        Button redo = new Button("↷");
        Runnable shown = () -> {
            redo.setDisable(!history.canRedo());
            redo.setTooltip(new Tooltip(labelled("Redo", history.redoLabel())));
        };
        shown.run();
        history.addListener(shown);
        redo.setOnAction(e -> redo());
        return redo;
    }

    private static String labelled(String verb, String step) {
        return step == null || step.isBlank() ? verb + " — nothing to " + verb.toLowerCase() : verb + " " + step;
    }

    /** Says {@code message} in the bottom bar, and in the side panel while one is open, beside what was refused. */
    private void error(String message) {
        statusLabel.setText(message);
        if (panel != null) panel.say(message);
    }

    /**
     * Shows a refused edit through the one refusal window ({@link RefusalDialog}): why, each use as a link that
     * closes this window and opens the block, and the fix the refusal offers, written as one step here.
     */
    private void refuse(String title, JavaParameters.Outcome.Refused refused) {
        error("");
        Consumer<Usages.Usage> land = reveal == null ? null : use -> {
            commitPending("the value you typed");
            leave();
            reveal.accept(use);
        };
        RefusalDialog.show(window(), title, refused.asRefactor(), land, plan -> change(plan.summary(), () -> {
            mine(() -> JavaParameters.write(config, state, plan));
            reload();
            redraw();
        }));
    }
}
