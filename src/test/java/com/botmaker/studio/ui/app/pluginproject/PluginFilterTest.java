// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.PluginView.KindView;
import com.botmaker.cli.engine.PluginView.PaletteState;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.MemberKind;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.PackageScope;
import com.botmaker.studio.ui.app.pluginproject.PluginFilter.PluginSort;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The plugin window's filter and sort (plan {@code 2026-12-19-plugin-window-guidance.md} phase 4). */
class PluginFilterTest {

    private static final TypeView ZETA = type("a.b.Zeta", List.of(GapKind.UNSHAPED_FACTORY), List.of(),
            member("a.b.Zeta", "of", Role.FACTORY));
    private static final TypeView MID = type("a.b.Mid", List.of(GapKind.NO_REF), List.of(),
            member("a.b.Mid", "greetAll", Role.STATIC), member("a.b.Mid", "then", Role.BUILDER));
    private static final TypeView ALPHA = type("a.c.Alpha", List.of(), List.of(offer("a.c.Alpha", "util")),
            member("a.c.Alpha", "size", Role.READER), member("a.c.Alpha", "put", Role.ACTION),
            member("a.c.Alpha", "put", Role.ACTION));
    private static final TypeView INSIDE = type("a.internal.Helper", List.of(), List.of(),
            member("a.internal.Helper", "help", Role.STATIC));
    private static final List<TypeView> THREE = List.of(ZETA, MID, ALPHA);

    @Test
    void the_default_hides_an_internal_package() {
        assertFalse(PluginFilter.DEFAULT.test(INSIDE), "a.internal.Helper is what a bot only receives");
        assertTrue(PluginFilter.DEFAULT.test(ALPHA));
        assertTrue(PluginFilter.DEFAULT.withPackages(PackageScope.INTERNAL, "").test(INSIDE));
        assertFalse(PluginFilter.DEFAULT.withPackages(PackageScope.INTERNAL, "").test(ALPHA));
        assertTrue(PluginFilter.DEFAULT.withPackages(PackageScope.ALL, "").test(INSIDE));
    }

    @Test
    void a_search_matches_a_member_name_or_the_type_name() {
        PluginFilter greet = PluginFilter.DEFAULT.withSearch(" GREET ");

        assertEquals(List.of(MID), THREE.stream().filter(greet::test).toList());
        assertEquals(List.of(ALPHA), THREE.stream().filter(PluginFilter.DEFAULT.withSearch("alp")::test).toList());
    }

    @Test
    void each_sort_orders_three_types() {
        assertEquals(List.of(ZETA, MID, ALPHA), sorted(PluginSort.PROBLEMS_FIRST, List.of()));
        assertEquals(List.of(ALPHA, MID, ZETA), sorted(PluginSort.NAME, List.of()));
        assertEquals(List.of(MID, ZETA, ALPHA), sorted(PluginSort.PACKAGE, List.of()));
        assertEquals(List.of(ALPHA, MID, ZETA), sorted(PluginSort.MEMBERS, List.of()));
        assertEquals(List.of(ZETA, ALPHA, MID), sorted(PluginSort.LAST_EDITED, List.of("a.b.Zeta")),
                "the edited first, the rest by name");
    }

    @Test
    void one_package_shows_only_its_types() {
        PluginFilter ab = PluginFilter.DEFAULT.withPackages(PackageScope.ONE, "a.b");

        assertEquals(List.of(ZETA, MID), THREE.stream().filter(ab::test).toList());
        assertEquals("", PluginFilter.DEFAULT.withPackages(PackageScope.API, "a.b").pack(),
                "only ONE names a package");
    }

    @Test
    void a_palette_state_shows_the_types_with_a_member_in_it() {
        TypeView hiding = type("a.b.Hides", List.of(), List.of(new GlueStep(GlueKind.PALETTE, "hidden", "a.b.Hides",
                List.of(new Member("a.b.Hides", "secret", "()V")), List.of(), "Palette.java", 3)),
                member("a.b.Hides", "secret", Role.ACTION));
        PluginFilter hidden = PluginFilter.DEFAULT.withPalette(Set.of(PaletteState.HIDDEN));

        assertTrue(hidden.test(hiding));
        assertFalse(hidden.test(ALPHA), "Alpha is offered");
        assertTrue(PluginFilter.DEFAULT.withPalette(Set.of(PaletteState.OFFERED)).test(ALPHA));
        assertTrue(PluginFilter.DEFAULT.withCategory("util").test(ALPHA));
        assertFalse(PluginFilter.DEFAULT.withCategory("util").test(MID));
    }

    @Test
    void a_member_kind_shows_the_types_with_such_a_member() {
        assertEquals(List.of(MID), THREE.stream()
                .filter(PluginFilter.DEFAULT.withKinds(Set.of(MemberKind.CHAIN_STEP))::test).toList());
        assertEquals(List.of(ALPHA), THREE.stream()
                .filter(PluginFilter.DEFAULT.withKinds(Set.of(MemberKind.OVERLOAD))::test).toList());
        assertEquals(List.of(), THREE.stream().filter(PluginFilter.DEFAULT.withKinds(Set.of())::test).toList());
    }

    @Test
    void a_status_shows_only_its_types() {
        PluginFilter problems = PluginFilter.DEFAULT.withStatuses(Set.of(GapStatus.PROBLEM));

        assertEquals(List.of(ZETA), THREE.stream().filter(problems::test).toList());
    }

    @Test
    void the_fields_read_back_and_an_unknown_id_is_left_out() {
        PluginFilter kept = PluginFilter.DEFAULT.withPackages(PackageScope.ONE, "a.b").withSearch("greet")
                .withPalette(Set.of(PaletteState.HIDDEN)).withSort(PluginSort.MEMBERS).withCategory("util");

        assertEquals(kept, PluginFilter.of(kept.fields()));
        assertEquals(PluginFilter.DEFAULT, PluginFilter.of(Map.of()));
        Map<String, String> odd = new HashMap<>(PluginFilter.DEFAULT.fields());
        odd.put("kinds", "factory,gone");
        odd.put("sort", "gone");
        PluginFilter read = PluginFilter.of(odd);
        assertEquals(Set.of(MemberKind.FACTORY), read.kinds());
        assertEquals(PluginSort.PROBLEMS_FIRST, read.sort());
    }

    @Test
    void the_filtered_view_keeps_each_kind_to_the_types_shown() {
        Gap inside = new Gap(GapKind.NO_REF, new Member("a.internal.Helper", "help", "()V"), "why");
        Gap zeta = ZETA.gaps().getFirst();
        PluginView view = new PluginView(List.of(ZETA, INSIDE), List.of(new KindView(GlueKind.REFS,
                List.of(zeta, inside), List.of())), Map.of(), List.of(), List.of(), "", "", List.of());

        PluginView shown = PluginFilter.DEFAULT.apply(view, List.of());

        assertEquals(List.of(ZETA), shown.types());
        assertEquals(List.of(zeta), shown.byKind().getFirst().gaps());
    }

    private static List<TypeView> sorted(PluginSort sort, List<String> edited) {
        return THREE.stream().sorted(PluginFilter.DEFAULT.withSort(sort).comparator(edited)).toList();
    }

    private static TypeView type(String name, List<GapKind> gaps, List<GlueStep> palette, LibraryMember... members) {
        return new TypeView(name, gaps.stream().map(k -> new Gap(k, Member.type(name), "why")).toList(), List.of(),
                List.of(), List.of(), palette, List.of(members));
    }

    private static LibraryMember member(String owner, String name, Role role) {
        return new LibraryMember(new Member(owner, name, "()V"), role);
    }

    private static GlueStep offer(String owner, String category) {
        return new GlueStep(GlueKind.PALETTE, "offer", owner, List.of(), List.of(category), "Palette.java", 1);
    }
}
