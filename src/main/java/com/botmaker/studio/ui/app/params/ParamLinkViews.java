// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.java.edit.LinksFile.Entry;
import com.botmaker.java.edit.LinksFile.Ref;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * What a card of the Parameters window says of the bot's links (spec {@code 2026-11-30-linked-parameters-design.md},
 * mockup option B): an own card that can take links has <i>Also used by</i>, a tick box per called-bot parameter that
 * meets the conditions, and a card with links says <i>used by N called bots ▾</i>, which opens that list. A ticked
 * called parameter has no card of its own.
 */
public final class ParamLinkViews {

    private ParamLinkViews() {
    }

    /** One tick box: the called bot's parameter, {@code <bot> · <name>}, and whether it takes this card's value. */
    public record Box(Ref theirs, String label, boolean ticked) {
    }

    /**
     * The link's name of a parameter in {@code segment}'s folder under {@code params/} ({@code bot}, a plugin's or a
     * called bot's dotted folder, null directly in it): its group's qualified name, as {@code Links.java} spells it.
     */
    public static Ref refOf(String parametersPackage, String segment, String className, String method) {
        String pkg = segment == null ? parametersPackage : parametersPackage + "." + segment;
        return new Ref(pkg + "." + className, method);
    }

    /** A called bot's parameter as an assistant names it, {@code Bot:Class.name}: the bot by its artifactId. */
    public record Called(String bot, String className, String name) {
    }

    /**
     * {@code to}, {@code GoogleSignOut:Google.account}, read.
     *
     * @throws IllegalArgumentException saying how to name one
     */
    public static Called called(String to) {
        String given = to == null ? "" : to.strip();
        int colon = given.indexOf(':');
        int dot = given.lastIndexOf('.');
        if (colon <= 0 || dot <= colon + 1 || dot == given.length() - 1) {
            throw new IllegalArgumentException("Name a called bot's parameter Bot:Class.name, as params list does: "
                    + "GoogleSignOut:Google.account.");
        }
        return new Called(given.substring(0, colon).strip(), given.substring(colon + 1, dot).strip(),
                given.substring(dot + 1).strip());
    }

    /**
     * The dotted folder under {@code params} {@code file} is in ({@code bot}, {@code com_x.signout}); null directly in
     * it or outside it.
     */
    public static String folderOf(Path params, Path file) {
        Path root = params.toAbsolutePath().normalize();
        Path dir = file.toAbsolutePath().normalize().getParent();
        if (dir == null || !dir.startsWith(root) || dir.equals(root)) return null;
        return root.relativize(dir).toString().replace(File.separatorChar, '.');
    }

    /** The dotted folder under {@code params/} {@code ref}'s group is in; null directly in it. */
    public static String segmentOf(String parametersPackage, Ref ref) {
        String owner = ref.owner();
        int dot = owner.lastIndexOf('.');
        String pkg = dot < 0 ? "" : owner.substring(0, dot);
        if (pkg.equals(parametersPackage) || !pkg.startsWith(parametersPackage + ".")) return null;
        return pkg.substring(parametersPackage.length() + 1);
    }

    /** Every called parameter that takes a value of the bot's: those with no card. */
    public static Set<Ref> linked(List<Entry> links) {
        Set<Ref> out = new LinkedHashSet<>();
        for (Entry entry : links) out.addAll(entry.theirs());
        return out;
    }

    /** What {@code mine} hands its value to; none when it has no link. */
    public static List<Ref> linksOf(Ref mine, List<Entry> links) {
        return links.stream().filter(entry -> entry.mine().equals(mine)).findFirst().map(Entry::theirs)
                .orElse(List.of());
    }

    /** {@code mine}'s tick list: what it is linked to, ticked, then what it could be, each named by {@code botOf}. */
    public static List<Box> boxes(Ref mine, List<Entry> links, List<Ref> candidates, Function<Ref, String> botOf) {
        List<Box> out = new ArrayList<>();
        for (Ref ref : linksOf(mine, links)) out.add(new Box(ref, label(ref, botOf), true));
        for (Ref ref : candidates) out.add(new Box(ref, label(ref, botOf), false));
        return out;
    }

    /** <i>used by N called bots ▾</i>, the bots counted once each; empty while {@code mine} has no link. */
    public static Optional<String> usedBy(Ref mine, List<Entry> links, Function<Ref, String> botOf) {
        long bots = linksOf(mine, links).stream().map(botOf).distinct().count();
        if (bots == 0) return Optional.empty();
        return Optional.of("used by " + bots + (bots == 1 ? " called bot ▾" : " called bots ▾"));
    }

    private static String label(Ref ref, Function<Ref, String> botOf) {
        return botOf.apply(ref) + " · " + ref.method();
    }

    /**
     * The card's part: its <i>used by</i> or <i>Also used by</i> link, which {@code toggle} opens or closes, and while
     * {@code open} the tick list, each tick handed to {@code tick} with whether it is now ticked; {@code refused} is
     * the core's sentence when the last tick was refused. Empty when the card has neither links nor candidates.
     */
    static Optional<Node> part(List<Box> boxes, Optional<String> usedBy, boolean open, Optional<String> refused,
                               Runnable toggle, BiConsumer<Ref, Boolean> tick) {
        if (boxes.isEmpty()) return Optional.empty();
        Hyperlink head = new Hyperlink(usedBy.orElse(open ? "Also used by ▴" : "Also used by ▾"));
        head.getStyleClass().add("param-links-head");
        head.setOnAction(e -> toggle.run());
        VBox box = new VBox(2, head);
        if (open) {
            if (usedBy.isPresent()) {
                Label also = new Label("Also used by");
                also.getStyleClass().add("dialog-hint-text");
                box.getChildren().add(also);
            }
            for (Box each : boxes) {
                CheckBox check = new CheckBox(each.label());
                check.setSelected(each.ticked());
                check.getStyleClass().add("param-link-box");
                check.setOnAction(e -> tick.accept(each.theirs(), check.isSelected()));
                box.getChildren().add(check);
            }
        }
        refused.ifPresent(why -> {
            Label note = new Label(why);
            note.getStyleClass().add("called-bot-note");
            note.setWrapText(true);
            box.getChildren().add(note);
        });
        // A click on the list is the list's, not the card's (which opens the side panel).
        box.addEventHandler(MouseEvent.MOUSE_CLICKED, Event::consume);
        box.getStyleClass().add("param-links");
        return Optional.of(box);
    }
}
