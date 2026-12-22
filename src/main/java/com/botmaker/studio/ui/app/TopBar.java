// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

/**
 * The editor's toolbar: the edit controls left, the project's and the plugins' buttons in the centre, the run
 * controls and the identity cluster right. Out of {@code UIManager.createScene()} since 2026-12-22, so a test lays it
 * out at any width.
 *
 * <p>A BorderPane, not a FlowPane: only the centre and the run controls wrap, the edges never move when they do.
 */
final class TopBar extends BorderPane {

    /** Share of the toolbar's width the run cluster may occupy before it wraps. */
    private static final double EXEC_WIDTH_SHARE = 0.42;
    /** Floor under that share, so a very narrow window wraps the cluster rather than stacking it one per row. */
    private static final double EXEC_MIN_WRAP_PX = 170;
    /** Hard floor: the width of the overflow button alone. Below this the cluster has nothing left to give. */
    private static final double EXEC_FLOOR_PX = 44;
    /** Room the centre group is owed before the run cluster starts giving width back: a tab, a button and a {@code »}. */
    private static final double CENTRE_RESERVE_PX = 280;

    TopBar(HBox editControls, Node centre, OverflowBar executionControls, Node identityNode) {
        HBox rightContainer = new HBox(10, executionControls, identityNode);
        rightContainer.setAlignment(Pos.CENTER_RIGHT);
        rightContainer.setMinWidth(0);
        // Breathing room against the window edge, mirroring the padding createEditGroup() applies on its side.
        rightContainer.setPadding(new Insets(0, 10, 0, 0));

        setLeft(editControls);
        setCenter(centre);
        setRight(rightContainer);
        BorderPane.setAlignment(editControls, Pos.CENTER_LEFT);
        BorderPane.setAlignment(rightContainer, Pos.CENTER_RIGHT);
        // Padding lives in .main-toolbar (blocks.css), not here: a setPadding call marks the property as
        // set by the author, which CSS may no longer override — so styling the bar's chrome in one place
        // requires *not* also setting it inline.
        getStyleClass().add("main-toolbar");
        // Width is free to shrink; height is *not*, and the asymmetry is the whole point. JavaFX reads the
        // **scene root's** minimum to decide the Stage's, so the root's setMinHeight(0) is what keeps a label
        // growing on click (or a new wrap row) from pushing the window outwards — clamping this bar as well
        // buys nothing there and costs everything here: the root VBox's shrink pass treats every child as a
        // candidate regardless of Vgrow, splitting the deficit evenly and clamping each at its own min. The
        // canvas ScrollPane's preferred height tracks the block list, so on any real bot the root is
        // permanently over-subscribed — a bar with min height 0 then takes its share down to nothing, and
        // since JavaFX doesn't clip a Region, its buttons paint upward over the menu bar. Pinning min to pref
        // makes the bar refuse the shrink; mainSplit (min 0, Vgrow.ALWAYS) absorbs it instead, as it should.
        setMinWidth(0);
        // Why the run cluster needs telling how wide it may be: BorderPane lays its right child out at that
        // child's *preferred* width, and a wrapping group's preferred width is "whatever fits on one row".
        // Left alone it would therefore behave exactly like the HBox it replaced — pinned to one line, with
        // the centre group absorbing every pixel the window loses. Tying it to a share of the bar means it
        // stays one row while there is room for one (the share exceeds the cluster's natural width on any
        // normal window) and starts wrapping only once the bar is genuinely tight — which is the point at
        // which the centre group would otherwise have been wrapping alone.
        // ...and why the share alone was not enough: a *floor* under a BorderPane's right child is a floor
        // under the whole bar. BorderPane lays its edge children out at their preferred width and gives the
        // centre the remainder — it does not shrink an edge child when there is no remainder, and a Region
        // does not clip, so past the point where left + floor exceeds the bar the run cluster simply painted
        // over the capture group. The share is therefore capped by what is actually free: the bar less the
        // edit group, less the identity cluster, less the room the centre is owed. Once that cap bites the
        // cluster wraps and then folds into its `»` menu, which is the behaviour the overflow bar exists for.
        executionControls.wrapWidthProperty().bind(Bindings.createDoubleBinding(() -> {
            double share = Math.max(EXEC_MIN_WRAP_PX, getWidth() * EXEC_WIDTH_SHARE);
            double free = getWidth() - editControls.prefWidth(-1) - identityNode.prefWidth(-1)
                    - rightContainer.getSpacing() - rightContainer.getPadding().getRight() - CENTRE_RESERVE_PX;
            return Math.max(EXEC_FLOOR_PX, Math.min(share, free));
        }, widthProperty(), editControls.widthProperty(), identityNode.layoutBoundsProperty()));
        // The centre group gets whatever the two edges leave, which BorderPane hands it without being asked.
        // It needs no width binding of its own: an OverflowBar answers a width-less height query against the
        // width it is currently laid out at, and — unlike the FlowPane it replaced — the answer is bounded by
        // its row cap, so the height this bar reserves can no longer be the height of four rows of buttons.
        setPrefHeight(Region.USE_COMPUTED_SIZE);
        setMinHeight(Region.USE_PREF_SIZE);
        // And the belt to that brace: a Region does not clip, so any future disagreement about the bar's
        // height paints over the menu bar rather than being cut off at it. This is the cut.
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
    }
}
