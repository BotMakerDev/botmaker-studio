// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.studio.ui.app.botinfo.BotIconView;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The ribbon's leftmost button (plan {@code 2026-11-29-run-page-and-open-bots.md} phase 4, the user's picks: icon and
 * name; the list in the order opened): it names the bot shown, {@code ⌂ Home} with none, and lists Home, each open bot
 * ({@code ⏳} while one of its runs waits on its user, {@code ✕} closing it) and <i>Open another bot…</i>. Its list is
 * read again each time it opens. Each window has its own, naming that window's bot. FX thread only.
 */
public final class BotSwitcher {

    /** The words of the Home item, and of the button with Home shown. */
    public static final String HOME = "⌂ Home";
    /** The last item. */
    public static final String OPEN_ANOTHER = "Open another bot…";
    /** The style class of a bot item's {@code ⏳}. */
    static final String WAIT_CLASS = "bot-switcher-wait";

    private static final double ICON = 16;
    /** On the button while a run of any open bot waits on its user. */
    private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");

    /** What the switcher does: the shell's, which knows the stage. */
    public interface Actions {

        /** Shows Home, every bot staying open. */
        void home();

        /** Shows the open bot of this folder. */
        void show(OpenBots.Bot bot);

        /** Closes that bot, its runs going on. */
        void close(OpenBots.Bot bot);

        /** Home's My bots, to open one more. */
        void openAnother();
    }

    private final OpenBots bots;
    private final Path own;
    private final Actions actions;
    private final MenuButton button = new MenuButton();

    /**
     * The switcher of one window, shown only while that window is: its face names the window's bot.
     *
     * @param own  the folder of the bot whose window it is in; null for Home's
     * @param name that bot's name; ignored for Home's
     */
    public BotSwitcher(OpenBots bots, Path own, String name, Actions actions) {
        this.bots = bots;
        this.own = own == null ? null : own.toAbsolutePath().normalize();
        this.actions = actions;
        button.getStyleClass().add("bot-switcher");
        button.setFocusTraversable(false);
        if (this.own == null) {
            button.setText(HOME);
        } else {
            button.setText(name);
            button.setGraphic(BotIconView.local(name, this.own, ICON));
        }
        // Read again each time it opens: a bot opened, closed or waiting since.
        button.setOnShowing(e -> {
            button.getItems().setAll(items());
            button.pseudoClassStateChanged(WAITING, bots.all().stream().anyMatch(OpenBots.Bot::waiting));
        });
        button.getItems().setAll(items());
    }

    /** The button, for the ribbon. */
    public Node node() {
        return button;
    }

    /** The list as it is now. */
    List<MenuItem> items() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem home = new MenuItem(HOME);
        home.setOnAction(e -> actions.home());
        items.add(home);
        List<OpenBots.Bot> open = bots.all();
        if (!open.isEmpty()) items.add(new SeparatorMenuItem());
        for (OpenBots.Bot bot : open) items.add(item(bot));
        items.add(new SeparatorMenuItem());
        MenuItem another = new MenuItem(OPEN_ANOTHER);
        another.setOnAction(e -> actions.openAnother());
        items.add(another);
        return items;
    }

    private MenuItem item(OpenBots.Bot bot) {
        Label name = new Label(bot.name(), BotIconView.local(bot.name(), bot.dir(), ICON));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(6, name, gap);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(200);
        if (bot.waiting()) {
            Label wait = new Label("⏳");
            wait.getStyleClass().add(WAIT_CLASS);
            row.getChildren().add(wait);
        }
        Button close = new Button("✕");
        close.getStyleClass().add("flat-button");
        close.setFocusTraversable(false);
        close.setOnAction(e -> {
            button.hide();
            actions.close(bot);
        });
        row.getChildren().add(close);
        CustomMenuItem item = new CustomMenuItem(row, true);
        item.setUserData(bot.dir());
        if (bot.dir().toAbsolutePath().normalize().equals(own)) item.getStyleClass().add("bot-switcher-shown");
        item.setOnAction(e -> actions.show(bot));
        return item;
    }
}
