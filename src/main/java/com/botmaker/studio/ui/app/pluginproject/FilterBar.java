// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.PaletteState;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.MemberKind;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.PackageScope;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.PluginSort;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The plugin window's filter bar (plan {@code 2026-12-19-plugin-window-guidance.md} phase 4): status chips, the
 * packages, member kinds, palette states and category, a search and the sort, then <i>Clear filters</i>; under it,
 * when nothing matches, "No type matches". Each change gives the window the new {@link PluginFilter}. FX thread.
 */
final class FilterBar {

    /** One entry of the packages box: a scope, or one package. */
    private record Packages(PackageScope scope, String pack) {
        String label() {
            return scope == PackageScope.ONE ? pack.isEmpty() ? "(default package)" : pack : scope.displayName();
        }
    }

    private final Consumer<PluginFilter> changed;
    private final Map<GapStatus, ToggleButton> chips = new EnumMap<>(GapStatus.class);
    private final ComboBox<Packages> packages = new ComboBox<>();
    private final MenuButton kinds = new MenuButton();
    private final Map<MemberKind, CheckMenuItem> kindItems = new EnumMap<>(MemberKind.class);
    private final MenuButton palette = new MenuButton();
    private final Map<PaletteState, CheckMenuItem> stateItems = new EnumMap<>(PaletteState.class);
    private final ComboBox<String> category = new ComboBox<>();
    private final TextField search = new TextField();
    private final ComboBox<PluginSort> sort = new ComboBox<>();
    private final Button clear = new Button("Clear filters");
    private final HBox none = new HBox(8);
    private final VBox node = new VBox(4);
    private PluginFilter filter;
    /** The view the packages and categories were last listed from; null before the first. */
    private PluginView shownFor;
    /** The controls being set from a filter: their events are no change. */
    private boolean setting;

    FilterBar(PluginFilter filter, Consumer<PluginFilter> changed) {
        this.filter = filter;
        this.changed = changed;
        FlowPane bar = new FlowPane(6, 6);
        bar.setAlignment(Pos.CENTER_LEFT);
        for (GapStatus status : List.of(GapStatus.PROBLEM, GapStatus.SUGGESTION, GapStatus.CHOICE, GapStatus.FINE)) {
            ToggleButton chip = new ToggleButton(status.displayName());
            Label dot = new Label("●");
            dot.getStyleClass().setAll("label", "pw-dot-" + status.id());
            chip.setGraphic(dot);
            chip.setTooltip(new Tooltip("Show the types whose worst gap is a " + status.displayName().toLowerCase()
                    + (status == GapStatus.FINE ? " (no gap)" : "")));
            chip.selectedProperty().addListener((o, was, now) -> statusesChanged());
            chips.put(status, chip);
            bar.getChildren().add(chip);
        }
        packages.setConverter(converter(Packages::label));
        packages.setButtonCell(cell(Packages::label));
        packages.setCellFactory(list -> cell(Packages::label));
        packages.valueProperty().addListener((o, was, now) -> {
            if (!setting && now != null) send(this.filter.withPackages(now.scope(), now.pack()));
        });
        for (MemberKind kind : PluginFilter.EVERY_KIND.stream().sorted().toList()) {
            CheckMenuItem item = new CheckMenuItem(kind.displayName());
            item.selectedProperty().addListener((o, was, now) -> {
                if (!setting) send(this.filter.withKinds(picked(kindItems)));
            });
            kindItems.put(kind, item);
            kinds.getItems().add(item);
        }
        for (PaletteState state : PluginFilter.EVERY_STATE.stream().sorted().toList()) {
            CheckMenuItem item = new CheckMenuItem(state.displayName());
            item.selectedProperty().addListener((o, was, now) -> {
                if (!setting) send(this.filter.withPalette(picked(stateItems)));
            });
            stateItems.put(state, item);
            palette.getItems().add(item);
        }
        category.setConverter(converter(c -> c.isEmpty() ? "Any category" : c));
        category.setButtonCell(cell(c -> c.isEmpty() ? "Any category" : c));
        category.setCellFactory(list -> cell(c -> c.isEmpty() ? "Any category" : c));
        category.valueProperty().addListener((o, was, now) -> {
            if (!setting && now != null) send(this.filter.withCategory(now));
        });
        search.setPromptText("Search types and members");
        search.setPrefColumnCount(16);
        search.textProperty().addListener((o, was, now) -> {
            if (!setting) send(this.filter.withSearch(now));
        });
        sort.getItems().setAll(PluginSort.PROBLEMS_FIRST, PluginSort.NAME, PluginSort.PACKAGE, PluginSort.MEMBERS,
                PluginSort.LAST_EDITED);
        sort.setConverter(converter(s -> "Sort: " + s.displayName()));
        sort.setButtonCell(cell(s -> "Sort: " + s.displayName()));
        sort.setCellFactory(list -> cell(PluginSort::displayName));
        sort.valueProperty().addListener((o, was, now) -> {
            if (!setting && now != null) send(this.filter.withSort(now));
        });
        clear.setOnAction(e -> send(PluginFilter.DEFAULT));
        bar.getChildren().addAll(packages, kinds, palette, category, search, sort, clear);

        Label nothing = TypePage.hint("No type matches the filters.");
        Button clearToo = new Button("Clear filters");
        clearToo.setOnAction(e -> send(PluginFilter.DEFAULT));
        none.getChildren().setAll(nothing, clearToo);
        none.setAlignment(Pos.CENTER_LEFT);
        node.getChildren().setAll(bar, none);
        show(null);
    }

    Node node() {
        return node;
    }

    PluginFilter filter() {
        return filter;
    }

    /** Takes {@code now}, shows it, and gives it to the window, whose redraw shows it again with the view's lists. */
    void send(PluginFilter now) {
        filter = now;
        show(shownFor);
        changed.accept(now);
    }

    /**
     * Sets the controls from the filter, the packages and categories from {@code view} (null before the first), and
     * says "No type matches" when {@code shown} has no type while the plugin has some.
     */
    void show(PluginView view, PluginView shown) {
        shownFor = view;
        show(view);
        boolean empty = view != null && !view.types().isEmpty() && shown.types().isEmpty();
        none.setVisible(empty);
        none.setManaged(empty);
    }

    private void show(PluginView view) {
        setting = true;
        try {
            chips.forEach((status, chip) -> chip.setSelected(filter.statuses().contains(status)));
            List<Packages> choices = new ArrayList<>(List.of(new Packages(PackageScope.API, ""),
                    new Packages(PackageScope.INTERNAL, ""), new Packages(PackageScope.ALL, "")));
            Set<String> names = new TreeSet<>();
            Set<String> categories = new TreeSet<>();
            if (view != null) {
                view.types().forEach(t -> names.add(t.packageName()));
                view.types().stream().map(TypeView::category).filter(c -> !c.isEmpty()).forEach(categories::add);
            }
            if (filter.scope() == PackageScope.ONE) names.add(filter.pack());
            names.forEach(n -> choices.add(new Packages(PackageScope.ONE, n)));
            if (!packages.getItems().equals(choices)) packages.getItems().setAll(choices);
            packages.setValue(new Packages(filter.scope(), filter.pack()));
            kindItems.forEach((kind, item) -> item.setSelected(filter.kinds().contains(kind)));
            kinds.setText(label("Members", filter.kinds(), PluginFilter.EVERY_KIND, MemberKind::displayName));
            stateItems.forEach((state, item) -> item.setSelected(filter.palette().contains(state)));
            palette.setText(label("Palette", filter.palette(), PluginFilter.EVERY_STATE, PaletteState::displayName));
            if (!filter.category().isEmpty()) categories.add(filter.category());
            List<String> categoryChoices = new ArrayList<>(List.of(""));
            categoryChoices.addAll(categories);
            if (!category.getItems().equals(categoryChoices)) category.getItems().setAll(categoryChoices);
            category.setValue(filter.category());
            if (!search.getText().strip().equals(filter.search())) search.setText(filter.search());
            sort.setValue(filter.sort());
            clear.setDisable(filter.isDefault());
        } finally {
            setting = false;
        }
    }

    private void statusesChanged() {
        if (setting) return;
        Set<GapStatus> now = EnumSet.noneOf(GapStatus.class);
        chips.forEach((status, chip) -> {
            if (chip.isSelected()) now.add(status);
        });
        // Every chip on is every status, the unknown ones too, as the default shows them.
        send(filter.withStatuses(now.containsAll(chips.keySet()) ? PluginFilter.EVERY_STATUS : now));
    }

    private static <E> Set<E> picked(Map<E, CheckMenuItem> items) {
        Set<E> now = new HashSet<>();
        items.forEach((e, item) -> {
            if (item.isSelected()) now.add(e);
        });
        return now;
    }

    private static <E> String label(String what, Set<E> picked, Set<E> every, Function<E, String> name) {
        if (picked.containsAll(every)) return what + ": all";
        if (picked.isEmpty()) return what + ": none";
        return what + ": " + String.join(", ", picked.stream().map(name).sorted().toList());
    }

    private static <T> StringConverter<T> converter(Function<T, String> label) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : label.apply(value);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        };
    }

    private static <T> ListCell<T> cell(Function<T, String> label) {
        return new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : label.apply(item));
            }
        };
    }

    /** The search field, for tests. */
    TextField searchField() {
        return search;
    }

    /** Whether "No type matches" shows, for tests. */
    boolean saysNoneMatch() {
        return none.isVisible();
    }

    /** <i>Clear filters</i> under "No type matches", for tests. */
    Button clearUnderNone() {
        return (Button) none.getChildren().get(1);
    }
}
