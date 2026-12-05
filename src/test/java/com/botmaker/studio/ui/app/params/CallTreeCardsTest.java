// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.project.params.BotMarks;
import com.botmaker.core.project.params.GroupName;
import com.botmaker.core.project.params.ParamDeclaration;
import com.botmaker.core.project.params.ParamIds;
import com.botmaker.core.project.params.SharedGroups;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.grammar.TypeShape;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Parameters window's cards over a call tree (plan {@code 2026-12-04-params-variants.md} phase 7, layout A): a card
 * the top shares lists its bots, a mixed one each bot's value, a split one its bots and plugin version, and each called
 * bot's own parameters fold under <i>Bots it calls</i>.
 */
class CallTreeCardsTest {

    private static final Coordinate SDK = Coordinate.of("com.example", "sdk");
    private static final Coordinate FARM = Coordinate.of("com.farm", "Farm");
    private static final Coordinate SIGN_IN = Coordinate.of("com.signin", "GoogleSignIn");
    private static final Coordinate SIGN_OUT = Coordinate.of("com.signout", "GoogleSignOut");
    private static final ParamKey BACKEND = new ParamKey(SDK, "LINUX_BACKEND");
    private static final ParamKey CONFIDENCE = new ParamKey(SDK, "CONFIDENCE");
    private static final TypeShape BACKENDS = new TypeShape.OfEnum("com.example.sdk.Backend",
            new TreeSet<>(List.of("WAYLAND", "X11")));
    private static final TypeShape MORE_BACKENDS = new TypeShape.OfEnum("com.example.sdk.Backend",
            new TreeSet<>(List.of("WAYLAND", "X11", "HEADLESS")));
    private static final TypeShape DOUBLE = new TypeShape.Named("double");

    @TempDir
    Path config;

    @Test
    void sharedCardListsItsBots() {
        SharedGroups.Group backend = tree().shared(BACKEND).orElseThrow();

        assertEquals("Farm · GoogleSignOut", ParamCards.bots(backend));
        assertFalse(backend.mixed());
    }

    @Test
    void mixedCardSaysEachValue() {
        SharedGroups.Group confidence = tree().shared(CONFIDENCE).orElseThrow();

        assertTrue(confidence.mixed());
        assertEquals("Farm 0.92 · GoogleSignIn 0.8 · GoogleSignOut 0.8", ParamCards.values(confidence));
    }

    @Test
    void splitCardTaggedWithBotAndPluginVersion() {
        ParamCards.Tree tree = tree();

        assertEquals(1, tree.split().size(), "GoogleSignIn's backend has another constant");
        SharedGroups.Group split = tree.split().getFirst();
        assertEquals(BACKEND, split.key());
        assertEquals("GoogleSignIn · SDK 1.2", ParamCards.tag(split, plugin -> "SDK"));
    }

    @Test
    void calledBotsFoldTheirOwn() {
        ParamCards.Tree tree = tree();

        assertEquals("Bots it calls (2)", ParamCards.calledTitle(tree));
        ParamCards.Called signIn = tree.called().getFirst();
        assertEquals("GoogleSignIn 1.2", ParamCards.heading(signIn));
        assertEquals(List.of("email"), signIn.own().stream().map(own -> own.declared().name()).toList());
        assertEquals(List.of(), tree.called().get(1).own());
    }

    @Test
    void noTreeNoCards() {
        ParamCards.Tree none = ParamCards.Tree.of(List.of());

        assertEquals(ParamCards.Tree.NONE, none);
        assertEquals(Optional.empty(), none.shared(BACKEND));
        assertEquals(List.of(), none.split());
    }

    @Test
    void searchFindsMembersByNameOrValue() {
        SharedGroups.Member email = tree().called().getFirst().own().getFirst();

        assertTrue(ParamCards.finds(ParamCards.Filter.NONE.searching("mail"), email));
        assertTrue(ParamCards.finds(ParamCards.Filter.NONE.searching("me@"), email));
        assertFalse(ParamCards.finds(ParamCards.Filter.NONE.searching("gold"), email));
    }

    /**
     * Farm (SDK 1.4) calls GoogleSignIn (SDK 1.2, a wider backend, its own email) and GoogleSignOut (SDK 1.4); Farm's
     * confidence is set to 0.92, the others run on their author's 0.8.
     */
    private ParamCards.Tree tree() {
        BotValues farm = BotValues.of(config, FARM);
        SharedGroups.Bot top = bot(farm, FARM, "", "1.4", BACKENDS, false);
        SharedGroups.Bot signIn = bot(farm.calls(SIGN_IN), SIGN_IN, "1.2", "1.2", MORE_BACKENDS, true);
        SharedGroups.Bot signOut = bot(farm.calls(SIGN_OUT), SIGN_OUT, "2.0", "1.4", BACKENDS, false);
        ParamDeclaration confidence = top.declared().parameters().stream()
                .filter(declared -> declared.key().equals(CONFIDENCE)).findFirst().orElseThrow();
        assertEquals(Optional.empty(), farm.write(confidence, "0.92", "Set confidence"));
        return ParamCards.Tree.of(List.of(top, signIn, signOut));
    }

    /** {@code bot}'s SDK group, marked as a plugin's, and, when {@code email}, its own {@code email} parameter. */
    private static SharedGroups.Bot bot(BotValues values, Coordinate bot, String version, String sdk,
                                        TypeShape backend, boolean email) {
        CompilationUnit marker = SourceParser.parse(JavaLevel.LATEST, """
                package %s.params.sdk;

                import com.botmaker.bot.params.Param;

                @Param.Marker
                public @interface Own {
                    Id value();

                    enum Id { EMAIL }
                }
                """.formatted(bot.groupId()));
        CompilationUnit group = SourceParser.parse(JavaLevel.LATEST, """
                package %s.params.sdk;

                import com.botmaker.bot.params.Param;
                import com.example.sdk.Backend;
                import com.example.sdk.SdkValue;

                @Param
                public class Running {
                    @SdkValue(SdkValue.Id.LINUX_BACKEND)
                    public static Backend linuxBackend() { return Backend.WAYLAND; }

                    @SdkValue(SdkValue.Id.CONFIDENCE)
                    public static double confidence() { return 0.8; }
                %s}
                """.formatted(bot.groupId(), email
                ? "\n    @Own(Own.Id.EMAIL)\n    public static String email() { return \"me@x\"; }\n" : ""));
        ParamIds.Owners owners = new ParamIds.Owners(bot, ParamIds.botMarkers(List.of(marker)),
                Map.of("com.example.sdk.SdkValue", SDK));
        List<ParamDeclaration> declared = new ArrayList<>();
        TypeDeclaration type = (TypeDeclaration) group.types().getFirst();
        for (MethodDeclaration method : type.getMethods()) {
            ParamIds.Mark mark = ParamIds.marks(method, owners).getFirst();
            declared.add(new ParamDeclaration(mark.key(), mark.marker(), GroupName.of(type), method));
        }
        return new SharedGroups.Bot(bot, version, new BotMarks.Declared(declared, Map.of()),
                Map.of(BACKEND, backend, CONFIDENCE, DOUBLE), values, Map.of(SDK, sdk));
    }
}
