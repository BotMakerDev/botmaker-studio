// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.home;

import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.shared.github.GitHubAuth;
import com.botmaker.shared.github.GitHubClient;
import com.botmaker.shared.tools.UserDirs;
import com.botmaker.core.config.AppVersion;
import com.botmaker.core.plugin.HostFolders;
import com.botmaker.cli.NewPlugin;
import com.botmaker.core.config.Constants;
import com.botmaker.core.project.ProjectKind;
import com.botmaker.core.project.ProjectManager;
import com.botmaker.core.project.ProjectPreferences;
import com.botmaker.studio.ui.app.pluginproject.PluginWindow;
import com.botmaker.core.services.MavenService;
import com.botmaker.core.services.OpenStep;
import com.botmaker.core.services.ProgressReporter;
import com.botmaker.core.sharing.BmkDownload;
import com.botmaker.core.sharing.BmkOpen;
import com.botmaker.core.sharing.BotInstaller;
import com.botmaker.core.sharing.BotLink;
import com.botmaker.core.sharing.CatalogClient;
import com.botmaker.core.sharing.CatalogIndex;
import com.botmaker.core.sharing.GalleryEntry;
import com.botmaker.core.sharing.GitHubGallery;
import com.botmaker.core.sharing.HiddenBots;
import com.botmaker.core.sharing.ProgramEntries;
import com.botmaker.core.sharing.ProgramsMenuChoice;
import com.botmaker.core.sharing.ShowCommunity;
import com.botmaker.core.sharing.UnpackedBots;
import com.botmaker.java.index.nav.Usages;
import com.botmaker.studio.ui.app.ArchivedProjectsDialog;
import com.botmaker.studio.ui.app.BotOfferBars;
import com.botmaker.studio.ui.app.WebsiteOffers;
import com.botmaker.studio.ui.app.GitHubAccountBar;
import com.botmaker.studio.ui.app.NewProjectDialog;
import com.botmaker.studio.ui.app.ProjectWindow;
import com.botmaker.studio.ui.Choosers;
import com.botmaker.studio.ui.app.botinfo.BotIconView;
import com.botmaker.studio.ui.app.gallery.GalleryCard;
import com.botmaker.studio.ui.app.home.MyBots.CompileState;
import com.botmaker.studio.ui.app.home.MyBots.MyBot;
import com.botmaker.studio.ui.app.home.MyBots.Removal;
import com.botmaker.studio.ui.app.home.MyBots.State;
import com.botmaker.studio.ui.app.loading.LoadingPage;
import com.botmaker.core.run.claims.LiveRunsView;
import com.botmaker.core.run.claims.RunRegistry;
import com.botmaker.studio.ui.app.runs.RunsRows;
import com.botmaker.studio.ui.app.runs.RunsRows.Density;
import com.botmaker.studio.ui.app.runs.OpenBot;
import com.botmaker.studio.ui.app.runs.RunsBoard;
import javafx.css.PseudoClass;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The home BotMaker opens on (2026-10-25, spec § 1a, layout A): <i>My bots</i> over <i>Get more bots</i> in one
 * scroll, <i>＋ New bot</i> and the account in the top bar. It replaced the project selection screen: a card's
 * <i>Edit in Studio</i> opens today's editor on it. There is no Run | Make switch (the user's call): the editor is
 * reached from a card, unchanged.
 *
 * <p>Since plan {@code 2026-11-29-run-page-and-open-bots.md} phase 5 (the user's U1) a left list holds My bots, Get
 * more bots, each bot with live runs and All runs on this PC; a card's <i>▶ Run</i> starts one run on the bot's
 * {@link RunPage}, opening nothing.
 *
 * <p>It adds no editor control, as the runner window adds none.
 */
public final class RunHome implements ProjectWindow {

    static final double CARD_WIDTH = GalleryCard.WIDTH;
    /** The side of a card's bot icon, on My bots and Get more bots. */
    static final double ICON_SIZE = 36;
    private static final double GAP = 10;
    private static final DateTimeFormatter USED = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");

    /** The open bots' switcher at the header's left; null with none open. */
    private Node switcher;

    /** What a card's buttons ask of the shell. */
    public interface Actions {
        /** Opens the bot's runner window. */
        void run(Path dir);

        /** Opens the editor on the project; {@code freshlyCreated} for one New Project just made. */
        void edit(Path dir, boolean freshlyCreated);

        /** Opens the plugin project of the repository {@code dir} in its window (plan 2026-12-19-plugin-project.md). */
        default void plugin(Path dir) {
            PluginWindow.show(dir, bot -> edit(bot, false));
        }

        /** Makes a bot on the loading page — ＋ New bot's copy, Get's download — then opens it (spec § 1b, P1). */
        void make(LoadingPage.Making making);

        /**
         * Gets the bot's settings for a run page's <i>▸ Settings</i>, unfolded in place (phase 5b), and hands them to
         * {@code unfold} on the FX thread. Without a shell to lend an open bot, its plugins are bound for them.
         */
        default void settings(Path dir, Consumer<RunPage.Settings> unfold) {
            BotSettings.load(dir, null, new BotSettings.Links() {
                @Override
                public void reveal(Path bot, Usages.Usage use) {
                    Actions.this.edit(bot, false);
                }

                @Override
                public void addInEditor(Path bot) {
                    Actions.this.edit(bot, false);
                }
            }, unfold);
        }

        /** What the bot lends its run page when it is open in Studio's editor; none without a shell. */
        default Optional<OpenBot> open(Path dir) {
            return Optional.empty();
        }

        /** A pool offer of a bot not open, run in its editor once it opens; without a shell, the bot opens. */
        default void offerInEditor(Path dir, String title, int asked, int missing) {
            edit(dir, false);
        }

        /** The bots sent from the website, shown as bars over the home; none without a Studio to hear them. */
        default Optional<WebsiteOffers> websiteOffers() {
            return Optional.empty();
        }
    }

    private final Stage stage;
    private final Actions actions;
    private final Supplier<List<MyBot>> bots;
    private final Function<Path, CompileState> compiles;
    private final ProjectManager projectManager = new ProjectManager();
    private final GitHubClient gitHubClient = new GitHubClient();
    private final GitHubAuth gitHubAuth = new GitHubAuth();
    private final TilePane myBots = new TilePane(GAP, GAP);
    private final Label myBotsLine = new Label("Looking for your bots…");
    private final Label getMoreHeading = heading("Get more bots");
    /** My plugins (plan 2026-12-19-plugin-project.md phase 5): shown only with one. */
    private final Label myPluginsHeading = heading("My plugins");
    private final TilePane myPlugins = new TilePane(GAP, GAP);
    private final Supplier<List<MyPlugins.MyPlugin>> plugins;
    /** The plugin reads {@link #reload} started, FX thread only. */
    private int pluginReads;
    // The left list and the page it shows (plan 2026-11-29 phase 5, the user's U1): My bots and Get more bots, each
    // bot with live runs (⏳ when one waits on its user, else its count), All runs on this PC.
    private final RunStarts starts;
    private final VBox runningList = new VBox(2);
    private final BorderPane page = new BorderPane();
    /** The run page shown, if one, and the board of every run, made at its first show. */
    private RunPage runPage;
    private final Map<Path, RunPage> runPages = new HashMap<>();
    private RunsBoard allRuns;
    private final AtomicBoolean readingRuns = new AtomicBoolean();
    private final Timeline runsReading = new Timeline(new KeyFrame(Duration.seconds(2), e -> readRunning()));
    {
        runsReading.setCycleCount(Timeline.INDEFINITE);
    }
    /** Package-private for {@code RunHomeFxTest}. */
    final GetBots getBots;
    private final Button select = new Button("Select");
    private final Label selectedCount = new Label();
    private final Button archiveSelected = new Button("Archive");
    private final Button removeSelected = new Button("Remove from My bots");
    private final HBox selectionBar = new HBox(8);
    /** The cards last read, shown again as they are when Select mode turns on or off; FX thread only. */
    private List<MyBot> shownBots = List.of();
    /** Whether Select mode is on, and the folders ticked in it; FX thread only. */
    private boolean selecting;
    private final Set<Path> selected = new LinkedHashSet<>();
    private final GetBots.Shelf shelf;
    private ScrollPane scroll;
    /** Asked by {@link #scrollToGetBots} and not yet made after My bots' cards came; FX thread only. */
    private boolean scrollPending;
    /** The reads {@link #reload} started, FX thread only. */
    private int reads;

    /**
     * {@code bots} is read off the FX thread on every {@link #reload}: it opens each project's repository.
     * {@code shelf} is where <i>Get more bots</i> puts a bot. {@code compiles} checks a bot's folder in the
     * background, once per change ({@link MyBots#compileState}).
     */
    public RunHome(Stage stage, Actions actions, Supplier<List<MyBot>> bots, GetBots.Shelf shelf,
                   Function<Path, CompileState> compiles) {
        this(stage, actions, bots, shelf, compiles, RunStarts.core());
    }

    /** As above, {@code starts} starting a card's ▶ and a run page's runs. */
    public RunHome(Stage stage, Actions actions, Supplier<List<MyBot>> bots, GetBots.Shelf shelf,
                   Function<Path, CompileState> compiles, RunStarts starts) {
        this(stage, actions, bots, shelf, compiles, starts, MyPlugins::mine);
    }

    /** As above, {@code plugins} read off the FX thread on every {@link #reload} for My plugins. */
    public RunHome(Stage stage, Actions actions, Supplier<List<MyBot>> bots, GetBots.Shelf shelf,
                   Function<Path, CompileState> compiles, RunStarts starts,
                   Supplier<List<MyPlugins.MyPlugin>> plugins) {
        this.plugins = plugins;
        this.starts = starts;
        this.stage = stage;
        this.actions = actions;
        this.bots = bots;
        this.compiles = compiles;
        this.shelf = shelf;
        this.getBots = new GetBots(this::agrees, new GetBots.Got() {
            @Override
            public void run(GalleryEntry entry) {
                actions.make(new LoadingPage.Making(shown(entry), OpenStep.DOWNLOADING, progress -> got(entry, progress),
                        LoadingPage.Opens.RUNNER));
            }

            @Override
            public void edit(GalleryEntry entry) {
                // On the loading page's Copying step, not on the card (2026-10-25, N13).
                actions.make(new LoadingPage.Making(shown(entry), OpenStep.COPYING, progress -> {
                    progress.message("Getting " + entry.name() + " from " + entry.slug() + "…");
                    return shelf.cloneOf(entry);
                }, LoadingPage.Opens.EDITOR));
            }
        }, ShowCommunity.load(), HiddenBots.load());
    }

    /**
     * My bots as the home shows them: the root's projects, the remembered ones and the unpacked {@code .bmk}s, with
     * the catalog's kept tags. Off the FX thread: it opens each bot's repository.
     */
    public static List<MyBot> myBots() {
        var opened = ProjectPreferences.recentOpenTimes();
        return MyBots.scan(MyBots.folders(new ProjectManager(), ProjectPreferences.recentDirectories(),
                        UnpackedBots.newest(UnpackedBots.root())),
                dir -> MyBots.read(dir, opened),
                MyBots.latestTags(CatalogClient.session().kept().bots()));
    }

    /**
     * Studio's home: the root's projects and the remembered ones, with the catalog's kept tags for the
     * "<tag> available" badge, read again once the catalog answers; the catalog's bots under them.
     */
    public static RunHome studio(Stage stage, Actions actions) {
        GitHubAuth auth = new GitHubAuth();
        BotInstaller installer = new BotInstaller(new GitHubGallery(new GitHubClient(), auth));
        RunHome home = new RunHome(stage, actions, () -> {
            List<MyBot> found = myBots();
            syncProgramsMenu(found);
            return found;
        }, new GetBots.Shelf() {
            @Override
            public Path download(GalleryEntry entry, BmkDownload.Progress progress) throws IOException {
                return new BmkDownload(auth.isAuthenticated() ? auth.token() : null)
                        .fetch(entry, UserDirs.cache(), progress);
            }

            @Override
            public Path cloneOf(GalleryEntry entry) throws IOException {
                return installer.install(entry, entry.tag());
            }
        }, MyBots::compile);
        // Asked again on every visit, as New Project does, so a bot published since Studio started is offered.
        CatalogClient.session().refresh().thenAccept(reply -> Platform.runLater(() -> {
            home.getBots.show(reply.index().bots(), reply.trust());
            if (reply.fresh()) home.reload();
        }));
        return home;
    }

    /**
     * Makes the programs menu hold {@code bots} (when the user turned it off, only those with a desktop shortcut,
     * which stands for both), each time My bots is read: a bot removed, archived or gone loses its entry here.
     * Nothing on a development run ({@link ProgramEntries}).
     */
    private static void syncProgramsMenu(List<MyBot> bots) {
        ProgramEntries.forThisComputer().ifPresent(entries -> {
            try {
                List<ProgramEntries.Entry> all = MyBots.programEntries(bots);
                Optional<ProgramEntries> desktop = ProgramEntries.desktopOfThisComputer();
                entries.sync(ProgramsMenuChoice.load().on() ? all
                        : all.stream().filter(e -> desktop.map(d -> d.has(e)).orElse(false)).toList());
            } catch (IOException | RuntimeException e) {
                System.err.println("Could not update the programs menu: " + e.getMessage());
            }
        });
    }

    /**
     * Scrolls the home to <i>Get more bots</i>: where the editor's menu item goes. My bots' cards arrive later, off
     * the FX thread, and push the section down, so the scroll is made again once they are shown ({@link #reload}).
     */
    public void scrollToGetBots() {
        scrollPending = true;
        Platform.runLater(this::applyScroll);
    }

    private void applyScroll() {
        if (scroll == null || scroll.getScene() == null) return;
        scroll.applyCss();
        scroll.layout();
        double content = scroll.getContent().getBoundsInLocal().getHeight();
        double viewport = scroll.getViewportBounds().getHeight();
        if (content <= viewport) return;
        scroll.setVvalue(Math.min(1, getMoreHeading.getBoundsInParent().getMinY() / (content - viewport)));
    }

    /** What the loading page says about a catalog bot being got: "by <owner> · <tag>" and its description. */
    private static LoadingPage.Bot shown(GalleryEntry entry) {
        return new LoadingPage.Bot(entry.name(), "by " + entry.owner() + " · " + entry.tag(),
                Optional.of(entry.description()).filter(d -> !d.isBlank()), Optional.empty());
    }

    /**
     * Get's work on the loading page's Downloading step: {@code entry}'s listed {@code .bmk} downloaded, a percentage
     * and the size said, then opened as the file the click agreed to ({@link BmkOpen#openGot}) and deleted, opened or
     * not. Blocking; the unpacked folder, or why not.
     */
    private Path got(GalleryEntry entry, ProgressReporter progress) throws Exception {
        Path bmk = shelf.download(entry, (done, total) -> progress.report(total > 0 ? (double) done / total : -1,
                "Downloading " + GetBots.megabytes(done) + (total > 0 ? " of " + GetBots.megabytes(total) : "")));
        try {
            progress.message("Checking " + bmk.getFileName() + "…");
            BmkOpen.Fetcher fetch = coordinates -> MavenService.fetch(coordinates, ProgressReporter.NONE);
            CatalogIndex catalog;
            try {
                catalog = CatalogClient.session().fetch().join();
            } catch (CompletionException e) {
                throw e.getCause() instanceof Exception cause ? cause : e;
            }
            BmkOpen.Result result = BmkOpen.openGot(bmk, catalog, entry, UnpackedBots.root(), fetch);
            return switch (result) {
                case BmkOpen.Opened opened -> opened.dir();
                case BmkOpen.Refused refused -> throw new IOException(refused.why());
                // A got file is the one the click agreed to, so openGot never asks; said plainly should it ever.
                case BmkOpen.NeedsTrust trust -> throw new IOException("The catalog lists no ready-to-run file for "
                        + entry.slug() + " " + entry.tag() + ".");
            };
        } finally {
            Files.deleteIfExists(bmk);
        }
    }

    /** The trust warning of a bot nobody reviewed, confirmed before it is got. */
    private boolean agrees(GalleryEntry entry) {
        Alert confirm = ThemedWindows.alert(Alert.AlertType.WARNING,
                entry.trustWarning() + "\n\nGet it now?", ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(stage);
        confirm.setHeaderText("Get this bot?");
        return confirm.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    /** Stops reading the live runs and the page's. */
    @Override
    public void dispose() {
        runsReading.stop();
        if (runPage != null) runPage.shown(false);
        if (allRuns != null) allRuns.reading(false);
    }

    // --- The left list and its pages (plan 2026-11-29 phase 5) ---

    /** Shows My bots and Get more bots, the page Home opens on. */
    private void showMine() {
        leavePage();
        page.setCenter(scroll);
    }

    /**
     * Shows the run page of the bot in {@code dir}: a Running line's click, the editor's <i>Runs (n) ↗</i>, a board's
     * <i>Start more</i>. Opens nothing.
     */
    public RunPage showRunPage(Path dir) {
        Path at = dir.toAbsolutePath().normalize();
        if (runPage != null && runPage.dir().equals(at) && page.getCenter() == runPage.node()) return runPage;
        leavePage();
        // One page per bot while Home lives: a start still on its way keeps its page, so a second ▶ waits for it.
        runPage = runPages.computeIfAbsent(at, bot -> new RunPage(bot, nameOf(bot), starts, new RunPage.Actions() {
            @Override
            public void edit(Path bot) {
                actions.edit(bot, false);
            }

            @Override
            public void settings(Path bot, Consumer<RunPage.Settings> unfold) {
                actions.settings(bot, unfold);
            }

            @Override
            public Optional<OpenBot> open(Path bot) {
                return actions.open(bot);
            }

            @Override
            public void offerInEditor(Path bot, String title, int asked, int missing) {
                actions.offerInEditor(bot, title, asked, missing);
            }
        }, this::showRunPage));
        page.setCenter(runPage.node());
        runPage.shown(true);
        markRunning();
        return runPage;
    }

    /** Shows every live run on this PC: the left list's <i>All runs on this PC</i>, the editor's ▶ Run menu's. */
    public void showAllRuns() {
        leavePage();
        if (allRuns == null) allRuns = RunsBoard.all(this::showRunPage, dir -> actions.edit(dir, false),
                this::myBotDirs);
        page.setCenter(allRuns.node());
        allRuns.reading(true);
    }

    /** The page shown stops reading as another takes its place. */
    private void leavePage() {
        if (runPage != null && page.getCenter() == runPage.node()) runPage.shown(false);
        if (allRuns != null && page.getCenter() == allRuns.node()) allRuns.reading(false);
    }

    private List<Path> myBotDirs() {
        return shownBots.stream().map(MyBot::dir).toList();
    }

    private String nameOf(Path dir) {
        return shownBots.stream().filter(bot -> bot.dir().toAbsolutePath().normalize().equals(dir))
                .map(MyBot::name).findFirst().orElse(UnpackedBots.nameOf(dir));
    }

    /** A card's ▶: one run started, on the bot's run page, opening nothing. */
    private void startOne(Path dir) {
        showRunPage(dir).start();
    }

    /** Reads the live runs off the FX thread, for the Running list. */
    private void readRunning() {
        if (!readingRuns.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("home-runs-read").start(() -> {
            try {
                List<RunsRows.Bot> read = RunsRows.board(LiveRunsView.of(RunRegistry.ofThisPc()), Map.of(),
                        Density.CARDS, Set.of());
                Platform.runLater(() -> showRunning(read));
            } catch (RuntimeException unreadable) {
                // The registry unreadable for now; the next read says.
            } finally {
                readingRuns.set(false);
            }
        });
    }

    private void showRunning(List<RunsRows.Bot> running) {
        List<Node> lines = new ArrayList<>();
        List<String> words = runningLines(running);
        for (int i = 0; i < running.size(); i++) {
            Optional<Path> dir = running.get(i).group().dir();
            Button line = sideItem(words.get(i));
            dir.ifPresentOrElse(d -> {
                line.setUserData(d.toAbsolutePath().normalize());
                line.setOnAction(e -> showRunPage(d));
            }, () -> line.setDisable(true));
            lines.add(line);
        }
        runningList.getChildren().setAll(lines);
        markRunning();
    }

    /** Each bot with live runs as its Running line says it: {@code ⏳ name} when one waits, else {@code name n}. */
    static List<String> runningLines(List<RunsRows.Bot> running) {
        return running.stream().map(bot -> bot.waits() > 0 ? "⏳ " + bot.group().name()
                : bot.group().name() + " " + bot.group().runs().size()).toList();
    }

    /** The Running line of the run page shown is marked. */
    private void markRunning() {
        Path shown = runPage != null && page.getCenter() == runPage.node() ? runPage.dir() : null;
        for (Node line : runningList.getChildren()) line.pseudoClassStateChanged(PICKED, line.getUserData() != null
                && line.getUserData().equals(shown));
    }

    private static Button sideItem(String text) {
        Button item = new Button(text);
        item.getStyleClass().add("home-side-item");
        item.setMaxWidth(Double.MAX_VALUE);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    /** {@code node} at the header's left, before {@link #createScene}: the open bots' switcher; null for none. */
    public void setSwitcher(Node node) {
        this.switcher = node;
    }

    @Override
    public Scene createScene() {
        Label title = new Label("BotMaker");
        title.getStyleClass().add("runner-title");
        Label version = new Label("v" + AppVersion.label());
        version.getStyleClass().add("gallery-card-note");
        Button newBot = new Button("＋ New bot");
        newBot.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        newBot.setOnAction(e -> new NewProjectDialog(stage, gitHubClient, gitHubAuth, actions::make).show());
        Button newPlugin = new Button("＋ New plugin");
        newPlugin.setOnAction(e -> newPlugin());
        Button openFolder = new Button("Open folder…");
        openFolder.setOnAction(e -> openFolder());
        Button archived = new Button("View archived…");
        archived.setOnAction(e -> new ArchivedProjectsDialog(stage, projectManager, this::reload).show());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        readRunning();
        runsReading.play();
        HBox bar = new HBox(10, title, version, spacer, newBot, newPlugin, openFolder, archived,
                new GitHubAccountBar(stage, gitHubAuth, gitHubClient, () -> {}));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("runner-header");
        // With bots open, the way back to them (plan 2026-11-29 phase 4).
        if (switcher != null) bar.getChildren().addFirst(switcher);

        myBots.setPrefTileWidth(CARD_WIDTH);
        myBots.setTileAlignment(Pos.TOP_LEFT);
        myBotsLine.getStyleClass().add("gallery-card-note");
        myBotsLine.managedProperty().bind(myBotsLine.visibleProperty());

        select.setOnAction(e -> {
            if (selecting) leaveSelection();
            else enterSelection();
        });
        Region headingSpacer = new Region();
        HBox.setHgrow(headingSpacer, Priority.ALWAYS);
        HBox myBotsHeading = new HBox(10, heading("My bots"), headingSpacer, select);
        myBotsHeading.setAlignment(Pos.CENTER_LEFT);
        VBox body = new VBox(10, myBotsHeading);
        if (ProgramEntries.forThisComputer().isPresent()) {
            CheckBox inMenu = new CheckBox(ProgramsMenuChoice.LABEL);
            inMenu.setSelected(ProgramsMenuChoice.load().on());
            inMenu.setOnAction(e -> {
                new ProgramsMenuChoice(inMenu.isSelected()).save();
                reload();
            });
            body.getChildren().add(inMenu);
        }
        myPlugins.setPrefTileWidth(CARD_WIDTH);
        myPlugins.setTileAlignment(Pos.TOP_LEFT);
        for (Node n : List.of(myPluginsHeading, myPlugins)) {
            n.managedProperty().bind(n.visibleProperty());
            n.setVisible(false);
        }
        body.getChildren().addAll(myBotsLine, myBots, myPluginsHeading, myPlugins, getMoreHeading, getBots.node());
        body.setPadding(new Insets(16));
        scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("np-scroll");

        archiveSelected.setOnAction(e -> takeOff(selectedBots(), true));
        removeSelected.setOnAction(e -> takeOff(selectedBots(), false));
        Button cancel = new Button("Cancel");
        cancel.setOnAction(e -> leaveSelection());
        Region barSpacer = new Region();
        HBox.setHgrow(barSpacer, Priority.ALWAYS);
        selectionBar.getChildren().setAll(selectedCount, barSpacer, archiveSelected, removeSelected, cancel);
        selectionBar.setAlignment(Pos.CENTER_LEFT);
        selectionBar.setPadding(new Insets(8, 16, 8, 16));
        selectionBar.getStyleClass().add("runner-header");
        selectionBar.managedProperty().bind(selectionBar.visibleProperty());
        selectionBar.setVisible(false);

        Button mine = sideItem("My bots");
        mine.setOnAction(e -> showMine());
        Button getMore = sideItem("Get more bots");
        getMore.setOnAction(e -> {
            showMine();
            scrollToGetBots();
        });
        Label running = new Label("RUNNING");
        running.getStyleClass().add("home-side-heading");
        Button all = sideItem("All runs on this PC");
        all.setOnAction(e -> showAllRuns());
        VBox side = new VBox(2, mine, getMore, running, runningList, all);
        side.setPadding(new Insets(12, 8, 12, 8));
        side.setPrefWidth(190);
        side.getStyleClass().add("home-side");
        page.setCenter(scroll);

        BorderPane root = new BorderPane(page);
        root.setLeft(side);
        root.setTop(actions.websiteOffers().<Node>map(offers -> new VBox(bar, new BotOfferBars(offers))).orElse(bar));
        root.setBottom(selectionBar);
        // A .bmk dropped anywhere on the home opens it (spec § 2 "Opening one").
        root.setOnDragOver(e -> {
            if (droppedBmk(e.getDragboard().getFiles()).isPresent()) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        root.setOnDragDropped(e -> {
            Optional<Path> bmk = droppedBmk(e.getDragboard().getFiles());
            bmk.ifPresent(this::openBmk);
            e.setDropCompleted(bmk.isPresent());
            e.consume();
        });
        reload();
        // Unsized, as every scene swapped onto the shell's one stage: a sized one would resize the user's window.
        return ThemedWindows.scene(root);
    }

    /** The one {@code .bmk} among {@code files}, when the drop is exactly one. */
    static Optional<Path> droppedBmk(List<File> files) {
        if (files == null || files.size() != 1) return Optional.empty();
        Path file = files.getFirst().toPath();
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bmk") ? Optional.of(file)
                : Optional.empty();
    }

    /**
     * Opens a dropped or double-clicked {@code .bmk} on the loading page ({@link BmkFlow#opening}: the trust sheet
     * when it needs one), then its runner window (N12). {@code botmaker-studio --open=<file>} goes there directly.
     */
    public void openBmk(Path bmk) {
        actions.make(new BmkFlow(stage).opening(bmk));
    }

    /**
     * Opens a website's {@code botmaker://run/<owner>/<repo>} link as its card's <i>Get</i> would (2026-10-25): on
     * the loading page's Downloading step, the catalog's listed release found, agreed to when nobody reviewed it,
     * downloaded, checked and unpacked, then its runner window. A repository the catalog does not list, or lists with
     * no ready-to-run file, is the page's failed step.
     */
    public void openLink(BotLink link) {
        actions.make(new LoadingPage.Making(LoadingPage.Bot.named(link.repo(), Optional.empty()),
                OpenStep.DOWNLOADING, progress -> linked(link, progress), LoadingPage.Opens.RUNNER));
    }

    /** Blocking: {@code link}'s catalog entry, then {@link #got}. */
    private Path linked(BotLink link, ProgressReporter progress) throws Exception {
        progress.message("Finding " + link.slug() + " in the catalog…");
        CatalogIndex catalog;
        try {
            catalog = CatalogClient.session().fetch().join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
        GalleryEntry entry = catalog.bots().stream().filter(link::names).findFirst()
                .orElseThrow(() -> new IOException("The catalog lists no bot " + link.slug() + "."));
        if (!BmkDownload.ready(entry)) {
            throw new IOException("The catalog lists no ready-to-run file for " + entry.slug() + " yet: Edit in "
                    + "Studio, on its card in Get more bots, gets its code.");
        }
        // Only a community bot, or one using a community plugin, is confirmed first, as on its card (2026-10-23).
        if (entry.asksFirst() && !BmkFlow.onFx(() -> agrees(entry))) throw new LoadingPage.Cancelled();
        return got(entry, progress);
    }

    /** Reads My bots again, off the FX thread, and shows the cards. */
    public void reload() {
        int pluginsAsked = ++pluginReads;
        CompletableFuture.supplyAsync(plugins).whenComplete((found, failed) -> Platform.runLater(() -> {
            if (pluginsAsked != pluginReads) return;
            List<MyPlugins.MyPlugin> shown = failed == null ? found : List.of();
            myPlugins.getChildren().setAll(shown.stream().map(this::pluginCard).toList());
            myPluginsHeading.setVisible(!shown.isEmpty());
            myPlugins.setVisible(!shown.isEmpty());
        }));
        // Reads overlap (a catalog answer during a Remove); only the latest one asked for is shown.
        int asked = ++reads;
        CompletableFuture.supplyAsync(bots).whenComplete((found, failed) -> Platform.runLater(() -> {
            if (asked != reads) return;
            if (failed != null) {
                say("Could not list your bots: " + failed.getMessage());
                myBots.getChildren().clear();
                return;
            }
            say(found.isEmpty() ? "No bots yet: ＋ New bot starts one, or get one below." : "");
            shownBots = List.copyOf(found);
            selected.retainAll(found.stream().map(MyBot::dir).collect(Collectors.toSet()));
            showCards();
            getBots.mine(found.stream().flatMap(b -> b.original().stream())
                    .map(s -> MyBots.key(s.owner(), s.repo())).collect(Collectors.toSet()));
            if (scrollPending) {
                // Once, on the first cards: a later reload (a Get, a Remove) leaves the user's scroll alone.
                scrollPending = false;
                Platform.runLater(this::applyScroll);
            }
        }));
    }

    /** The cards of {@link #shownBots}, and Select mode's bar. */
    private void showCards() {
        myBots.getChildren().setAll(shownBots.stream().map(this::card).toList());
        select.setText(selecting ? "Done" : "Select");
        select.setDisable(!selecting && shownBots.isEmpty());
        selectionBar.setVisible(selecting);
        if (selecting) updateSelectionBar();
    }

    // creatingCard, a card with a bar while ＋ New bot made a bot, went on 2026-10-25: the loading page's Copying
    // step says it now (spec § 1b, P1).

    private void say(String text) {
        myBotsLine.setText(text);
        myBotsLine.setVisible(!text.isEmpty());
    }

    private static Label heading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("form-section-title");
        return label;
    }

    /** One My plugins card: the plugin's name, a Plugin badge, its folder, and Open. */
    private Node pluginCard(MyPlugins.MyPlugin plugin) {
        Label name = GalleryCard.cardName(plugin.name());
        Label badge = new Label("Plugin");
        badge.getStyleClass().add("mybots-badge");
        badge.setMinWidth(Region.USE_PREF_SIZE);
        HBox top = new HBox(8, BotIconView.letter(plugin.name(), ICON_SIZE), name, badge);
        top.setAlignment(Pos.CENTER_LEFT);
        Button open = new Button("Open");
        open.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        open.setOnAction(e -> openPlugin(plugin.dir()));
        VBox card = new VBox(4, top, line(plugin.dir().toString()), open);
        // Not mybots-card: a plugin is no bot, and what counts or selects the bot cards must not see it.
        card.getStyleClass().addAll("np-card", "myplugins-card");
        card.setPrefWidth(CARD_WIDTH);
        return card;
    }

    /** The plugin project of the repository {@code dir}, remembered for My plugins and opened in its window. */
    private void openPlugin(Path dir) {
        ProjectPreferences.updateLastOpened(dir);
        actions.plugin(dir);
    }

    /** <i>＋ New plugin</i>: the example plugin copied into the projects folder, as {@code plugin new}, and opened. */
    private void newPlugin() {
        Optional<NewPluginDialog.Answers> asked = NewPluginDialog.ask(stage);
        if (asked.isEmpty()) return;
        NewPluginDialog.Answers answers = asked.get();
        CompletableFuture.supplyAsync(() -> {
            try {
                return NewPlugin.write(Constants.PROJECTS_ROOT, answers.name(), answers.owner());
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }).whenComplete((made, failed) -> Platform.runLater(() -> {
            if (failed != null) {
                Throwable cause = failed instanceof CompletionException && failed.getCause() != null
                        ? failed.getCause() : failed;
                error("Could not make the plugin", cause.getMessage());
                return;
            }
            openPlugin(made.dir());
            reload();
        }));
    }

    /** One My bots card: icon, name, who and which version, when last used, an update badge, its buttons. */
    private Node card(MyBot bot) {
        Node icon = bot.state() == State.GONE ? BotIconView.letter(bot.name(), ICON_SIZE)
                : BotIconView.local(bot.name(), bot.dir(), ICON_SIZE);
        Label name = GalleryCard.cardName(bot.name());
        HBox top = new HBox(8, icon, name);
        top.setAlignment(Pos.CENTER_LEFT);
        bot.available().ifPresent(tag -> {
            Label badge = new Label(tag + " available");
            badge.getStyleClass().add("mybots-badge");
            // Whole beside a long name, which wraps instead (spec § 1b, A).
            badge.setMinWidth(Region.USE_PREF_SIZE);
            top.getChildren().add(badge);
        });

        VBox card = new VBox(4, top);
        card.getStyleClass().addAll("np-card", "mybots-card");
        card.setPrefWidth(CARD_WIDTH);

        if (selecting) {
            // Select mode: a check box in place of the buttons, and a click anywhere on the card ticks it.
            CheckBox tick = new CheckBox();
            tick.setSelected(selected.contains(bot.dir()));
            tick.selectedProperty().addListener((o, was, now) -> {
                if (now) selected.add(bot.dir());
                else selected.remove(bot.dir());
                updateSelectionBar();
            });
            top.getChildren().addFirst(tick);
            card.setOnMouseClicked(e -> {
                // A click on the box itself (its inner box or mark) is the box's own toggle.
                for (Node n = e.getTarget() instanceof Node t ? t : null; n != null; n = n.getParent()) {
                    if (n == tick) return;
                }
                tick.setSelected(!tick.isSelected());
            });
            card.getChildren().add(line(bot.state() == State.GONE ? "This bot's folder is gone." : who(bot)));
            return card;
        }

        if (bot.state() == State.GONE) {
            card.getChildren().add(line("This bot's folder is gone."));
            card.getChildren().add(line(bot.dir().toString()));
            Button remove = new Button("Remove from My bots");
            remove.setOnAction(e -> takeOff(List.of(bot), false));
            card.getChildren().add(remove);
            return card;
        }

        card.getChildren().add(line(who(bot)));
        if (!bot.lastUsed().equals(LocalDateTime.MIN)) card.getChildren().add(line("Used " + bot.lastUsed().format(USED)));
        Button edit = new Button("Edit in Studio");
        edit.setOnAction(e -> actions.edit(bot.dir(), false));
        HBox buttons = new HBox(6);
        buttons.setAlignment(Pos.CENTER_LEFT);
        if (bot.runnable()) {
            Button run = new Button("▶ Run");
            run.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
            run.setOnAction(e -> startOne(bot.dir()));
            buttons.getChildren().add(run);
            // Checked in the background on the card's first show, then again only when a source changes.
            Label broken = line("Doesn't compile: open it in Studio to fix it.");
            broken.getStyleClass().add("mybots-broken");
            broken.managedProperty().bind(broken.visibleProperty());
            broken.setVisible(false);
            card.getChildren().add(broken);
            MyBots.compileState(bot.dir(), compiles).thenAccept(state -> Platform.runLater(() -> {
                boolean errors = state == CompileState.ERRORS;
                broken.setVisible(errors);
                run.setDisable(errors);
            }));
        } else {
            card.getChildren().add(line("No class with main yet: nothing to run."));
        }
        Region push = new Region();
        HBox.setHgrow(push, Priority.ALWAYS);
        buttons.getChildren().addAll(edit, push, more(bot));
        card.getChildren().add(buttons);
        return card;
    }

    /** "by <owner> · <version>", or "mine · <version>"; no version for a bot never released. */
    static String who(MyBot bot) {
        String by = bot.owner().map(o -> "by " + o).orElse("mine");
        return bot.version().map(v -> by + " · " + v).orElse(by);
    }

    /** The card's ⋯: archive a root project, forget one kept elsewhere, delete one opened from a file. */
    private Node more(MyBot bot) {
        Removal removal = removalOf(bot);
        MenuItem item = new MenuItem(switch (removal) {
            case ARCHIVE -> "Archive…";
            case FORGET -> "Remove from My bots";
            case DELETE -> "Remove from My bots…";
        });
        item.setOnAction(e -> takeOff(List.of(bot), removal == Removal.ARCHIVE));
        MenuButton menu = new MenuButton("⋯");
        menu.getItems().add(item);
        return menu;
    }

    private Removal removalOf(MyBot bot) {
        return MyBots.removalOf(bot, projectManager.isUnderRoot(bot.dir()));
    }

    /**
     * Takes {@code bots} off My bots (one card's ⋯, or the selection's bar): {@code archive} moves the root's
     * projects among them into the archive; otherwise a folder elsewhere or gone is forgotten (it is not Studio's
     * to move, and opening it again undoes it) and a bot opened from a file is deleted, every tag of it (nothing of
     * the user's is in it; its runner's values are kept apart). Asked first, except a forget alone, which touches
     * no file. Each one's entry leaves the recents. Failures are said together, each in a sentence.
     */
    private void takeOff(List<MyBot> bots, boolean archive) {
        List<MyBot> acting = bots.stream()
                .filter(b -> archive == (removalOf(b) == Removal.ARCHIVE)).toList();
        if (acting.isEmpty()) return;
        boolean deletes = acting.stream().anyMatch(b -> removalOf(b) == Removal.DELETE);
        if ((archive || deletes) && !confirmTakeOff(acting, archive)) return;
        List<String> failures = new ArrayList<>();
        for (MyBot bot : acting) {
            try {
                switch (removalOf(bot)) {
                    case ARCHIVE -> projectManager.archiveProject(bot.dir());
                    case DELETE -> UnpackedBots.remove(bot.dir());
                    case FORGET -> { }
                }
                ProjectPreferences.removeRecent(bot.dir());
            } catch (IOException ex) {
                failures.add(ex.getMessage());
            }
        }
        leaveSelection();
        reload();
        if (!failures.isEmpty()) {
            error(archive ? "Could not archive every bot" : "Could not remove every bot",
                    String.join("\n\n", failures));
        }
    }

    private boolean confirmTakeOff(List<MyBot> bots, boolean archive) {
        boolean one = bots.size() == 1;
        String names = one ? "“" + bots.getFirst().name() + "”" : bots.size() + " bots";
        String body = archive
                ? "Archive " + names + "?\n\n" + (one ? "It moves" : "They move") + " to the archive and "
                        + (one ? "leaves" : "leave") + " My bots. You can restore or delete " + (one ? "it" : "them")
                        + " later via “View archived…”."
                : "Remove " + names + " from My bots?\n\nA bot opened from a file is deleted from this computer; "
                        + "its settings are kept, and opening its .bmk file again gets it back. Any other folder "
                        + "stays where it is.";
        Alert confirm = ThemedWindows.alert(Alert.AlertType.CONFIRMATION, body, ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(stage);
        confirm.setHeaderText(archive ? "Archive?" : "Remove from My bots?");
        return confirm.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    /** Select mode (spec § 1b, layout S1): a check box per card, the cards' buttons hidden, the bar below. */
    private void enterSelection() {
        selecting = true;
        selected.clear();
        showCards();
    }

    private void leaveSelection() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        showCards();
    }

    /** The bar's count and its two buttons, each acting on the selected bots it applies to. */
    private void updateSelectionBar() {
        List<MyBot> picked = selectedBots();
        long archivable = picked.stream().filter(b -> removalOf(b) == Removal.ARCHIVE).count();
        selectedCount.setText(picked.size() + " selected");
        archiveSelected.setText(archivable == picked.size() || archivable == 0 ? "Archive"
                : "Archive " + archivable);
        archiveSelected.setDisable(archivable == 0);
        long removable = picked.size() - archivable;
        removeSelected.setText(removable == picked.size() || removable == 0 ? "Remove from My bots"
                : "Remove " + removable + " from My bots");
        removeSelected.setDisable(removable == 0);
    }

    private List<MyBot> selectedBots() {
        return shownBots.stream().filter(b -> selected.contains(b.dir())).toList();
    }

    /**
     * Opens a project from a folder the user picks, anywhere, in the editor; refused, with the reason, when the
     * folder is not a Maven project. It is remembered, so it shows in My bots from then on.
     */
    private void openFolder() {
        Optional<Path> picked = Choosers.folder(stage, "Open a project folder", Path.of(System.getProperty("user.home")));
        if (picked.isEmpty()) return;
        Path dir = picked.get().toAbsolutePath().normalize();
        Optional<String> owned = HostFolders.ownedByAPlugin(dir);
        if (owned.isPresent()) {
            error("A plugin's folder", owned.get());
            return;
        }
        Optional<Path> plugin = ProjectKind.pluginRepository(dir);
        if (plugin.isPresent()) {
            // A plugin project opens at its repository, given its -plugin module too.
            openPlugin(plugin.get());
            reload();
            return;
        }
        if (projectManager.projectAt(dir).isEmpty()) {
            error("Not a project", dir + " has no " + ProjectManager.PROJECT_SHAPE
                    + ", so there is no project here to open.");
            return;
        }
        actions.edit(dir, false);
    }

    private static Label line(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("gallery-card-note");
        label.setWrapText(true);
        return label;
    }

    private void error(String header, String body) {
        Alert alert = ThemedWindows.alert(Alert.AlertType.ERROR);
        alert.initOwner(stage);
        alert.setTitle("Error");
        alert.setHeaderText(header);
        alert.setContentText(body);
        alert.showAndWait();
    }
}
