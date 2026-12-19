// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.versions;

import com.botmaker.core.edit.CanvasEdit;
import com.botmaker.core.edit.EditResult;
import com.botmaker.plugin.api.StyleClasses;
import com.botmaker.shared.github.GitHubAuth;
import com.botmaker.shared.github.GitHubClient;
import com.botmaker.studio.events.CoreApplicationEvents;
import com.botmaker.core.project.ProjectState;
import com.botmaker.studio.project.StudioContext;
import com.botmaker.core.project.vcs.BlockDiff;
import com.botmaker.core.project.vcs.Checkpoints;
import com.botmaker.core.project.vcs.ProjectVcs;
import com.botmaker.core.project.vcs.ProjectVcs.CommitInfo;
import com.botmaker.core.project.vcs.VcsFileStatus;
import com.botmaker.core.project.vcs.VersionOrigin;
import com.botmaker.core.project.vcs.VersionReader;
import com.botmaker.core.project.vcs.Remote;
import com.botmaker.core.project.vcs.SyncModel;
import com.botmaker.core.sharing.BotInstaller;
import com.botmaker.core.sharing.BotPublisher;
import com.botmaker.core.sharing.BotSource;
import com.botmaker.core.sharing.CatalogClient;
import com.botmaker.core.sharing.GalleryEntry;
import com.botmaker.core.sharing.GitHubGallery;
import com.botmaker.core.sharing.ListingStatus;
import com.botmaker.core.sharing.MyCopy;
import com.botmaker.core.sharing.PublishRequest;
import com.botmaker.core.sharing.Suggestion;
import com.botmaker.core.run.TreeCompile;
import com.botmaker.studio.util.BrowserLauncher;
import com.botmaker.studio.ui.render.theme.ThemedWindows;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.geometry.Orientation;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The Versions window (a tab until 2026-11-13), Simple view ({@code docs/refactor/39-versions.md} §4): <i>Save version</i> over a timeline
 * of the project's versions — the unsaved changes pinned first, milestones bold, the versions Studio took on
 * the user's behalf folded — and, for the selected row, the files it changed, each drawn as {@link DiffCards}:
 * its changed functions as blocks, Before | After, with <i>Restore this function</i> and <i>Restore this
 * file</i> (§5–§6). Right-click a version to restore the project to it or to name it. <i>Publish…</i> opens
 * {@link PublishSheet} on the tab's right (§8).
 *
 * <p>It replaced {@code VcsPanel} and {@code VcsDialog} (2026-09-25): a commit box nobody used over a list of
 * SHAs. <b>What the tab reads is what the editor holds</b>: a refresh first puts the editor's sources on disk
 * ({@link Checkpoints#flush}), since the editor writes only on a run and git would otherwise call a project
 * with an hour of edits clean. All git work runs off the FX thread.
 */
public final class VersionsPane {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(ZoneId.systemDefault());

    private final Window owner;
    private final StudioContext ctx;
    private final Path projectDir;
    private final ShareActions share;
    private final GitHubAuth auth;
    private final GitHubClient client;
    /** The publish sheet, made the first time it is opened; shown on the tab's right while open. */
    private PublishSheet publishSheet;

    private final BorderPane root = new BorderPane();
    /**
     * The history, and the publish sheet beside it while open — a split rather than the border's right
     * (2026-09-26), so the sheet can be widened; where its divider sat is remembered per project.
     */
    private final SplitPane body = new SplitPane();
    /** Saves the publish divider once a drag settles, not on every pixel of it. */
    private final javafx.animation.PauseTransition dividerSave =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(400));
    private final TextField nameField = new TextField();
    private final Label here = new Label();
    private final Label myCopy = new Label();
    private final Label original = new Label();
    /** "v1.2.0 was pulled: … Newest: v1.1.0" when the catalog yanked the original's release this copy is at. */
    private final Label pulled = new Label();
    /**
     * "The original moved to new/slug" and the button that points {@code upstream} there, when the catalog lists the
     * original under a slug it had {@code formerly} (2026-11-21): GitHub redirects the old one, so nothing breaks
     * until it is taken again. The pom is never rewritten.
     */
    private final Label movedLine = new Label();
    private final Button followMove = new Button();
    private final HBox moved = new HBox(8, movedLine, followMove);
    /** The slug the original's catalog row names now, when {@code upstream} still names a former one; else null. */
    private volatile String movedTo;
    private final HBox myCopySegment = segment("☁", "My copy", myCopy);
    private final HBox originalSegment = segment("★", "Original", original);
    private final Button mainAction = new Button();
    /** Who is signed in to GitHub, or the way to sign in; see {@link #showAccount()}. */
    private final Button account = new Button();
    private final HBox alsoActions = new HBox(6);
    /** The strip as last read; LOCAL_ONLY with nothing known until the first refresh. */
    private SyncModel model = SyncModel.of(SyncModel.Facts.none());
    /** A newer release of the original, asked of the network once per pane and again on ⟳. */
    private volatile String available;
    /**
     * The original's row in the catalog, read with {@link #available}; null when the catalog does not list it. A
     * listed original updates only to a release the catalog approved, at the commit it pinned (2026-10-24).
     */
    private volatile GalleryEntry listedOriginal;
    private volatile boolean askOriginal = true;
    /** A zip install is linked to its original once per pane at most; a failure is retried next time. */
    private volatile boolean attachTried;
    private final ListView<Timeline.Row> timeline = new ListView<>();
    private final Label detailTitle = new Label();
    private final Button restore = new Button("Restore project to here…");
    private final Button rename = new Button("Name…");
    private final Button restoreFile = new Button("Restore this file");
    private final TreeView<ChangedFile> files = new TreeView<>();
    private final ScrollPane cards = new ScrollPane();
    private final DiffCards diffCards;
    /** The file whose cards are shown, as read; null while none is. */
    private DiffCards.Input shownFile;
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label status = new Label();

    // Simple | Dev (39 §9)
    private VersionsView view = VersionsView.remembered();
    private final ToggleButton simpleToggle = new ToggleButton(VersionsView.SIMPLE.displayName());
    private final ToggleButton devToggle = new ToggleButton(VersionsView.DEV.displayName());
    private final Button saveButton = new Button("Save version");
    /** Dev's commit box: a free message, first line the title. */
    private final TextArea message = new TextArea();
    /** Simple says which branch only when it is not main — Simple never switches. */
    private final Label onBranch = new Label();
    private final HBox devBar = new HBox(6);
    private final ComboBox<String> branchBox = new ComboBox<>();
    private final ComboBox<ProjectVcs.RemoteInfo> remoteBox = new ComboBox<>();
    private final Button discardFile = new Button("Discard…");
    /** A file's cards show only the changed statements; remembered per user ({@link OnlyDifferences}). */
    private final CheckBox onlyDifferences = new CheckBox("Only differences");
    /** The Terminal tab, which is the window's: set by the shell. */
    private Runnable openTerminal = () -> { };
    private String branch;
    /** The changed file whose diff is shown, for Dev's Discard. */
    private ChangedFile shownChanged;
    /** Set while the branch list is redrawn, so the redraw is not taken for a switch. */
    private boolean drawingBranches;

    private final Set<String> expanded = new HashSet<>();
    private List<CommitInfo> history = List.of();
    private int unsaved;
    /** The row whose files are shown; kept across a refresh when it still exists. */
    private Timeline.Row shown;

    // Commit author identity — the signed-in GitHub login once resolved.
    private volatile String authorName;
    private volatile String authorEmail;

    public VersionsPane(Window owner, StudioContext ctx, GitHubAuth auth, GitHubClient client) {
        this.owner = owner;
        this.ctx = ctx;
        this.projectDir = ctx.config().projectPath();
        this.diffCards = new DiffCards(ctx.config(), ctx.state());
        this.auth = auth;
        this.client = client;
        this.share = new ShareActions(owner, projectDir, auth, client, this::status);
        dividerSave.setOnFinished(e -> savePublishDivider());
        build();
        resolveIdentity();
    }

    /** The strip's model as last read, for a test. */
    SyncModel model() {
        return model;
    }

    public Node node() {
        return root;
    }

    /** The timeline as drawn, for a test. */
    List<Timeline.Row> rows() {
        return List.copyOf(timeline.getItems());
    }

    /** Types {@code name} and presses Save version, for a test. */
    void saveAs(String name) {
        nameField.setText(name);
        save();
    }

    // -------------------------------------------------------------------------
    // Layout
    // -------------------------------------------------------------------------

    private void build() {
        nameField.setPromptText("Name this version (optional)");
        nameField.setPrefColumnCount(22);
        nameField.setOnAction(e -> save());
        Button save = saveButton;
        save.setOnAction(e -> save());
        message.setPromptText("Commit message — the first line is the title");
        message.setPrefRowCount(2);
        message.setPrefColumnCount(40);
        message.setWrapText(true);
        onBranch.getStyleClass().add("versions-meta");

        ToggleGroup views = new ToggleGroup();
        simpleToggle.setToggleGroup(views);
        devToggle.setToggleGroup(views);
        (view == VersionsView.DEV ? devToggle : simpleToggle).setSelected(true);
        views.selectedToggleProperty().addListener((o, was, now) -> {
            if (now == null) {
                // A toggle group lets its selection be clicked off; one view is always shown.
                was.setSelected(true);
                return;
            }
            showView(now == devToggle ? VersionsView.DEV : VersionsView.SIMPLE);
        });
        HBox viewSwitch = new HBox(0, simpleToggle, devToggle);
        viewSwitch.getStyleClass().add("versions-view-switch");
        simpleToggle.getStyleClass().add("versions-view-first");
        devToggle.getStyleClass().add("versions-view-last");
        simpleToggle.setTooltip(new Tooltip("Versions as saves, with Studio's own folded away"));
        devToggle.setTooltip(new Tooltip("Every commit, text diffs, a commit box, branches and remotes"));

        Button refresh = new Button("⟳");
        refresh.setTooltip(new Tooltip("Read the history again, and ask the original for a newer release"));
        refresh.setOnAction(e -> {
            askOriginal = true;
            refresh();
        });

        progress.setPrefSize(16, 16);
        progress.setVisible(false);
        status.getStyleClass().add("dialog-status");
        status.setMinWidth(0);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // The strip (39 §2): where the bot lives, left to right, and the one button that names where it goes.
        mainAction.getStyleClass().add(StyleClasses.PRIMARY_BUTTON);
        Region stripSpacer = new Region();
        HBox.setHgrow(stripSpacer, Priority.ALWAYS);
        account.getStyleClass().add("versions-account");
        account.setOnAction(e -> share.signIn(() -> {
            resolveIdentity();
            refresh();
        }));
        HBox strip = new HBox(14, segment("💻", "This computer", here), myCopySegment, originalSegment,
                stripSpacer, mainAction, alsoActions, viewSwitch, account);
        strip.getStyleClass().add("versions-strip");
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.setPadding(new Insets(6, 6, 0, 6));
        alsoActions.setAlignment(Pos.CENTER_LEFT);

        HBox bar = new HBox(6, nameField, message, save, onBranch, spacer, progress, status, refresh);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6));
        buildDevBar();
        share.provenance().ifPresent(p -> original.setTooltip(new Tooltip(p)));
        showModel();

        timeline.setCellFactory(list -> new RowCell());
        timeline.setPlaceholder(new Label("No versions yet."));
        timeline.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> select(now));

        restore.setOnAction(e -> {
            if (shown instanceof Timeline.Version v) restoreTo(v.commit());
        });
        rename.setOnAction(e -> {
            if (shown instanceof Timeline.Version v) name(v.commit());
        });
        detailTitle.getStyleClass().add(StyleClasses.DIALOG_SUBHEADING);
        detailTitle.setMinWidth(0);
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox header = new HBox(6, detailTitle, headerSpacer, rename, restore);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(4, 6, 4, 6));

        files.setShowRoot(false);
        files.setCellFactory(tv -> new FileCell());
        files.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            ChangedFile f = now == null ? null : now.getValue();
            if (f != null && f.isFile()) {
                shownChanged = f;
                show(discardFile, view == VersionsView.DEV && f.discardable());
                showDiff(f.path());
            }
        });
        cards.setFitToWidth(true);
        restoreFile.setOnAction(e -> restoreFile());
        Region fileSpacer = new Region();
        HBox.setHgrow(fileSpacer, Priority.ALWAYS);
        discardFile.setOnAction(e -> {
            if (shownChanged != null) discard(shownChanged);
        });
        onlyDifferences.setSelected(OnlyDifferences.remembered());
        onlyDifferences.setTooltip(new Tooltip("Show only the statements that changed in each function, "
                + "not the whole function around them"));
        onlyDifferences.setOnAction(e -> {
            OnlyDifferences.remember(onlyDifferences.isSelected());
            if (shownFile != null && shown != null) drawCards(shown, shownFile);
        });
        HBox fileBar = new HBox(6, onlyDifferences, fileSpacer, discardFile, restoreFile);
        fileBar.setAlignment(Pos.CENTER_LEFT);
        fileBar.setPadding(new Insets(4, 6, 0, 6));
        VBox fileView = new VBox(fileBar, cards);
        VBox.setVgrow(cards, Priority.ALWAYS);

        SplitPane detailSplit = new SplitPane(files, fileView);
        detailSplit.setDividerPositions(0.3);
        VBox.setVgrow(detailSplit, Priority.ALWAYS);
        VBox detail = new VBox(header, detailSplit);

        SplitPane split = new SplitPane(timeline, detail);
        split.setDividerPositions(0.32);

        pulled.setWrapText(true);
        pulled.setPadding(new Insets(0, 6, 0, 6));
        pulled.getStyleClass().add("text-warning");
        pulled.managedProperty().bind(pulled.visibleProperty());
        pulled.setVisible(false);
        moved.setAlignment(Pos.CENTER_LEFT);
        moved.setPadding(new Insets(0, 6, 0, 6));
        movedLine.setWrapText(true);
        moved.managedProperty().bind(moved.visibleProperty());
        moved.setVisible(false);
        followMove.setOnAction(e -> followMove());
        root.setTop(new VBox(strip, pulled, moved, bar, devBar));
        body.getItems().setAll(split);
        root.setCenter(body);
        showNothing();
        applyView();
    }

    /**
     * Dev's second row: the branch and its verbs, a remote with how the branch stands there and its verbs, and
     * a shell in the project ({@code 39} §9).
     */
    private void buildDevBar() {
        branchBox.setTooltip(new Tooltip("The branch you are on — pick another to switch to it"));
        branchBox.setOnAction(e -> {
            String picked = branchBox.getValue();
            if (!drawingBranches && picked != null && !picked.equals(branch)) switchBranch(picked);
        });
        Button newBranch = new Button("New branch…");
        newBranch.setOnAction(e -> newBranch());
        Button merge = new Button("Merge…");
        merge.setTooltip(new Tooltip("Merge another branch into this one"));
        merge.setOnAction(e -> mergeBranch());
        Button delete = new Button("Delete…");
        delete.setOnAction(e -> deleteBranch());

        remoteBox.setPromptText("No remote");
        remoteBox.setCellFactory(list -> new RemoteCell());
        remoteBox.setButtonCell(new RemoteCell());
        // The skin falls back on the converter when the list is refilled under a shown value: never a record's text.
        remoteBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProjectVcs.RemoteInfo remote) {
                return remote == null ? "" : remoteLabel(remote);
            }

            @Override
            public ProjectVcs.RemoteInfo fromString(String text) {
                return null;
            }
        });
        Button fetch = new Button("Fetch");
        fetch.setOnAction(e -> withRemote(this::fetch));
        Button pull = new Button("Pull");
        pull.setTooltip(new Tooltip("Fetch, then merge the remote's branch of the same name into this one"));
        pull.setOnAction(e -> withRemote(this::pull));
        Button push = new Button("Push");
        push.setOnAction(e -> withRemote(this::push));
        Button addRemote = new Button("Add remote…");
        addRemote.setOnAction(e -> addRemote());
        Button terminal = new Button("Open in terminal");
        terminal.setTooltip(new Tooltip("A shell in " + projectDir));
        terminal.setOnAction(e -> openTerminal.run());

        Label branchLabel = new Label("Branch");
        branchLabel.getStyleClass().add("versions-meta");
        Label remoteLabel = new Label("Remote");
        remoteLabel.getStyleClass().add("versions-meta");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        devBar.getChildren().setAll(branchLabel, branchBox, newBranch, merge, delete, new Separator(Orientation.VERTICAL),
                remoteLabel, remoteBox, fetch, pull, push, addRemote, gap, terminal);
        devBar.setAlignment(Pos.CENTER_LEFT);
        devBar.setPadding(new Insets(0, 6, 6, 6));
    }

    /** Where <i>Open in terminal</i> goes: the Terminal tab, which the shell owns. */
    public void setOnOpenTerminal(Runnable openTerminal) {
        this.openTerminal = openTerminal == null ? () -> { } : openTerminal;
    }

    /** The view shown, for a test. */
    VersionsView view() {
        return view;
    }

    /** Switches to {@code chosen}, remembers it for this user, and redraws. */
    private void showView(VersionsView chosen) {
        if (chosen == view) return;
        VersionsView.remember(chosen);
        display(chosen);
    }

    /** Draws {@code chosen} without remembering it — {@link #showView}'s half a test may call. */
    void display(VersionsView chosen) {
        view = chosen;
        (chosen == VersionsView.DEV ? devToggle : simpleToggle).setSelected(true);
        applyView();
        shown = null;
        rebuild();
    }

    private void applyView() {
        boolean dev = view == VersionsView.DEV;
        show(nameField, !dev);
        show(message, dev);
        show(devBar, dev);
        saveButton.setText(dev ? "Commit" : "Save version");
        boolean offMain = branch != null && !"main".equals(branch);
        onBranch.setText(branch == null ? "" : "On " + branch);
        show(onBranch, !dev && offMain);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static HBox segment(String glyph, String place, Label value) {
        Label mark = new Label(glyph);
        mark.getStyleClass().add("versions-glyph");
        Label name = new Label(place);
        name.getStyleClass().add("versions-meta");
        value.getStyleClass().add("versions-title");
        HBox box = new HBox(6, mark, new VBox(0, name, value));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** Draws {@link #model}: the three places and the buttons ownership decides. */
    private void showModel() {
        here.setText(model.thisComputer());
        String copy = model.myCopy();
        myCopySegment.setVisible(copy != null);
        myCopySegment.setManaged(copy != null);
        myCopy.setText(copy == null ? "" : copy);
        model.mineSlug().ifPresent(s -> myCopy.setTooltip(new Tooltip("github.com/" + s)));
        String orig = model.original();
        originalSegment.setVisible(orig != null);
        originalSegment.setManaged(orig != null);
        original.setText(orig == null ? "" : orig);
        // A yank refuses nothing (2026-11-21): the copy is told why its release was pulled, and keeps working.
        GalleryEntry listed = listedOriginal;
        String installedTag = model.facts().installedTag();
        Optional<String> pulledLine = listed == null || installedTag == null ? Optional.empty()
                : listed.pulledLine(installedTag);
        pulled.setText(pulledLine.map(line -> "⚠ " + line).orElse(""));
        pulled.setVisible(pulledLine.isPresent());
        String to = movedTo;
        movedLine.setText(to == null ? "" : "The original moved to " + to + " on GitHub.");
        followMove.setText(to == null ? "" : "Point Original at " + to);
        moved.setVisible(to != null);

        SyncModel.Action main = model.main();
        mainAction.setText(model.label(main));
        mainAction.setOnAction(e -> act(main));
        // Save version has its own button beside the name field; the strip does not repeat it.
        mainAction.setVisible(main != SyncModel.Action.SAVE_VERSION);
        mainAction.setManaged(main != SyncModel.Action.SAVE_VERSION);
        alsoActions.getChildren().clear();
        for (SyncModel.Action a : model.also()) {
            Button b = new Button(model.label(a));
            b.setOnAction(e -> act(a));
            alsoActions.getChildren().add(b);
        }
    }

    private void act(SyncModel.Action action) {
        switch (action) {
            case SAVE_VERSION -> save();
            case PUBLISH -> openPublish();
            case SAVE_TO_MY_COPY -> saveToMyCopy();
            case SIGN_IN -> share.signIn(() -> {
                resolveIdentity();
                refresh();
            });
            case GET_UPDATE -> getUpdate(model.facts().availableTag());
            case FINISH_UPDATE -> resumeUpdate();
            case SUGGEST -> suggest();
            case STOP_FOLLOWING -> stopFollowing();
        }
    }

    /**
     * <i>Stop following…</i> (2026-10-23): after a confirmation the {@code original} remote goes, and with it the
     * update notice and <i>Suggest to author…</i> — the bot becomes the user's own. A listed fork gets the
     * catalog's pull request setting its entry's {@code "detached": true}, so Browse Bots stops saying "based on
     * …". Dev's <i>Add remote…</i> named {@code original} follows it again.
     */
    private void stopFollowing() {
        String from = model.originalSlug().map(SyncModel.Slug::toString).orElse("the original");
        Optional<SyncModel.Slug> fork = model.ownership() == SyncModel.Ownership.FORK && client != null
                ? model.mineSlug() : Optional.empty();
        Alert confirm = ThemedWindows.alert(Alert.AlertType.WARNING,
                "You will no longer hear of " + from + "'s new releases, and Suggest to author… goes: the bot "
                        + "becomes your own. Nothing in it changes."
                        + (fork.isPresent() ? "\n\nIf your copy is published, a pull request in the catalog asks "
                        + "Browse Bots to stop showing it as based on " + from + "." : "")
                        + "\n\nTo follow it again, add a remote named original with its address in Dev.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(owner);
        confirm.setHeaderText("Stop following " + from + "?");
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        run(() -> {
            vcs().removeRemote(Remote.ORIGINAL);
            // An older install's provenance file would link it again (sync's attach); the remote is the link now.
            Files.deleteIfExists(projectDir.resolve(BotSource.FILE_NAME));
            return fork.map(f -> markDetached(f, true)).orElse("");
        }, problem -> {
            available = null;
            status("No longer following " + from + "." + problem);
        });
    }

    /**
     * Opens the catalog's pull request setting, or clearing, {@code detached} on the user's fork {@code fork} when
     * the catalog lists it; {@code ""} when it does not, else a sentence saying what the catalog was asked or why
     * it could not be. Off the FX thread.
     */
    private String markDetached(SyncModel.Slug fork, boolean detached) {
        try {
            ListingStatus status = new BotPublisher(client, auth).setDetached(fork.owner(), fork.repo(), detached);
            return switch (status.state()) {
                case NOT_LISTED, UNCHANGED -> "";
                default -> " The catalog was asked to " + (detached ? "stop showing" : "show") + " it as based on its "
                        + "original: " + status.describe();
            };
        } catch (IOException e) {
            return " " + e.getMessage();
        }
    }

    // -------------------------------------------------------------------------
    // Publishing (39 §8)
    // -------------------------------------------------------------------------

    /** Opens the publish sheet on the window's right — <i>Publish…</i> here, and <i>Project ▸ Publish…</i>. */
    public void openPublish() {
        if (publishSheet == null) {
            publishSheet = new PublishSheet(owner, ctx.config(), auth, client,
                    new GitHubGallery(client, auth), new BotPublisher(client, auth), new Publishing());
        }
        javafx.scene.Node sheet = publishSheet.node();
        if (!body.getItems().contains(sheet)) {
            SplitPane.setResizableWithParent(sheet, false);
            body.getItems().add(sheet);
            body.setDividerPositions(publishDivider());
            body.getDividers().getFirst().positionProperty().addListener((o, was, now) -> dividerSave.playFromStart());
        }
        publishSheet.shown();
    }

    /** The publish sheet, null before it first opens; for a test. */
    PublishSheet sheet() {
        return publishSheet;
    }

    /** Whether the publish sheet is showing, for a test. */
    boolean publishing() {
        return publishSheet != null && body.getItems().contains(publishSheet.node());
    }

    /** Where the history/publish divider was left in this project, or two thirds across. */
    private double publishDivider() {
        if (ctx.projectSettingsService() == null) return 0.62;
        var layout = ctx.projectSettingsService().current().workspaceLayout();
        return layout == null ? 0.62 : layout.publishDividerOr(0.62);
    }

    private void savePublishDivider() {
        var settings = ctx.projectSettingsService();
        if (settings == null || body.getDividers().isEmpty()) return;
        var layout = settings.current().workspaceLayout();
        var base = layout == null
                ? new com.botmaker.core.project.StudioProjectSettings.WorkspaceLayout(null, null, null) : layout;
        settings.update(settings.current().withWorkspaceLayout(
                base.withPublishDivider(body.getDividers().getFirst().getPosition())));
    }

    /** The tab's side of a publish: the version it publishes is saved here, like every other. */
    private final class Publishing implements PublishSheet.Host {

        /**
         * Saves the project as a {@code PUBLISH} version. An unchanged project publishes the version it is at. No
         * provenance file is written since 2026-10-23: the release is the tag the publish puts on that version.
         */
        @Override
        public java.util.concurrent.Callable<ProjectVcs> prepare(PublishRequest request, String repoOwner) {
            ProjectState.Snapshot editor = ctx.state().snapshot();
            return () -> {
                Checkpoints.save(projectDir, editor, VersionOrigin.PUBLISH, request.version() + " published");
                return vcs();
            };
        }

        @Override
        public SyncModel model() {
            return model;
        }

        @Override
        public void changed() {
            shown = null;
            refresh();
        }

        @Override
        public void close() {
            if (dividerSave.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                dividerSave.stop();
                savePublishDivider();
            }
            body.getItems().remove(publishSheet.node());
        }
    }

    // -------------------------------------------------------------------------
    // Updates and suggestions (39 §7)
    // -------------------------------------------------------------------------

    /**
     * <i>Get vX.Y</i>: a {@code SAFETY} version of what the user has, the tag fetched (a moved or missing one
     * refuses), then a real merge — committed as {@code UPDATE} when git could merge every file, else the
     * conflict sheet.
     */
    private void getUpdate(String tag) {
        if (tag == null) return;
        String token = auth != null && auth.isAuthenticated() ? auth.token() : null;
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.SAFETY, "Before updating to " + tag);
            ProjectVcs vcs = vcs();
            vcs.fetchTag(Remote.ORIGINAL, tag, token);
            GalleryEntry listed = listedOriginal;
            if (listed != null && !vcs.tagCommit(tag).orElse("").equals(listed.commitOf(tag))) {
                // A listed original updates to a release the catalog pinned, and only at that commit.
                throw ProjectVcs.changedSinceApproved(tag);
            }
            return vcs.mergeTag(tag);
        }, merge -> {
            if (merge.upToDate()) {
                status("This project already has " + tag + ".");
            } else if (merge.conflicted()) {
                Platform.runLater(() -> decide(merge.conflicts(), tag));
            } else {
                finishUpdate(tag, Map.of());
            }
        });
    }

    /**
     * Reopens an update left half done: its conflict sheet, or — every file decided — its compile check. With no
     * file left to decide the editor shows the merged tree (it reloaded, or Studio reopened on it), so what the
     * user fixed there is put on disk before the check.
     */
    private void resumeUpdate() {
        if (editorBeforeMerge) {
            status("The project is still reloading on the update — try again in a moment.");
            return;
        }
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            ProjectVcs vcs = vcs();
            List<String> unresolved = vcs.unresolved();
            if (unresolved.isEmpty()) Checkpoints.flush(editor);
            return Map.entry(unresolved, Optional.ofNullable(vcs.mergeRelease()).orElse("the new release"));
        }, read -> Platform.runLater(() -> {
            if (read.getKey().isEmpty()) {
                finishUpdate(read.getValue(), Map.of());
            } else {
                decide(read.getKey(), read.getValue());
            }
        }));
    }

    private void decide(List<String> conflicts, String release) {
        decide(conflicts, release, decided -> finishUpdate(release, decided));
    }

    /** The conflict sheet over {@code conflicts}; {@code finish} gets the decisions, a cancel aborts the merge. */
    private void decide(List<String> conflicts, String theirs, Consumer<Map<String, ProjectVcs.Side>> finish) {
        ConflictSheet.show(owner, diffCards, projectDir, conflicts, "MERGE_HEAD", theirs).ifPresentOrElse(
                finish,
                () -> run(() -> {
                    vcs().abortMerge();
                    return null;
                }, done -> status("Merge cancelled — nothing changed.")));
    }

    /**
     * Applies the decisions, then compiles the merged tree before anything is committed (2026-10-23): an update
     * that compiles is committed ({@link #commitUpdate}); one that does not asks first ({@link #updateErrors}).
     */
    private void finishUpdate(String release, Map<String, ProjectVcs.Side> decided) {
        run(() -> {
            ProjectVcs vcs = vcs();
            for (var e : decided.entrySet()) vcs.resolve(e.getKey(), e.getValue());
            return TreeCompile.errors(ctx.config());
        }, errors -> {
            if (errors.isEmpty()) {
                commitUpdate(release);
            } else {
                Platform.runLater(() -> updateErrors(release, errors));
            }
        });
    }

    /**
     * The merged tree does not compile: <i>Fix them first</i> leaves the merge open and shows it in the editor —
     * <i>Finish the update…</i> checks again — <i>Finish anyway</i> commits it with the errors, and <i>Undo the
     * update</i> puts the project back as it was. Closing the sheet is <i>Fix them first</i>: nothing is lost.
     */
    private void updateErrors(String release, List<String> errors) {
        ButtonType fix = new ButtonType("Fix them first", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType anyway = new ButtonType("Finish anyway", ButtonBar.ButtonData.OTHER);
        ButtonType undo = new ButtonType("Undo the update", ButtonBar.ButtonData.OTHER);
        Alert ask = ThemedWindows.alert(Alert.AlertType.WARNING, (errors.size() == 1 ? "One error" : errors.size()
                        + " errors") + " after merging " + release + " with your changes. Fix them in the editor, "
                        + "then Finish the update… in this tab; or finish with the errors; or undo the update.",
                fix, anyway, undo);
        ask.initOwner(owner);
        ask.setHeaderText("The update does not compile");
        TextArea list = new TextArea(String.join("\n", errors));
        list.setEditable(false);
        list.setWrapText(true);
        list.setPrefRowCount(Math.min(12, errors.size() + 1));
        ask.getDialogPane().setExpandableContent(list);
        ask.getDialogPane().setExpanded(true);
        ButtonType picked = ask.showAndWait().orElse(fix);
        if (picked == anyway) {
            commitUpdate(release);
        } else if (picked == undo) {
            run(() -> {
                vcs().abortMerge();
                return null;
            }, done -> {
                status("Update undone — nothing changed.");
                ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
            });
        } else {
            editorBeforeMerge = true;
            status("Fix the errors, then Finish the update….");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        }
    }

    /**
     * Set when <i>Fix them first</i> asked for the reload: until it has run, the editor this pane belongs to still
     * holds the sources from before the merge, which must never be written over it. A reload builds a new pane.
     */
    private boolean editorBeforeMerge;

    /**
     * Commits the {@code UPDATE}. The merge contains the release's tag, which is how the project says what it is
     * at from then on ({@link BotSource}); nothing else records it.
     */
    private void commitUpdate(String release) {
        run(() -> {
            ProjectVcs vcs = vcs();
            Optional<BotSource> source = BotSource.read(projectDir);
            String by = source.map(s -> " (" + s.owner() + ")").orElse("");
            vcs.finishMerge("Updated to " + release + by);
            return null;
        }, done -> {
            askOriginal = true;
            shown = null;
            status("Updated to " + release + ".");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        });
    }

    /**
     * <i>Suggest to author…</i>: asks what the change does, saves, and opens (or finds) the pull request from
     * {@code suggest/<title>} on the user's copy ({@link Suggestion}).
     */
    private void suggest() {
        if (client == null || authorName == null) {
            status("Sign in to GitHub to suggest a change.");
            return;
        }
        TextInputDialog ask = new TextInputDialog(nameField.getText() == null ? "" : nameField.getText().strip());
        ThemedWindows.apply(ask);
        ask.initOwner(owner);
        ask.setTitle("Suggest to author");
        ask.setHeaderText("Your versions go to your copy, and the author is asked to take them.");
        ask.setContentText("What does your change do?");
        Optional<String> title = ask.showAndWait().map(String::strip).filter(t -> !t.isEmpty());
        if (title.isEmpty()) return;
        ProjectState.Snapshot editor = ctx.state().snapshot();
        SyncModel now = model;
        String token = auth.token();
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.SAVE, title.get());
            String url = new Suggestion(client).suggest(vcs(), now, ctx.config().projectName(), title.get(),
                    "Suggested from BotMaker Studio.", token);
            if (!url.isBlank()) Platform.runLater(() -> BrowserLauncher.open(url));
            return url;
        }, url -> {
            nameField.clear();
            shown = null;
            status(url.isBlank() ? "Suggestion sent." : "Suggestion ready: " + url);
        });
    }

    // -------------------------------------------------------------------------
    // Reading
    // -------------------------------------------------------------------------

    /**
     * Puts the editor's sources on disk, then reads the history and the unsaved files again, off the FX thread.
     * Called when the tab is shown and after every action here.
     */
    public void refresh() {
        ProjectState.Snapshot editor = ctx.state().snapshot();
        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        ProjectVcs vcs = vcs();
                        // Mid-update the disk holds the merge; the editor's older sources must not land on it.
                        if (!vcs.merging()) Checkpoints.flush(editor);
                        SyncModel read = sync(vcs);
                        return new Snapshot(read, vcs.history(), vcs.isRepo() ? vcs.branch() : null,
                                vcs.branches(), vcs.remotes());
                    } catch (Exception ex) {
                        return new Snapshot(SyncModel.of(SyncModel.Facts.none()), List.of(), null, List.of(),
                                List.of());
                    }
                })
                .thenAccept(read -> Platform.runLater(() -> {
                    model = read.model();
                    unsaved = model.facts().unsaved();
                    history = read.history();
                    branch = read.branch();
                    showModel();
                    showBranches(read.branches(), read.remotes());
                    applyView();
                    rebuild();
                }));
    }

    /** What one refresh read: the strip, the history, and Dev's branches and remotes. */
    private record Snapshot(SyncModel model, List<CommitInfo> history, String branch, List<String> branches,
                            List<ProjectVcs.RemoteInfo> remotes) {}

    private void showBranches(List<String> branches, List<ProjectVcs.RemoteInfo> remotes) {
        drawingBranches = true;
        try {
            branchBox.getItems().setAll(branches);
            branchBox.setValue(branch);
        } finally {
            drawingBranches = false;
        }
        String picked = remoteBox.getValue() == null ? null : remoteBox.getValue().name();
        remoteBox.getItems().setAll(remotes);
        remotes.stream().filter(r -> r.name().equals(picked)).findFirst()
                .or(() -> remotes.stream().filter(r -> r.name().equals(Remote.MINE.id())).findFirst())
                .or(() -> remotes.stream().findFirst())
                .ifPresent(remoteBox::setValue);
    }

    /** The catalog's bots: the session's read, or the kept one when GitHub is slow to answer. Blocking. */
    private static List<GalleryEntry> catalogBots() {
        CatalogClient client = CatalogClient.session();
        // copy(): completing the session's shared answer here would make the kept catalog everybody's.
        return client.fetch().copy().completeOnTimeout(client.kept(), 10, TimeUnit.SECONDS).join().bots();
    }

    /**
     * Reads the three places off git (and, once per pane, the original's releases off the network). A project
     * installed from a zip is linked to its original here, the first time the strip needs it ({@code 39} §7).
     * Off the FX thread.
     */
    private SyncModel sync(ProjectVcs vcs) throws Exception {
        boolean updating = vcs.merging();
        Optional<BotSource> source = BotSource.read(projectDir);
        String token = auth != null && auth.isAuthenticated() ? auth.token() : null;
        String originalUrl = vcs.remoteUrl(Remote.ORIGINAL);
        boolean ownRelease = source.isPresent() && SyncModel.ownProvenance(
                new SyncModel.Slug(source.get().owner(), source.get().repo()),
                SyncModel.slug(vcs.remoteUrl(Remote.MINE)), authorName);
        if (originalUrl == null && source.isPresent() && !ownRelease) {
            originalUrl = BotInstaller.cloneUrl(source.get().owner(), source.get().repo());
            if (!attachTried && !updating) {
                attachTried = true;
                try {
                    vcs.attach(originalUrl, source.get().tag(),
                            "Linked to " + source.get().slug() + " " + source.get().tag(), token);
                } catch (IOException e) {
                    attachTried = false;
                    System.err.println("Versions: could not link to the original yet: " + e.getMessage());
                }
            }
        }
        String installed = source.map(BotSource::tag).orElse(null);
        if (askOriginal && vcs.remoteUrl(Remote.ORIGINAL) != null) {
            askOriginal = false;
            Optional<SyncModel.Slug> at = SyncModel.slug(vcs.remoteUrl(Remote.ORIGINAL));
            GalleryEntry listed = at.flatMap(s -> GitHubGallery.find(catalogBots(), s.owner(), s.repo()))
                    .orElse(null);
            listedOriginal = listed;
            // Found by a former slug: the repository was renamed or transferred, and upstream is offered the new one.
            movedTo = listed != null && at.isPresent() && !listed.slug().equalsIgnoreCase(at.get().toString())
                    ? listed.slug() : null;
            try {
                available = listed != null ? SyncModel.newest(listed.approvedTags(), installed)
                        : SyncModel.newest(vcs.remoteTags(Remote.ORIGINAL, token), installed);
            } catch (IOException e) {
                System.err.println("Versions: " + e.getMessage());
            }
        }
        int unsavedNow = vcs.status().labelled().size();
        boolean beside = vcs.hasRemoteBranch(Remote.MINE, "studio/" + vcs.branch());
        // A studio/ line merged into its branch on GitHub (a pull request) has nothing of its own left: it is
        // deleted there, and pushes go to the branch again (2026-10-25).
        if (beside && token != null && vcs.mergedInto(Remote.MINE, "studio/" + vcs.branch(), vcs.branch())) {
            try {
                vcs.deleteRemoteBranch(Remote.MINE, "studio/" + vcs.branch(), token);
                beside = false;
            } catch (IOException e) {
                System.err.println("Versions: could not delete the merged studio/" + vcs.branch() + ": "
                        + e.getMessage());
            }
        }
        SyncModel.Facts facts = new SyncModel.Facts(authorName, vcs.remoteUrl(Remote.MINE), originalUrl,
                unsavedNow, -1, installed, available, updating, beside);
        SyncModel first = SyncModel.of(facts);
        if (facts.mineUrl() == null) return first;
        int notIn = vcs.notIn(Remote.MINE, first.remoteBranch(vcs.branch()));
        return SyncModel.of(new SyncModel.Facts(facts.login(), facts.mineUrl(), originalUrl, unsavedNow, notIn,
                installed, available, updating, beside));
    }

    private void rebuild() {
        Timeline.Row keep = shown;
        List<Timeline.Row> rows = view == VersionsView.DEV
                ? Timeline.all(history, unsaved)
                : Timeline.rows(history, unsaved, expanded);
        timeline.getItems().setAll(rows);
        Timeline.Row again = keep == null ? null : rows.stream().filter(r -> same(r, keep)).findFirst().orElse(null);
        if (again == null && !rows.isEmpty() && !(rows.getFirst() instanceof Timeline.Fold)) again = rows.getFirst();
        if (again != null) {
            timeline.getSelectionModel().select(again);
        } else {
            showNothing();
        }
    }

    private static boolean same(Timeline.Row a, Timeline.Row b) {
        if (a instanceof Timeline.Unsaved && b instanceof Timeline.Unsaved) return true;
        return a instanceof Timeline.Version va && b instanceof Timeline.Version vb
                && va.commit().sha().equals(vb.commit().sha());
    }

    private void select(Timeline.Row row) {
        switch (row) {
            case null -> { }
            case Timeline.Fold fold -> {
                // A fold is a toggle, not a version: open or close it and keep what was shown.
                if (!expanded.remove(fold.key())) expanded.add(fold.key());
                Platform.runLater(this::rebuild);
            }
            case Timeline.Unsaved u -> {
                shown = u;
                detailTitle.setText("Unsaved changes — " + u.files() + (u.files() == 1 ? " file" : " files"));
                restore.setDisable(true);
                rename.setDisable(true);
                loadFiles(() -> vcs().status().labelled(), true);
            }
            case Timeline.Version v -> {
                shown = v;
                CommitInfo c = v.commit();
                detailTitle.setText(c.title() + " · " + c.origin().displayName() + " · " + WHEN.format(c.when()));
                restore.setDisable(false);
                rename.setDisable(false);
                rename.setText(c.name() == null ? "Name…" : "Rename…");
                loadFiles(() -> vcs().changes(c.sha()), false);
            }
        }
    }

    private void showNothing() {
        shown = null;
        detailTitle.setText("Pick a version to see what it changed.");
        restore.setDisable(true);
        rename.setDisable(true);
        files.setRoot(null);
        clearFile();
    }

    private void clearFile() {
        shownFile = null;
        shownChanged = null;
        cards.setContent(null);
        restoreFile.setVisible(false);
        show(discardFile, false);
    }

    @FunctionalInterface
    private interface Read<T> {
        T read() throws Exception;
    }

    private void loadFiles(Read<SortedMap<String, VcsFileStatus>> read, boolean discardable) {
        clearFile();
        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return read.read();
                    } catch (Exception ex) {
                        return null;
                    }
                })
                .thenAccept(changed -> Platform.runLater(() -> {
                    files.setRoot(ChangedFile.tree(changed, discardable));
                    files.getRoot().getChildren().stream().findFirst()
                            .ifPresent(first -> files.getSelectionModel().select(firstFile(first)));
                }));
    }

    private static TreeItem<ChangedFile> firstFile(TreeItem<ChangedFile> item) {
        return item.getValue().isFile() || item.getChildren().isEmpty()
                ? item : firstFile(item.getChildren().getFirst());
    }

    /**
     * Reads both sides of {@code path} for the shown row and compares them off the FX thread, then draws the
     * cards on it. A file that cannot be read shows why.
     */
    private void showDiff(String path) {
        Timeline.Row row = shown;
        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return read(row, path);
                    } catch (Exception ex) {
                        return new DiffCards.Input(path, new VersionReader.Sides(path, path, null, null), null,
                                "Could not read " + path + ": " + ShareActions.rootMessage(ex));
                    }
                })
                .thenAccept(in -> Platform.runLater(() -> {
                    if (row != shown) return;
                    shownFile = in;
                    restoreFile.setVisible(row instanceof Timeline.Version
                            && (in.sides().after() != null || in.sides().before() != null));
                    restoreFile.setText(in.sides().after() == null ? "Bring this file back" : "Restore this file");
                    drawCards(row, in);
                }));
    }

    /** Draws {@code in}'s cards for {@code row}, as {@link #onlyDifferences} says. */
    private void drawCards(Timeline.Row row, DiffCards.Input in) {
        diffCards.setOnlyDifferences(onlyDifferences.isSelected());
        try {
            cards.setContent(diffCards.build(in, new CardActions(row, in)));
        } catch (RuntimeException ex) {
            // A drawing bug costs the cards, never the diff: the text is always there to show.
            cards.setContent(diffCards.build(new DiffCards.Input(in.path(), in.sides(), null, in.textDiff()),
                    new CardActions(row, in)));
        }
    }

    private DiffCards.Input read(Timeline.Row row, String path) throws Exception {
        VersionReader reader = new VersionReader(projectDir);
        VersionReader.Sides sides;
        String text;
        if (row instanceof Timeline.Version v) {
            sides = reader.version(v.commit().sha(), path);
            text = vcs().diff(v.commit().sha(), path);
        } else {
            sides = reader.unsaved(path);
            text = vcs().diff(path);
        }
        // Dev reads the unified Java diff; Simple reads blocks (39 §9).
        boolean asBlocks = view != VersionsView.DEV && DiffCards.isJava(path);
        BlockDiff.FileDiff blocks = asBlocks ? BlockDiff.of(sides.beforeText(), sides.afterText()) : null;
        return new DiffCards.Input(path, sides, blocks, text);
    }

    /** The cards shown, for a test; null while none are. */
    Node cardsNode() {
        return cards.getContent();
    }

    /**
     * What a function card may put back, for the row it is drawn for: a version gives back the function as it
     * left that version (or as it was before, when that version deleted it); the unsaved row gives back the
     * last saved one. Only in the file the editor has open — a function is restored as an edit, and an edit is
     * made to the open file.
     */
    private final class CardActions implements DiffCards.Actions {

        private final Timeline.Row row;
        private final DiffCards.Input in;

        CardActions(Timeline.Row row, DiffCards.Input in) {
            this.row = row;
            this.in = in;
        }

        private String source(BlockDiff.MethodChange change) {
            boolean takeBefore = row instanceof Timeline.Unsaved || change.kind() == BlockDiff.Mark.REMOVED;
            if (row instanceof Timeline.Unsaved && change.kind() == BlockDiff.Mark.ADDED) return null;
            return takeBefore ? in.sides().beforeText() : in.sides().afterText();
        }

        @Override
        public String restoreLabel(BlockDiff.MethodChange change) {
            if (source(change) == null || !isOpen(in.path()) || ctx.codeEditorService() == null) return null;
            boolean present = ctx.state().getCompilationUnit()
                    .map(cu -> BlockDiff.methods(cu).containsKey(change.signature())).orElse(false);
            return present ? "Restore this function" : "Add this function back";
        }

        @Override
        public void restoreFunction(BlockDiff.MethodChange change) {
            String source = source(change);
            if (source == null || ctx.codeEditorService() == null) return;
            EditResult result = ctx.codeEditorService().edit(new CanvasEdit.RestoreMethod(source, change.signature()));
            status(result instanceof EditResult.Refused refused ? refused.reason()
                    : "Put " + change.name() + "() back — ↶ undoes it.");
            Platform.runLater(VersionsPane.this::refresh);
        }
    }

    private boolean isOpen(String path) {
        var active = ctx.state().getActiveFile();
        return active != null && active.getPath() != null
                && active.getPath().toAbsolutePath().normalize().equals(projectDir.resolve(path).normalize());
    }

    /**
     * <i>Restore this file</i>: the open file is replaced as one edit; any other is written after a safety
     * version of everything, and the project reloads ({@code 39} §6).
     */
    private void restoreFile() {
        DiffCards.Input in = shownFile;
        if (in == null || !(shown instanceof Timeline.Version)) return;
        byte[] bytes = in.sides().after() != null ? in.sides().after() : in.sides().before();
        if (bytes == null) return;
        if (isOpen(in.path()) && DiffCards.isJava(in.path()) && ctx.codeEditorService() != null) {
            EditResult result = ctx.codeEditorService().edit(new CanvasEdit.RestoreFile(new String(bytes, StandardCharsets.UTF_8)));
            status(result instanceof EditResult.Refused refused ? refused.reason()
                    : "Restored " + in.path() + " — ↶ undoes it.");
            Platform.runLater(this::refresh);
            return;
        }
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.SAFETY, "Before restoring " + in.path());
            Path target = projectDir.resolve(in.path());
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            return null;
        }, ignored -> {
            status("Restored " + in.path() + ".");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        });
    }

    // -------------------------------------------------------------------------
    // Actions
    // -------------------------------------------------------------------------

    private void save() {
        boolean dev = view == VersionsView.DEV;
        // Dev's box is a whole commit message; its first line is the title the timeline shows.
        String typed = dev ? message.getText() : nameField.getText();
        String label = typed == null ? "" : typed.strip();
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> Checkpoints.save(projectDir, editor, VersionOrigin.SAVE, label), sha -> {
            nameField.clear();
            message.clear();
            if (sha != null) shown = null; // the refresh then shows the version just saved

            status(sha == null ? "Nothing to save — no change since the last version."
                    : dev ? "Committed " + sha + "."
                    : "Saved" + (label.isEmpty() ? "." : " “" + label + "”."));
        });
    }

    // -------------------------------------------------------------------------
    // Dev: branches and remotes (39 §9)
    // -------------------------------------------------------------------------

    private String token() {
        return auth != null && auth.isAuthenticated() ? auth.token() : null;
    }

    /**
     * Switches branch: an {@code AUTO} version of what is unsaved first, then the checkout, then a reload — only
     * when the files changed (2026-10-25): a branch at the same version leaves the editor as it is.
     */
    private void switchBranch(String name) {
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.AUTO, "Before switching to " + name);
            return vcs().switchTo(name);
        }, changed -> {
            shown = null;
            status("On " + name + ".");
            if (changed > 0) ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent(
                    Optional.of(new CoreApplicationEvents.BranchSwitch(name, changed))));
        });
    }

    private void newBranch() {
        ask("New branch", "A branch starts here, at the current version, and you switch to it.", "Name:", "")
                .ifPresent(name -> {
                    ProjectState.Snapshot editor = ctx.state().snapshot();
                    run(() -> {
                        Checkpoints.save(projectDir, editor, VersionOrigin.AUTO, "Before branching " + name);
                        ProjectVcs vcs = vcs();
                        vcs.createBranch(name);
                        vcs.switchTo(name);
                        return null;
                    }, done -> status("On the new branch " + name + "."));
                });
    }

    private Optional<String> pickOtherBranch(String title, String header) {
        List<String> others = branchBox.getItems().stream().filter(b -> !b.equals(branch)).toList();
        if (others.isEmpty()) {
            status("There is no other branch.");
            return Optional.empty();
        }
        ChoiceDialog<String> dialog = new ChoiceDialog<>(others.getFirst(), others);
        ThemedWindows.apply(dialog);
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText("Branch:");
        return dialog.showAndWait();
    }

    /** Merges another branch into this one — the §7 merge and conflict sheet, committed as a {@code SAVE}. */
    private void mergeBranch() {
        pickOtherBranch("Merge a branch", "Merge a branch's versions into " + branch + ".")
                .ifPresent(other -> mergeFrom("refs/heads/" + other, other, "Merged " + other + " into " + branch));
    }

    /**
     * A {@code SAFETY} version, then {@code ref} merged uncommitted; a clean merge is committed with
     * {@code label}, a conflicted one opens the sheet with {@code theirs} naming the other side.
     */
    private void mergeFrom(String ref, String theirs, String label) {
        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.SAFETY, "Before merging " + theirs);
            return vcs().mergeRef(ref);
        }, merge -> {
            if (merge.upToDate()) {
                status("Already up to date with " + theirs + ".");
            } else if (merge.conflicted()) {
                Platform.runLater(() -> decide(merge.conflicts(), theirs, decided -> finishMerge(decided, label)));
            } else {
                finishMerge(Map.of(), label);
            }
        });
    }

    private void finishMerge(Map<String, ProjectVcs.Side> decided, String label) {
        run(() -> {
            ProjectVcs vcs = vcs();
            for (var e : decided.entrySet()) vcs.resolve(e.getKey(), e.getValue());
            return vcs.finishMerge(VersionOrigin.SAVE, label);
        }, sha -> {
            shown = null;
            status(label + ".");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        });
    }

    /**
     * Deletes a merged branch here and, when the user's copy on GitHub has it and the box stays ticked, there
     * too (2026-10-25): a branch left on GitHub outlives the one here. GitHub's is offered only when everything
     * it had by the last fetch is in this branch, and its delete is leased on that commit
     * ({@link ProjectVcs#deleteRemoteBranch}), so nothing only GitHub has is lost.
     */
    private void deleteBranch() {
        Optional<String> picked = pickOtherBranch("Delete a branch",
                "Only a branch whose versions another branch has can be deleted.");
        if (picked.isEmpty()) return;
        String name = picked.get();
        // Someone else's bot pushes beside the author's branches, as studio/<name>: never a fork's main itself.
        boolean own = model.ownership() != SyncModel.Ownership.OTHERS && model.ownership() != SyncModel.Ownership.FORK;
        List<String> candidates = own ? List.of(name, "studio/" + name) : List.of("studio/" + name);
        run(() -> {
            ProjectVcs vcs = vcs();
            return candidates.stream().filter(b -> vcs.inLocal(Remote.MINE, b, name)).findFirst().orElse("");
        }, there -> confirmDelete(name, there));
    }

    /** The delete itself, after asking when {@code there} (empty for none) is the branch's copy on GitHub. */
    private void confirmDelete(String name, String there) {
        CheckBox alsoThere = new CheckBox("Also delete it on GitHub (" + Remote.MINE.id() + "/" + there + ")");
        alsoThere.setSelected(true);
        if (!there.isEmpty()) {
            Alert confirm = ThemedWindows.alert(Alert.AlertType.CONFIRMATION, "", ButtonType.OK, ButtonType.CANCEL);
            confirm.initOwner(owner);
            confirm.setHeaderText("Delete the branch " + name + "?");
            confirm.getDialogPane().setContent(new VBox(8,
                    new Label("Its versions stay in the branches that merged them."), alsoThere));
            if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        }
        boolean remote = !there.isEmpty() && alsoThere.isSelected();
        String token = token();
        run(() -> {
            ProjectVcs vcs = vcs();
            vcs.deleteBranch(name);
            if (remote) vcs.deleteRemoteBranch(Remote.MINE, there, token);
            return null;
        }, done -> status("Deleted " + name + (remote ? " here and on GitHub." : ".")));
    }

    private void withRemote(Consumer<ProjectVcs.RemoteInfo> action) {
        ProjectVcs.RemoteInfo remote = remoteBox.getValue();
        if (remote == null) {
            status("Add a remote first.");
            return;
        }
        action.accept(remote);
    }

    private void fetch(ProjectVcs.RemoteInfo remote) {
        String token = token();
        run(() -> {
            vcs().fetch(remote.name(), token);
            return null;
        }, done -> status("Fetched " + remote.name() + "."));
    }

    /** Fetch, then the remote's branch of this branch's name merged in, as {@link #mergeBranch} merges. */
    private void pull(ProjectVcs.RemoteInfo remote) {
        String token = token();
        String from = remote.name() + "/" + branch;
        run(() -> {
            vcs().fetch(remote.name(), token);
            return null;
        }, done -> mergeFrom("refs/remotes/" + from, from, "Pulled " + from));
    }

    /**
     * Pushes this branch — to {@code mine} as the strip would ({@code studio/<branch>} on someone else's bot),
     * to any other remote under its own name. Never forced.
     */
    private void push(ProjectVcs.RemoteInfo remote) {
        String token = token();
        String there = remote.name().equals(Remote.MINE.id()) ? model.remoteBranch(branch) : branch;
        run(() -> vcs().push(remote.name(), there, token, false), pushed -> status("Pushed " + pushed
                + " to " + remote.name() + "/" + there + "."));
    }

    private void addRemote() {
        Dialog<ButtonType> dialog = new Dialog<>();
        ThemedWindows.apply(dialog);
        dialog.initOwner(owner);
        dialog.setTitle("Add remote");
        dialog.setHeaderText("An HTTPS address, with no user name or token in it.");
        TextField name = new TextField();
        name.setPromptText("backup");
        TextField url = new TextField();
        url.setPromptText("https://github.com/you/bot.git");
        url.setPrefColumnCount(32);
        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(8);
        form.addRow(0, new Label("Name:"), name);
        form.addRow(1, new Label("Address:"), url);
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        String n = name.getText() == null ? "" : name.getText().strip();
        String u = url.getText() == null ? "" : url.getText().strip();
        // Adding original back follows it again: a listed fork's entry loses the detached it got on Stop following.
        Optional<SyncModel.Slug> mine = n.equals(Remote.ORIGINAL.id()) && client != null && authorName != null
                ? SyncModel.slug(vcs().remoteUrl(Remote.MINE)).filter(s -> s.owner().equalsIgnoreCase(authorName))
                : Optional.empty();
        run(() -> {
            vcs().addRemote(n, u);
            return mine.map(f -> markDetached(f, false)).orElse("");
        }, problem -> {
            if (n.equals(Remote.ORIGINAL.id())) askOriginal = true;
            status("Added " + n + "." + problem);
        });
    }

    private Optional<String> ask(String title, String header, String prompt, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        ThemedWindows.apply(dialog);
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(prompt);
        return dialog.showAndWait().map(String::strip).filter(s -> !s.isEmpty());
    }

    /** A remote in Dev's list: its name and how this branch stands there; the address as a tooltip. */
    private static final class RemoteCell extends ListCell<ProjectVcs.RemoteInfo> {
        @Override
        protected void updateItem(ProjectVcs.RemoteInfo remote, boolean empty) {
            super.updateItem(remote, empty);
            if (empty || remote == null) {
                setText(null);
                setTooltip(null);
                return;
            }
            setText(remoteLabel(remote));
            setTooltip(new Tooltip(remote.url()));
        }
    }

    /**
     * A remote as Dev's list says it (2026-10-25: a record's text showed): {@code upstream — LiQiyeDev/Firestone ·
     * 4 versions to pull}; its address when it is no GitHub repository.
     */
    static String remoteLabel(ProjectVcs.RemoteInfo remote) {
        String where = SyncModel.slug(remote.url()).map(s -> s.owner() + "/" + s.repo()).orElse(remote.url());
        return remote.name() + " — " + where + " · " + standing(remote.ahead(), remote.behind());
    }

    /** How this branch stands on a remote, in words; {@code ahead} below 0 when it was never read. */
    static String standing(int ahead, int behind) {
        if (ahead < 0 || behind < 0) return "not read yet";
        if (ahead == 0 && behind == 0) return "up to date";
        List<String> parts = new ArrayList<>();
        if (ahead > 0) parts.add(versions(ahead) + " to push");
        if (behind > 0) parts.add((parts.isEmpty() ? versions(behind) : String.valueOf(behind)) + " to pull");
        return String.join(", ", parts);
    }

    private static String versions(int n) {
        return n + (n == 1 ? " version" : " versions");
    }

    private void restoreTo(CommitInfo target) {
        Alert confirm = ThemedWindows.alert(Alert.AlertType.WARNING,
                "Put the whole project back as it was at “" + target.title() + "” ("
                        + WHEN.format(target.when()) + ")?\n\nWhat you have now is saved first as a version, so "
                        + "nothing is lost — you can come back to it from this list. The project reloads.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(owner);
        confirm.setHeaderText("Restore the project to this version?");
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;

        ProjectState.Snapshot editor = ctx.state().snapshot();
        run(() -> {
            Checkpoints.flush(editor);
            vcs().restoreTo(target.sha());
            return null;
        }, ignored -> {
            status("Restored to “" + target.title() + "”.");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        });
    }

    private void name(CommitInfo target) {
        TextInputDialog dialog = new TextInputDialog(target.name() == null ? "" : target.name());
        ThemedWindows.apply(dialog);
        dialog.initOwner(owner);
        dialog.setTitle("Name this version");
        dialog.setHeaderText("A name makes this version a milestone in the list.");
        dialog.setContentText("Name (empty to remove):");
        dialog.showAndWait().ifPresent(text -> run(() -> {
            vcs().name(target.sha(), text);
            return null;
        }, ignored -> status(text.isBlank() ? "Name removed." : "Named “" + text.strip() + "”.")));
    }

    private void discard(ChangedFile file) {
        boolean isNew = file.status().uncommitted();
        Alert confirm = ThemedWindows.alert(Alert.AlertType.WARNING,
                (isNew ? "Delete the new file “" : "Discard your changes to “") + file.path() + "”?"
                        + (isNew ? "" : "\n\nIt goes back to how the last version had it."),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(owner);
        confirm.setHeaderText(isNew ? "Delete new file?" : "Discard changes?");
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;

        run(() -> {
            if (isNew) {
                Files.deleteIfExists(projectDir.resolve(file.path()));
            } else {
                vcs().discard(file.path());
            }
            return null;
        }, ignored -> {
            status((isNew ? "Deleted " : "Discarded changes to ") + file.path() + ".");
            ctx.eventBus().publish(new CoreApplicationEvents.ProjectReloadRequestedEvent());
        });
    }

    // -------------------------------------------------------------------------
    // Plumbing
    // -------------------------------------------------------------------------

    private ProjectVcs vcs() {
        return new ProjectVcs(projectDir, authorName, authorEmail);
    }

    /** Reads the signed-in login, which is both the commit author and who {@link SyncModel} decides for. */
    private void resolveIdentity() {
        if (auth == null || client == null || !auth.isAuthenticated()) {
            authorName = null;
            authorEmail = null;
            showAccount();
            return;
        }
        auth.login(client).thenAccept(login -> {
            if (login != null && !login.isBlank()) {
                authorName = login;
                authorEmail = login + "@users.noreply.github.com";
                Platform.runLater(() -> {
                    showAccount();
                    refresh();
                });
            }
        });
    }

    /**
     * The GitHub account button: who is signed in, or the way to sign in. It was a round button on the main
     * toolbar until 2026-09-26; this tab is the only thing the account serves, so it lives here.
     */
    private void showAccount() {
        if (auth == null || client == null) {
            show(account, false);
            return;
        }
        boolean signedIn = auth.isAuthenticated() && authorName != null;
        account.setText(signedIn ? "GitHub: " + authorName
                : auth.isAuthenticated() ? "GitHub account" : "Sign in to GitHub");
        account.setTooltip(new Tooltip(signedIn
                ? "Signed in to GitHub as " + authorName + " — your saves are authored as you. Click to switch or sign out."
                : "Sign in to save to your own copy on GitHub, publish, and suggest changes to an author."));
    }

    /**
     * <i>Save to my copy</i>: saves first — a push carries a real version, never an unsaved tree — then makes
     * sure {@code mine} exists and pushes to it ({@link MyCopy}).
     */
    private void saveToMyCopy() {
        if (auth == null || client == null || !auth.isAuthenticated() || authorName == null) {
            status("Sign in to GitHub to save to your copy.");
            return;
        }
        String label = nameField.getText() == null ? "" : nameField.getText().strip();
        ProjectState.Snapshot editor = ctx.state().snapshot();
        SyncModel now = model;
        run(() -> {
            Checkpoints.save(projectDir, editor, VersionOrigin.SAVE, label.isEmpty() ? "Saved to my copy" : label);
            return new MyCopy(client).save(vcs(), now, ctx.config().projectName(), auth.token());
        }, message -> {
            nameField.clear();
            shown = null;
            status(message);
        });
    }

    /** Points {@code upstream} at the slug the catalog lists the original under now; the pom stays as it is. */
    private void followMove() {
        String to = movedTo;
        if (to == null) return;
        run(() -> {
            ProjectVcs vcs = vcs();
            String was = vcs.remoteUrl(Remote.ORIGINAL);
            // The form it had stays: a remote cloned over SSH keeps the key it fetches with.
            boolean ssh = was != null && !was.strip().startsWith("https://");
            vcs.setRemote(Remote.ORIGINAL, (ssh ? "git@github.com:" : "https://github.com/") + to + ".git");
            return null;
        }, done -> {
            movedTo = null;
            askOriginal = true;
            status("Original now points at " + to + ".");
        });
    }

    private <T> void run(Read<T> action, Consumer<T> onSuccess) {
        setBusy(true);
        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return action.read();
                    } catch (Exception ex) {
                        throw new RuntimeException(ex.getMessage(), ex);
                    }
                })
                .whenComplete((result, err) -> Platform.runLater(() -> {
                    setBusy(false);
                    if (err != null) {
                        status("Failed: " + ShareActions.rootMessage(err));
                    } else {
                        onSuccess.accept(result);
                        refresh();
                    }
                }));
    }

    private void setBusy(boolean busy) {
        progress.setVisible(busy);
    }

    private void status(String text) {
        status.setText(text);
    }

    /** The mark beside a version: what kind it is, at a glance. */
    static String glyph(CommitInfo c) {
        if (c.name() != null) return "★";
        return switch (c.origin()) {
            case SAVE -> "★";
            case AI -> "✦";
            case UPDATE -> "↓";
            case PUBLISH -> "⇪";
            case INSTALL, CREATE -> "◆";
            case RESTORE -> "↺";
            case AUTO, SAFETY, SAVED_STATE, UNKNOWN -> "•";
        };
    }

    /** "5 min ago", "3 h ago", else the date: how long ago matters more than when, for recent versions. */
    static String ago(Instant when, Instant now) {
        Duration d = Duration.between(when, now);
        if (d.toMinutes() < 1) return "just now";
        if (d.toHours() < 1) return d.toMinutes() + " min ago";
        if (d.toDays() < 1) return d.toHours() + " h ago";
        return WHEN.format(when);
    }

    // -------------------------------------------------------------------------
    // Cells
    // -------------------------------------------------------------------------

    private final class RowCell extends ListCell<Timeline.Row> {
        @Override
        protected void updateItem(Timeline.Row row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            setContextMenu(null);
            setTooltip(null);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            switch (row) {
                case Timeline.Unsaved u -> {
                    Label glyph = new Label("●");
                    glyph.getStyleClass().addAll("versions-glyph", "versions-unsaved");
                    Label title = new Label("Unsaved changes (" + u.files() + ")");
                    title.getStyleClass().addAll("versions-title", "versions-unsaved");
                    setGraphic(line(glyph, title, null));
                }
                case Timeline.Fold f -> {
                    Label title = new Label((f.expanded() ? "▾ " : "▸ ") + f.label());
                    title.getStyleClass().add("versions-fold");
                    setGraphic(title);
                }
                case Timeline.Version v -> {
                    CommitInfo c = v.commit();
                    Label glyph = new Label(glyph(c));
                    glyph.getStyleClass().add("versions-glyph");
                    Label title = new Label(c.title());
                    title.getStyleClass().add("versions-title");
                    if (c.milestone()) title.getStyleClass().add("versions-title--milestone");
                    String tags = c.tags().isEmpty() ? "" : " · " + String.join(", ", c.tags());
                    // Dev reads every commit as git has it: the short SHA and the author before the rest.
                    String who = view == VersionsView.DEV ? c.shortSha() + " · " + c.author() + " · " : "";
                    Label meta = new Label(who + c.origin().displayName() + " · " + ago(c.when(), Instant.now()) + tags);
                    meta.getStyleClass().add("versions-meta");
                    HBox line = line(glyph, title, meta);
                    if (v.quiet()) line.getStyleClass().add("versions-quiet");
                    setGraphic(line);
                    setTooltip(new Tooltip(c.message() + "\n" + c.shortSha() + " · " + c.author()));
                    setContextMenu(versionMenu(c));
                }
            }
        }

        private HBox line(Label glyph, Label title, Label meta) {
            VBox text = meta == null ? new VBox(title) : new VBox(1, title, meta);
            HBox box = new HBox(6, glyph, text);
            box.setAlignment(Pos.CENTER_LEFT);
            return box;
        }

        private ContextMenu versionMenu(CommitInfo c) {
            MenuItem restoreItem = new MenuItem("Restore project to here…");
            restoreItem.setOnAction(e -> restoreTo(c));
            MenuItem nameItem = new MenuItem(c.name() == null ? "Name this version…" : "Rename this version…");
            nameItem.setOnAction(e -> name(c));
            ContextMenu menu = new ContextMenu(restoreItem, nameItem);
            if (view == VersionsView.DEV) {
                MenuItem copy = new MenuItem("Copy SHA");
                copy.setOnAction(e -> {
                    ClipboardContent content = new ClipboardContent();
                    content.putString(c.sha());
                    Clipboard.getSystemClipboard().setContent(content);
                    status("Copied " + c.shortSha() + ".");
                });
                menu.getItems().add(copy);
            }
            return menu;
        }
    }

    /** A node of the files tree: a directory (a path segment) or a changed file with how it changed. */
    record ChangedFile(String label, String path, VcsFileStatus status, boolean discardable) {

        boolean isFile() {
            return path != null;
        }

        /** The tree of {@code changed}, grouped by directory; a one-line note when it is empty or unreadable. */
        static TreeItem<ChangedFile> tree(SortedMap<String, VcsFileStatus> changed, boolean discardable) {
            TreeItem<ChangedFile> root = new TreeItem<>(new ChangedFile("", null, null, false));
            root.setExpanded(true);
            if (changed == null || changed.isEmpty()) {
                String note = changed == null ? "Could not read this version." : "No file changed.";
                root.getChildren().add(new TreeItem<>(new ChangedFile(note, null, null, false)));
                return root;
            }
            changed.forEach((path, status) -> insert(root, path, status, discardable));
            return root;
        }

        private static void insert(TreeItem<ChangedFile> root, String path, VcsFileStatus status, boolean discardable) {
            String[] segments = path.split("/");
            TreeItem<ChangedFile> node = root;
            for (int i = 0; i < segments.length; i++) {
                String segment = segments[i];
                if (i == segments.length - 1) {
                    node.getChildren().add(new TreeItem<>(new ChangedFile(segment, path, status, discardable)));
                    return;
                }
                TreeItem<ChangedFile> dir = node.getChildren().stream()
                        .filter(c -> !c.getValue().isFile() && c.getValue().label().equals(segment))
                        .findFirst().orElse(null);
                if (dir == null) {
                    dir = new TreeItem<>(new ChangedFile(segment, null, null, false));
                    dir.setExpanded(true);
                    node.getChildren().add(dir);
                }
                node = dir;
            }
        }
    }

    private final class FileCell extends TreeCell<ChangedFile> {
        @Override
        protected void updateItem(ChangedFile item, boolean empty) {
            super.updateItem(item, empty);
            setContextMenu(null);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            if (!item.isFile()) {
                setText(item.label());
                setGraphic(null);
                return;
            }
            Label name = new Label(item.label());
            Label tag = new Label(item.status().label());
            tag.setStyle("-fx-text-fill: " + item.status().color() + "; -fx-font-size: 10px;");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox row = new HBox(6, name, spacer, tag);
            row.setAlignment(Pos.CENTER_LEFT);
            setText(null);
            setGraphic(row);
            if (item.discardable()) {
                MenuItem discardItem = new MenuItem(item.status().uncommitted()
                        ? "Delete this new file…" : "Discard changes…");
                discardItem.setOnAction(e -> discard(item));
                setContextMenu(new ContextMenu(discardItem));
            }
        }
    }
}
