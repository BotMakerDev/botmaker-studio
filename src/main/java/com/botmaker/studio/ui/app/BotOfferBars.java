// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.pilot.account.BotOffer;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The bars across the top of Studio's home, one per bot sent from the website, newest on top (mockup A, picked
 * 2026-12-21): "Open <i>name</i> by <i>owner</i> (rank) from the website?" with <i>Open</i> and <i>Ignore</i>.
 */
public final class BotOfferBars extends VBox {

    private final WebsiteOffers offers;
    private final ListChangeListener<BotOffer> redraw = change -> draw();

    public BotOfferBars(WebsiteOffers offers) {
        this.offers = offers;
        getStyleClass().add("offer-bars");
        managedProperty().bind(visibleProperty());
        offers.shown().addListener(redraw);
        // The home is rebuilt on each return to it: the list outlives this view, so its listener goes with the scene.
        sceneProperty().addListener((seen, was, now) -> {
            if (now == null) offers.shown().removeListener(redraw);
        });
        draw();
    }

    private void draw() {
        getChildren().setAll(offers.shown().stream().map(this::bar).toList());
        setVisible(!offers.shown().isEmpty());
    }

    private HBox bar(BotOffer offer) {
        Label text = new Label(WebsiteOffers.sentence(offer));
        text.setWrapText(true);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        Button open = new Button("Open");
        open.getStyleClass().add("primary-button");
        open.setOnAction(e -> offers.open(offer));
        Button ignore = new Button("Ignore");
        ignore.setOnAction(e -> offers.ignore(offer));
        HBox bar = new HBox(12, text, open, ignore);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 16, 10, 16));
        bar.getStyleClass().add("offer-bar");
        return bar;
    }
}
