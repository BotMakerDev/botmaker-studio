// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.SharedGroups;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the Parameters window's cards show (layout A, 2026-11-05): the filters, as two rows of chips and a search
 * box, to sections — each plugin, then the bot — then a heading per group class, then the cards. Pure: the window
 * draws what this answers, and the tests read it without a screen.
 *
 * <p><b>The class is the category.</b> A group heading is a class name, in the order the scan found the classes,
 * never a free-text label; the bot's own empty groups (one just made with <i>+ New group…</i>) get a heading too,
 * while nothing filters them out.
 */
public final class ParamCards {

    private ParamCards() {
    }

    /**
     * Whether a value of {@code form} is edited on its card (2026-11-28, spec parameters-side-panel §2): a number,
     * a flag, a character, text, or an enum, however long (2026-11-30, the user's call: its pick scrolls and jumps
     * to what is typed, where a cap of 16 sent a long one to the panel as Java). Anything richer opens.
     */
    static boolean editsOnCard(Type form) {
        if (!(form instanceof Class<?> cls)) return false;
        if (cls.isEnum()) return true;
        return cls.isPrimitive() && cls != void.class || ON_CARD.contains(cls);
    }

    private static final Set<Class<?>> ON_CARD = Set.of(String.class, Boolean.class, Character.class, Byte.class,
            Short.class, Integer.class, Long.class, Float.class, Double.class);

    /** The <i>When</i> chips: when a parameter changes. */
    public enum When {
        ALL("all", "All"),
        OUTSIDE_RUN("outside", "Outside a run"),
        DURING_RUN("during", "During a run");

        private final String id;
        private final String displayName;

        When(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        /** The chip of {@code id}; {@link #ALL} for one this does not know. */
        public static When fromId(String id) {
            for (When when : values()) {
                if (when.id.equals(id)) return when;
            }
            return ALL;
        }

        boolean admits(JavaParameter parameter) {
            return switch (this) {
                case ALL -> true;
                case OUTSIDE_RUN -> !parameter.row().duringRun();
                case DURING_RUN -> parameter.row().duringRun();
            };
        }
    }

    /**
     * A <i>From</i> chip: every parameter, the bot's own, or one plugin's. A record, not an enum: the plugins are
     * whichever the bot has, so the set is open; {@link #ALL} and {@link #BOT} are the two that always exist.
     *
     * @param id          {@code all}, {@code bot}, or the plugin's folder segment ({@code com.github…botmaker_sdk})
     * @param displayName what the chip and the section heading say: the plugin's name
     */
    public record From(String id, String displayName) {
        public static final From ALL = new From("all", "All");
        public static final From BOT = new From("bot", "This bot");

        boolean admits(From source) {
            return id.equals(ALL.id) || id.equals(source.id);
        }
    }

    /** One parameter and where it comes from. */
    public record Item(JavaParameter parameter, From from) {
    }

    /** What the chips and the search box say. */
    public record Filter(When when, From from, String search) {
        public static final Filter NONE = new Filter(When.ALL, From.ALL, "");

        public Filter {
            when = when == null ? When.ALL : when;
            from = from == null ? From.ALL : from;
            search = search == null ? "" : search.strip();
        }

        public Filter with(When other) {
            return new Filter(other, from, search);
        }

        public Filter with(From other) {
            return new Filter(when, other, search);
        }

        public Filter searching(String text) {
            return new Filter(when, from, text);
        }

        /**
         * Whether {@code item} matches the search: its name, class, type or value, ignoring case. Not where it comes
         * from: the From chips say that, and "bot" would otherwise match every one of the bot's own.
         */
        boolean finds(Item item) {
            if (search.isEmpty()) return true;
            String wanted = search.toLowerCase(Locale.ROOT);
            JavaParameter p = item.parameter();
            return List.of(p.name(), p.className(), p.row().typeName(), p.row().valueText()).stream().anyMatch(text -> text != null && text.toLowerCase(Locale.ROOT).contains(wanted));
        }

        boolean admits(Item item) {
            return when.admits(item.parameter()) && from.admits(item.from()) && finds(item);
        }
    }

    /** A chip and how many parameters it would show, with the other row's choice and the search as they are. */
    public record Chip<T>(T key, String label, int count, boolean on) {
    }

    /** A group heading, its class name, and its cards in source order. */
    public record Group(String className, List<JavaParameter> cards) {
    }

    /** A section: one plugin's parameters, or the bot's, by group. */
    public record Section(From from, List<Group> groups) {
    }

    /** The <i>When</i> chips, each counted under the <i>From</i> chip and the search. */
    public static List<Chip<When>> whenChips(List<Item> items, Filter filter) {
        List<Chip<When>> out = new ArrayList<>();
        for (When when : When.values()) {
            Filter asked = filter.with(when);
            out.add(new Chip<>(when, when.displayName(), (int) items.stream().filter(asked::admits).count(),
                    when == filter.when()));
        }
        return out;
    }

    /** The <i>From</i> chips — all, this bot, then each plugin as first found — counted under <i>When</i> and the search. */
    public static List<Chip<From>> fromChips(List<Item> items, Filter filter) {
        List<From> froms = new ArrayList<>(List.of(From.ALL, From.BOT));
        for (Item item : items) {
            if (!froms.contains(item.from())) froms.add(item.from());
        }
        List<Chip<From>> out = new ArrayList<>();
        for (From from : froms) {
            Filter asked = filter.with(from);
            out.add(new Chip<>(from, from.displayName(), (int) items.stream().filter(asked::admits).count(),
                    from.equals(filter.from())));
        }
        return out;
    }

    /**
     * The sections the filter leaves: each plugin's as first found, then the bot's; inside one, a group per class in
     * the order its first parameter was found. {@code emptyGroups} are the bot's own groups with nothing in them yet,
     * headed while nothing filters them out; the bot's section is drawn then even when it holds nothing, so a bot
     * with no parameter still has a place that says so.
     */
    public static List<Section> sections(List<Item> items, List<String> emptyGroups, Filter filter) {
        Map<From, Map<String, List<JavaParameter>>> byFrom = new LinkedHashMap<>();
        for (Item item : items) {
            if (!filter.admits(item)) continue;
            byFrom.computeIfAbsent(item.from(), key -> new LinkedHashMap<>())
                    .computeIfAbsent(item.parameter().className(), key -> new ArrayList<>())
                    .add(item.parameter());
        }
        boolean unfiltered = filter.when() == When.ALL && filter.search().isEmpty() && filter.from().admits(From.BOT);
        if (unfiltered) {
            Map<String, List<JavaParameter>> own = byFrom.computeIfAbsent(From.BOT, key -> new LinkedHashMap<>());
            for (String group : emptyGroups) {
                boolean taken = items.stream().anyMatch(item -> item.parameter().className().equals(group));
                if (!taken) own.putIfAbsent(group, List.of());
            }
        }
        List<Section> plugins = new ArrayList<>();
        Section bot = null;
        for (Map.Entry<From, Map<String, List<JavaParameter>>> entry : byFrom.entrySet()) {
            List<Group> groups = entry.getValue().entrySet().stream()
                    .map(group -> new Group(group.getKey(), List.copyOf(group.getValue()))).toList();
            Section section = new Section(entry.getKey(), groups);
            if (entry.getKey().equals(From.BOT)) bot = section;
            else plugins.add(section);
        }
        List<Section> out = new ArrayList<>(plugins);
        if (bot != null) out.add(bot);
        return List.copyOf(out);
    }

    // --- the bots it calls (plan params-variants phase 7, layout A, 2026-12-05) --------------------------------

    /**
     * The bot and the bots it calls, as the cards show them: a plugin card the top shares, a card of bots on another
     * shape of the plugin's type (split), and each called bot's own parameters, folded under <i>Bots it calls</i>.
     *
     * @param top    the bot whose window it is
     * @param groups the tree's shared groups ({@link SharedGroups#of(List)})
     * @param called each called bot with its own parameters, in the tree's order
     */
    public record Tree(Coordinate top, List<SharedGroups.Group> groups, List<Called> called) {

        /** A bot calling none, or whose tree is not read yet. */
        public static final Tree NONE = new Tree(Coordinate.of("none", "none"), List.of(), List.of());

        public Tree {
            groups = List.copyOf(groups);
            called = List.copyOf(called);
        }

        /** The tree of {@code bots}, the top first, as {@link SharedGroups#bots} reads it; {@link #NONE} when empty. */
        public static Tree of(List<SharedGroups.Bot> bots) {
            if (bots.isEmpty()) return NONE;
            List<Called> called = bots.stream().skip(1)
                    .map(bot -> new Called(bot.bot(), bot.version(), SharedGroups.own(bot))).toList();
            return new Tree(bots.getFirst().bot(), SharedGroups.of(bots), called);
        }

        /** The group {@code key} heads on the top's card, when another bot shares it; empty when the top's alone. */
        public Optional<SharedGroups.Group> shared(ParamKey key) {
            return groups.stream()
                    .filter(group -> group.key().equals(key) && group.of(top).isPresent() && group.members().size() > 1)
                    .findFirst();
        }

        /** The groups the top is not in: called bots on another shape of a plugin's type, or a plugin the top lacks. */
        public List<SharedGroups.Group> split() {
            return groups.stream().filter(group -> group.of(top).isEmpty()).toList();
        }
    }

    /** One called bot and its own parameters, which only it has. */
    public record Called(Coordinate bot, String version, List<SharedGroups.Member> own) {
        public Called {
            own = List.copyOf(own);
        }
    }

    /** Which bots run on a shared card: {@code Farm · GoogleSignOut}. */
    public static String bots(SharedGroups.Group group) {
        return group.members().stream().map(member -> member.bot().artifactId()).collect(Collectors.joining(" · "));
    }

    /** What each bot of a <i>mixed</i> card runs on: {@code Farm 0.92 · GoogleSignIn 0.8}. */
    public static String values(SharedGroups.Group group) {
        return group.members().stream()
                .map(member -> member.bot().artifactId() + " " + member.java().orElse("?"))
                .collect(Collectors.joining(" · "));
    }

    /**
     * A split card's tag, its bots and the plugin's version they are read with: {@code GoogleSignIn · SDK 1.2}.
     *
     * @param pluginName the plugin's name by its coordinate, its artifact id when it is not loaded here
     */
    public static String tag(SharedGroups.Group group, Function<Coordinate, String> pluginName) {
        String version = group.members().stream().map(SharedGroups.Member::pluginVersion).flatMap(Optional::stream)
                .distinct().collect(Collectors.joining("/"));
        String plugin = pluginName.apply(group.key().owner());
        return bots(group) + " · " + (version.isEmpty() ? plugin : plugin + " " + version);
    }

    /** A called bot's heading: its artifact and the version the tree runs. */
    public static String heading(Called called) {
        return called.version().isEmpty() ? called.bot().artifactId()
                : called.bot().artifactId() + " " + called.version();
    }

    /** The folded section's title: {@code Bots it calls (2)}. */
    public static String calledTitle(Tree tree) {
        return "Bots it calls (" + tree.called().size() + ")";
    }

    /** Whether {@code member} matches the window's search, by its parameter's name or value. */
    static boolean finds(Filter filter, SharedGroups.Member member) {
        if (filter.search().isEmpty()) return true;
        String wanted = filter.search().toLowerCase(Locale.ROOT);
        return member.declared().name().toLowerCase(Locale.ROOT).contains(wanted)
                || member.java().orElse("").toLowerCase(Locale.ROOT).contains(wanted);
    }
}
