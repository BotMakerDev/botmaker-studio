// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.LibraryApi;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.PaletteState;
import com.botmaker.cli.engine.PluginView.TypeView;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the plugin window shows of a plugin's types, and in which order (plan
 * {@code 2026-12-19-plugin-window-guidance.md} phase 4, spec decision 3): the type list and each by-kind tab alike;
 * the Overview always shows the whole plugin. Kept per plugin on this computer by its {@linkplain #fields fields}.
 *
 * @param statuses the type statuses shown
 * @param scope    which packages are shown
 * @param pack     the one package {@link PackageScope#ONE} shows, empty otherwise
 * @param kinds    the member kinds shown: a type with a member of one of them; every kind shows every type
 * @param palette  the palette states shown: a type with a member in one of them; every state shows every type
 * @param category the palette category id a type is offered under, empty for any
 * @param search   words a type's or member's name holds, blank for none
 * @param sort     the list's order
 */
record PluginFilter(Set<GapStatus> statuses, PackageScope scope, String pack, Set<MemberKind> kinds,
                    Set<PaletteState> palette, String category, String search, PluginSort sort) {

    static final Set<GapStatus> EVERY_STATUS = every(GapStatus.class, GapStatus.UNKNOWN);
    static final Set<MemberKind> EVERY_KIND = every(MemberKind.class, MemberKind.UNKNOWN);
    static final Set<PaletteState> EVERY_STATE = every(PaletteState.class, PaletteState.UNKNOWN);

    /** Every status, the {@code api} packages, every kind and state, no category or search, problems first. */
    static final PluginFilter DEFAULT = new PluginFilter(EVERY_STATUS, PackageScope.API, "", EVERY_KIND, EVERY_STATE,
            "", "", PluginSort.PROBLEMS_FIRST);

    PluginFilter {
        statuses = Set.copyOf(statuses);
        scope = scope == null || scope == PackageScope.UNKNOWN ? PackageScope.API : scope;
        pack = scope == PackageScope.ONE && pack != null ? pack : "";
        kinds = Set.copyOf(kinds);
        palette = Set.copyOf(palette);
        category = category == null ? "" : category;
        search = search == null ? "" : search.strip();
        sort = sort == null || sort == PluginSort.UNKNOWN ? PluginSort.PROBLEMS_FIRST : sort;
    }

    boolean isDefault() {
        return equals(DEFAULT);
    }

    PluginFilter withStatuses(Set<GapStatus> now) {
        return new PluginFilter(now, scope, pack, kinds, palette, category, search, sort);
    }

    PluginFilter withPackages(PackageScope now, String onePackage) {
        return new PluginFilter(statuses, now, onePackage, kinds, palette, category, search, sort);
    }

    PluginFilter withKinds(Set<MemberKind> now) {
        return new PluginFilter(statuses, scope, pack, now, palette, category, search, sort);
    }

    PluginFilter withPalette(Set<PaletteState> now) {
        return new PluginFilter(statuses, scope, pack, kinds, now, category, search, sort);
    }

    PluginFilter withCategory(String now) {
        return new PluginFilter(statuses, scope, pack, kinds, palette, now, search, sort);
    }

    PluginFilter withSearch(String now) {
        return new PluginFilter(statuses, scope, pack, kinds, palette, category, now, sort);
    }

    PluginFilter withSort(PluginSort now) {
        return new PluginFilter(statuses, scope, pack, kinds, palette, category, search, now);
    }

    /** Whether {@code type} is shown. */
    boolean test(TypeView type) {
        if (!statuses.containsAll(EVERY_STATUS) && !statuses.contains(type.status())) return false;
        boolean inScope = switch (scope) {
            case API -> !type.internal();
            case INTERNAL -> type.internal();
            case ONE -> type.packageName().equals(pack);
            case ALL, UNKNOWN -> true;
        };
        if (!inScope) return false;
        if (!kinds.containsAll(EVERY_KIND)
                && type.members().stream().noneMatch(m -> kinds.stream().anyMatch(k -> k.of(m, type)))) {
            return false;
        }
        if (!palette.containsAll(EVERY_STATE)
                && type.members().stream().noneMatch(m -> palette.contains(type.paletteState(m.id())))) {
            return false;
        }
        if (!category.isEmpty() && !type.category().equals(category)) return false;
        if (search.isEmpty()) return true;
        String words = search.toLowerCase(Locale.ROOT);
        return type.name().toLowerCase(Locale.ROOT).contains(words) || type.members().stream()
                .anyMatch(m -> m.id().name().toLowerCase(Locale.ROOT).contains(words));
    }

    /**
     * The list's order, each ending by name.
     *
     * @param edited the types the window's accepted edits were about this session, the latest first: {@link
     *               PluginSort#LAST_EDITED}'s order, the rest after them
     */
    Comparator<TypeView> comparator(List<String> edited) {
        Comparator<TypeView> byName = Comparator.comparing(PluginFilter::simpleName).thenComparing(TypeView::name);
        return switch (sort) {
            case PROBLEMS_FIRST, UNKNOWN -> Comparator.comparing(TypeView::status, GapStatus.WORST_FIRST)
                    .thenComparing(byName);
            case NAME -> byName;
            case PACKAGE -> Comparator.comparing(TypeView::packageName).thenComparing(byName);
            case MEMBERS -> Comparator.comparingInt((TypeView t) -> -t.members().size()).thenComparing(byName);
            case LAST_EDITED -> Comparator.comparingInt((TypeView t) -> {
                int at = edited.indexOf(t.name());
                return at < 0 ? Integer.MAX_VALUE : at;
            }).thenComparing(byName);
        };
    }

    /** {@code view} with only the types shown, in the list's order, and each kind's gaps and steps of those types. */
    PluginView apply(PluginView view, List<String> edited) {
        List<TypeView> types = view.types().stream().filter(this::test).sorted(comparator(edited)).toList();
        Set<String> shown = types.stream().map(TypeView::name).collect(Collectors.toSet());
        List<PluginView.KindView> byKind = view.byKind().stream()
                .map(k -> new PluginView.KindView(k.kind(),
                        k.gaps().stream().filter(g -> shown.contains(g.member().owner())).toList(),
                        k.steps().stream().filter(s -> s.type().isEmpty() || shown.contains(s.type())).toList()))
                .toList();
        return new PluginView(types, byKind, view.counts(), view.stale(), view.readOnly(), view.failure(),
                view.noLibrary(), view.easy());
    }

    /** The filter as the settings of this computer keep it: each field by name, sets as comma-separated ids. */
    Map<String, String> fields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("statuses", ids(statuses, GapStatus::id));
        fields.put("scope", scope.id());
        fields.put("package", pack);
        fields.put("kinds", ids(kinds, MemberKind::id));
        fields.put("palette", ids(palette, PaletteState::id));
        fields.put("category", category);
        fields.put("search", search);
        fields.put("sort", sort.id());
        return fields;
    }

    /** The filter {@link #fields} kept; a field missing is the default's, an id no longer known left out. */
    static PluginFilter of(Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) return DEFAULT;
        return new PluginFilter(
                read(fields, "statuses", DEFAULT.statuses, GapStatus::fromId, GapStatus.UNKNOWN),
                PackageScope.fromId(fields.getOrDefault("scope", DEFAULT.scope.id())),
                fields.getOrDefault("package", ""),
                read(fields, "kinds", DEFAULT.kinds, MemberKind::fromId, MemberKind.UNKNOWN),
                read(fields, "palette", DEFAULT.palette, PaletteState::fromId, PaletteState.UNKNOWN),
                fields.getOrDefault("category", ""), fields.getOrDefault("search", ""),
                PluginSort.fromId(fields.getOrDefault("sort", DEFAULT.sort.id())));
    }

    static String simpleName(TypeView type) {
        return type.name().substring(type.name().lastIndexOf('.') + 1);
    }

    private static <E> String ids(Collection<E> values, Function<E, String> id) {
        return values.stream().map(id).sorted().collect(Collectors.joining(","));
    }

    private static <E> Set<E> read(Map<String, String> fields, String name, Set<E> fallback,
                                   Function<String, E> fromId, E unknown) {
        String kept = fields.get(name);
        if (kept == null) return fallback;
        return Arrays.stream(kept.split(",")).filter(s -> !s.isBlank()).map(fromId).filter(e -> e != unknown)
                .collect(Collectors.toSet());
    }

    private static <E extends Enum<E>> Set<E> every(Class<E> type, E unknown) {
        EnumSet<E> all = EnumSet.allOf(type);
        all.remove(unknown);
        return Set.copyOf(all);
    }

    /** Which packages the list shows. */
    enum PackageScope {
        API("api", "API packages"),
        INTERNAL("internal", "Internal packages"),
        ALL("all", "All packages"),
        ONE("one", "One package"),
        UNKNOWN("unknown", "Unknown");

        private final String id;
        private final String displayName;

        PackageScope(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        String id() {
            return id;
        }

        String displayName() {
            return displayName;
        }

        static PackageScope fromId(String id) {
            return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst().orElse(UNKNOWN);
        }
    }

    /** A member's kind as the filter names it: its role, or an overload of a name the type has several of. */
    enum MemberKind {
        FACTORY("factory", "Factories"),
        CHAIN_STEP("chain-step", "Chain steps"),
        READER("reader", "Readers"),
        OTHER("other", "Other methods"),
        OVERLOAD("overload", "Overloads"),
        UNKNOWN("unknown", "Unknown");

        private final String id;
        private final String displayName;

        MemberKind(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        String id() {
            return id;
        }

        String displayName() {
            return displayName;
        }

        /** Whether {@code member} of {@code type} is of this kind. */
        boolean of(LibraryMember member, TypeView type) {
            LibraryApi.Role role = member.role();
            return switch (this) {
                case FACTORY -> role == LibraryApi.Role.FACTORY;
                case CHAIN_STEP -> role == LibraryApi.Role.BUILDER;
                case READER -> role == LibraryApi.Role.READER;
                case OTHER -> role == LibraryApi.Role.STATIC || role == LibraryApi.Role.ACTION;
                case OVERLOAD -> type.members().stream().filter(m -> m.id().name().equals(member.id().name()))
                        .count() > 1;
                case UNKNOWN -> false;
            };
        }

        static MemberKind fromId(String id) {
            return Arrays.stream(values()).filter(k -> k.id.equals(id)).findFirst().orElse(UNKNOWN);
        }
    }

    /** The type list's order. */
    enum PluginSort {
        PROBLEMS_FIRST("problems-first", "Problems first"),
        NAME("name", "Name"),
        PACKAGE("package", "Package"),
        MEMBERS("members", "Most members"),
        LAST_EDITED("last-edited", "Last edited"),
        UNKNOWN("unknown", "Unknown");

        private final String id;
        private final String displayName;

        PluginSort(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        String id() {
            return id;
        }

        String displayName() {
            return displayName;
        }

        static PluginSort fromId(String id) {
            return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst().orElse(UNKNOWN);
        }
    }
}
