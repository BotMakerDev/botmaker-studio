// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.calls.CalledBot;
import com.botmaker.core.calls.CallCandidates;
import com.botmaker.core.project.vcs.ProjectVcs;
import com.botmaker.studio.services.BotCallsService;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.prefs.Preferences;

/**
 * The picker <i>Add a bot…</i> opens (spec {@code 2026-12-09-called-bot-copies-design.md} § The dialog, variant 2): one
 * row per bot, this PC's dev copy and the catalog's releases ticked on sub-rows, a details pane beside them. It changes
 * nothing itself: {@link #ticked()} is what the tab's Apply makes the pom link.
 */
public final class CallPicker {

    /** Releases shown before the rest fold under <i>N older…</i>. */
    private static final int RELEASES_SHOWN = 3;
    static final String OFFLINE = "The catalog was not reached: published bots are not listed.";

    /** Studio's choices of this PC the picker keeps. */
    public interface Prefs {
        /** Whether the details pane is shown. */
        boolean details();

        void details(boolean shown);

        /** Kept in Studio's preferences of this PC, as the theme is. */
        static Prefs ofThisPc() {
            Preferences node = Preferences.userNodeForPackage(CallPicker.class);
            String key = "callPicker.details";
            return new Prefs() {
                @Override
                public boolean details() {
                    return node.getBoolean(key, true);
                }

                @Override
                public void details(boolean shown) {
                    node.putBoolean(key, shown);
                }
            };
        }
    }

    /** Which bots the list shows. */
    private enum Filter {
        ALL("All"), THIS_PC("On this PC"), LINKED("Linked");

        private final String label;

        Filter(String label) {
            this.label = label;
        }
    }

    private final BotCallsService service;
    private final Prefs prefs;
    private final Executor background;
    private final Set<CalledBot> linked;
    private final Set<CalledBot> ticked;
    private final Optional<CalledBot> self;
    private final Set<Coordinate> open = new HashSet<>();
    private final Set<Coordinate> olderShown = new HashSet<>();
    private final TextField search = new TextField();
    private final VBox list = new VBox(2);
    private final VBox details = new VBox(6);
    private final Label status = new Label();
    private final Button detailsToggle = new Button();
    private final BorderPane node = new BorderPane();
    private Filter filter = Filter.ALL;
    /** What the sources answered; null while they are asked. */
    private CallCandidates.Found found;
    private CallCandidates.Candidate selectedBot;
    private CallCandidates.Copy selected;

    /**
     * @param background where the sources are asked: the catalog waits on the network; a test passes
     *                   {@code Runnable::run}
     */
    public CallPicker(BotCallsService service, Prefs prefs, Executor background) {
        this.service = service;
        this.prefs = prefs;
        this.background = background;
        this.linked = service.linked();
        this.ticked = new LinkedHashSet<>(linked);
        this.self = service.self();
        linked.forEach(bot -> open.add(bot.coordinate()));
        build();
        status.setText("Looking for bots…");
        background.execute(() -> {
            CallCandidates.Found answer;
            try {
                answer = service.candidates("");
            } catch (RuntimeException e) {
                answer = new CallCandidates.Found(List.of(), false);
            }
            CallCandidates.Found told = answer;
            Platform.runLater(() -> {
                found = told;
                render();
            });
        });
    }

    public Node node() {
        return node;
    }

    /**
     * The copies ticked now, in the order they were ticked (those linked when it opened first): Apply links them in
     * that order, so the first ticked copy of a bot gets its plain name.
     */
    public Set<CalledBot> ticked() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(ticked));
    }

    private void build() {
        search.setPromptText("Search bots by name or owner");
        search.textProperty().addListener((o, was, now) -> render());
        HBox.setHgrow(search, Priority.ALWAYS);
        ToggleGroup chips = new ToggleGroup();
        HBox top = new HBox(6, search);
        for (Filter each : Filter.values()) {
            ToggleButton chip = new ToggleButton(each.label);
            chip.setToggleGroup(chips);
            chip.setSelected(each == filter);
            chip.setOnAction(e -> {
                filter = each;
                chip.setSelected(true);
                render();
            });
            top.getChildren().add(chip);
        }
        detailsToggle.getStyleClass().add("call-picker-details-toggle");
        detailsToggle.setOnAction(e -> {
            prefs.details(!prefs.details());
            showDetails();
            fillDetails(); // a hidden pane reads nothing: read now it shows
        });
        top.getChildren().add(detailsToggle);
        top.setAlignment(Pos.CENTER_LEFT);

        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(360);
        details.setId("call-picker-details");
        details.setPadding(new Insets(0, 0, 0, 10));
        details.setPrefWidth(280);
        details.setMinWidth(220);
        status.setId("call-picker-status");
        status.setWrapText(true);
        status.getStyleClass().add("sdk-upgrade-detail");

        node.setTop(top);
        node.setCenter(scroll);
        node.setRight(details);
        node.setBottom(status);
        BorderPane.setMargin(top, new Insets(0, 0, 8, 0));
        BorderPane.setMargin(status, new Insets(6, 0, 0, 0));
        node.setPrefSize(820, 460);
        showDetails();
        fillDetails();
    }

    private void showDetails() {
        boolean shown = prefs.details();
        details.setVisible(shown);
        details.setManaged(shown);
        detailsToggle.setText(shown ? "◂ Details" : "Details ▸");
    }

    /** Lays the list out again from what the sources answered, the search, the chip and the ticks. */
    private void render() {
        list.getChildren().clear();
        if (found == null) return;
        String query = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        self.filter(bot -> filter == Filter.ALL && matches(bot.artifactId(), "", query))
                .ifPresent(bot -> list.getChildren().add(selfRow(bot)));
        int shown = 0;
        for (CallCandidates.Candidate bot : withLinked(found.bots())) {
            if (!matches(bot.name() + " " + bot.coordinate().artifactId(), bot.owner(), query)) continue;
            if (filter == Filter.THIS_PC && bot.copies().stream().noneMatch(c -> c.kind() == CallCandidates.Kind.DEV))
                continue;
            // Linked as the picker opened, not as ticked now: a row unticked under this chip stays to be ticked again.
            if (filter == Filter.LINKED && bot.copies().stream().noneMatch(c -> linked.contains(c.bot()))) continue;
            list.getChildren().add(botRow(bot));
            shown++;
        }
        if (shown == 0) {
            Label none = new Label(query.isEmpty() ? "No bot to call." : "No bot matches " + search.getText().strip() + ".");
            none.getStyleClass().add("sdk-upgrade-empty");
            list.getChildren().add(none);
        }
        status.setText(found.catalogReached() ? "" : OFFLINE);
    }

    private static boolean matches(String names, String owner, String query) {
        return query.isEmpty() || names.toLowerCase(Locale.ROOT).contains(query)
                || owner.toLowerCase(Locale.ROOT).contains(query);
    }

    /**
     * The candidates, with each linked copy no source lists added to its bot (a release offline, a folder gone), so a
     * link is always shown and never unlinked by not being listed.
     */
    private List<CallCandidates.Candidate> withLinked(List<CallCandidates.Candidate> bots) {
        Map<Coordinate, CallCandidates.Candidate> by = new LinkedHashMap<>();
        bots.forEach(bot -> by.put(bot.coordinate(), bot));
        for (CalledBot bot : linked) {
            CallCandidates.Candidate known = by.get(bot.coordinate());
            if (known != null && known.copies().stream().anyMatch(c -> c.bot().equals(bot))) continue;
            CallCandidates.Kind kind = bot.version().endsWith("-SNAPSHOT") ? CallCandidates.Kind.DEV
                    : CallCandidates.Kind.RELEASE;
            CallCandidates.Copy copy = new CallCandidates.Copy(bot, kind, Optional.empty(), Optional.empty());
            List<CallCandidates.Copy> copies = new ArrayList<>(known == null ? List.of() : known.copies());
            copies.add(kind == CallCandidates.Kind.DEV ? 0 : copies.size(), copy);
            by.put(bot.coordinate(), known == null
                    ? new CallCandidates.Candidate(bot.coordinate(), bot.artifactId(), "", "", null, copies)
                    : new CallCandidates.Candidate(known.coordinate(), known.name(), known.owner(),
                    known.description(), known.rank(), copies));
        }
        return List.copyOf(by.values());
    }

    private Node selfRow(CalledBot bot) {
        Label name = new Label(bot.artifactId());
        name.setStyle("-fx-font-weight: bold;");
        Label note = new Label("this bot: it can't call itself");
        note.getStyleClass().addAll("call-picker-note", "sdk-upgrade-empty");
        HBox row = new HBox(8, new Label("  "), name, note);
        row.getStyleClass().add("call-picker-self");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4));
        row.setDisable(true);
        return row;
    }

    private Node botRow(CallCandidates.Candidate bot) {
        boolean isOpen = open.contains(bot.coordinate());
        Label arrow = new Label(isOpen ? "▾" : "▸");
        Label name = new Label(bot.name());
        name.setStyle("-fx-font-weight: bold;");
        Label owner = new Label(bot.owner());
        owner.getStyleClass().add("sdk-upgrade-empty");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label summary = new Label(summary(bot));
        summary.getStyleClass().addAll("call-picker-summary", "sdk-upgrade-detail");
        HBox header = new HBox(8, arrow, name, owner, gap, summary);
        long linkedHere = bot.copies().stream().filter(c -> ticked.contains(c.bot())).count();
        if (linkedHere > 0) {
            Label badge = new Label(linkedHere + " linked");
            badge.getStyleClass().add("call-picker-badge");
            badge.setStyle("-fx-font-weight: bold;");
            header.getChildren().add(badge);
        }
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(4));
        header.setOnMouseClicked(e -> {
            boolean opening = open.add(bot.coordinate());
            if (!opening) open.remove(bot.coordinate());
            if (opening && (selectedBot == null || !selectedBot.coordinate().equals(bot.coordinate()))) {
                selectedBot = bot;
                selected = bot.copies().isEmpty() ? null : bot.copies().getFirst();
                fillDetails();
            }
            render();
        });
        VBox row = new VBox(2, header);
        row.getStyleClass().add("call-picker-bot");
        if (!isOpen) return row;
        List<CallCandidates.Copy> releases = bot.copies().stream()
                .filter(c -> c.kind() == CallCandidates.Kind.RELEASE).toList();
        bot.copies().stream().filter(c -> c.kind() == CallCandidates.Kind.DEV)
                .forEach(copy -> row.getChildren().add(copyRow(bot, copy)));
        boolean allShown = olderShown.contains(bot.coordinate()) || releases.size() <= RELEASES_SHOWN
                || releases.subList(RELEASES_SHOWN, releases.size()).stream().anyMatch(c -> ticked.contains(c.bot()));
        List<CallCandidates.Copy> shown = allShown ? releases : releases.subList(0, RELEASES_SHOWN);
        shown.forEach(copy -> row.getChildren().add(copyRow(bot, copy)));
        if (!allShown) {
            Hyperlink older = new Hyperlink((releases.size() - RELEASES_SHOWN) + " older…");
            older.setOnAction(e -> {
                olderShown.add(bot.coordinate());
                render();
            });
            older.setPadding(new Insets(0, 0, 0, 28));
            row.getChildren().add(older);
        }
        return row;
    }

    /** A closed row's summary: {@code dev · v0.2.0 · 4 releases}. */
    static String summary(CallCandidates.Candidate bot) {
        List<String> parts = new ArrayList<>();
        if (bot.copies().stream().anyMatch(c -> c.kind() == CallCandidates.Kind.DEV)) parts.add("dev");
        List<CallCandidates.Copy> releases = bot.copies().stream()
                .filter(c -> c.kind() == CallCandidates.Kind.RELEASE).toList();
        if (!releases.isEmpty()) parts.add(releases.getFirst().bot().version());
        if (releases.size() > 1) parts.add(releases.size() + " releases");
        return String.join(" · ", parts);
    }

    private Node copyRow(CallCandidates.Candidate bot, CallCandidates.Copy copy) {
        CheckBox tick = new CheckBox();
        tick.setUserData(copy.bot());
        tick.setSelected(ticked.contains(copy.bot()));
        tick.setOnAction(e -> {
            if (tick.isSelected()) ticked.add(copy.bot());
            else ticked.remove(copy.bot());
            render();
        });
        boolean dev = copy.kind() == CallCandidates.Kind.DEV;
        Label tag = new Label(dev ? "dev" : "release");
        tag.getStyleClass().add(dev ? "call-picker-dev" : "call-picker-release");
        tag.setStyle("-fx-font-size: 0.85em; -fx-padding: 0 4 0 4; -fx-border-color: -fx-mid-text-color;"
                + " -fx-border-radius: 3;");
        Label version = new Label(copy.bot().version());
        Label where = new Label(copy.folder().map(Object::toString)
                .or(() -> copy.publishedAt().map(at -> at.length() >= 10 ? at.substring(0, 10) : at)).orElse(""));
        where.getStyleClass().add("sdk-upgrade-empty");
        HBox row = new HBox(8, tick, tag, version, where);
        row.getStyleClass().add("call-picker-copy");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(1, 4, 1, 24));
        row.setOnMouseClicked(e -> {
            selectedBot = bot;
            selected = copy;
            fillDetails();
        });
        return row;
    }

    /** What the details pane says of a copy that needs the files read: its constant, what a call sets, its tag. */
    private record Read(String constant, Optional<List<String>> sets, Optional<ProjectVcs.SinceTag> since) {}

    /**
     * The details of the selected copy: its bot's words at once, then, read in the background (the pom, the linked
     * bots' Java, git), its constant, what a call sets and how far a dev copy is past its release.
     */
    private void fillDetails() {
        details.getChildren().clear();
        if (selectedBot == null || selected == null) {
            details.getChildren().add(dim("Pick a copy to see what a call to it can set."));
            return;
        }
        CallCandidates.Candidate bot = selectedBot;
        CallCandidates.Copy copy = selected;
        Label title = new Label(bot.name() + " " + copy.bot().version());
        title.setStyle("-fx-font-weight: bold;");
        details.getChildren().add(title);
        if (!bot.description().isBlank()) details.getChildren().add(wrapped(bot.description()));
        String rank = bot.rank() == null ? "" : " · " + bot.rank().displayName();
        details.getChildren().add(dim(bot.coordinate() + rank));
        if (!prefs.details()) return;
        Label reading = dim("Reading…");
        details.getChildren().add(reading);
        background.execute(() -> {
            Read read;
            try {
                Optional<List<String>> sets = linked.contains(copy.bot())
                        ? Optional.of(service.rows().stream().filter(row -> row.bot().equals(copy.bot()))
                        .findFirst().map(service::canBeGiven).orElse(List.of()))
                        : Optional.empty();
                read = new Read(service.constantFor(copy.bot()), sets,
                        copy.folder().flatMap(dir -> new ProjectVcs(dir).sinceNearestTag()));
            } catch (RuntimeException unreadable) {
                read = new Read("?", Optional.empty(), Optional.empty());
            }
            Read told = read;
            Platform.runLater(() -> {
                if (selected != copy) return; // another copy was picked meanwhile
                details.getChildren().remove(reading);
                details.getChildren().add(wrapped("In code: Bots." + told.constant()));
                details.getChildren().add(told.sets()
                        .map(sets -> wrapped("A call can set: " + (sets.isEmpty() ? "nothing" : String.join(", ", sets))))
                        .orElseGet(() -> dim("Linked, it says here what a call can set.")));
                told.since().ifPresent(since -> details.getChildren().add(dim(since.commits() == 0
                        ? "At its release " + since.tag() + "."
                        : since.commits() + " versions past its release " + since.tag() + ".")));
            });
        });
    }

    private static Label wrapped(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        return label;
    }

    private static Label dim(String text) {
        Label label = wrapped(text);
        label.getStyleClass().add("sdk-upgrade-empty");
        return label;
    }
}
