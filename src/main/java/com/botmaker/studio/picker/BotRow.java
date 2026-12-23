// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.picker;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.core.plugin.HostParamScope;
import com.botmaker.core.plugin.HostPluginValues;
import com.botmaker.core.plugin.HostRuns;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginWrite;
import com.botmaker.core.project.params.BotRecords;
import com.botmaker.core.project.params.JavaChoices;
import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.JavaParameters;
import com.botmaker.core.project.params.ParamDeclaration;
import com.botmaker.core.project.params.Secrets;
import com.botmaker.core.project.params.ThisPcValues;
import com.botmaker.core.run.values.BotValues;
import com.botmaker.java.edit.palette.ApiDocs;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.plugin.host.PluginLoader;
import com.botmaker.studio.ui.app.params.ParamValueWidgets;
import com.botmaker.studio.ui.app.params.ValueEditors;
import javafx.scene.Node;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One bot's parameters, each drawn as the Parameters window draws it, for someone who is not at this PC (design
 * {@code 2026-12-22-phone-parameter-editors-design.md} § 6). Nothing here opens the bot, and an editor drawn here can
 * change this PC's values of the bot's parameters and nothing else: a write into the bot's code is refused.
 */
final class BotRow implements AutoCloseable {

    /** What is said of a write that is not a parameter's. */
    static final String ON_THE_PC = "This is changed on the PC, in Studio.";
    static final String SECRET = "A secret is set on the PC only.";
    static final String DURING_RUN = "The bot writes this value itself while it runs.";
    static final String GONE = "The bot no longer has this parameter.";

    /**
     * One parameter's row.
     *
     * @param node    what is drawn; null when it is refused
     * @param editor  the row and what reads the value it shows
     * @param refusal why there is none, a sentence
     */
    record Drawn(Node node, Optional<ValueEditors.Editor> editor, Optional<String> refusal) {

        private static Drawn refused(String why) {
            return new Drawn(null, Optional.empty(), Optional.of(why));
        }
    }

    private final BoundBot bot;
    /** The value each drawn row stands for, as this PC keeps it; empty for one that follows the author's. */
    private final Map<ParamKey, Optional<String>> seen = new ConcurrentHashMap<>();

    private BotRow(BoundBot bot) {
        this.bot = bot;
    }

    /** Binds the bot's plugins, which takes seconds; off the FX thread. {@code said} is told each write refused. */
    static BotRow open(Path bot, Consumer<String> said) throws IOException {
        return over(() -> BoundBot.bind(bot), said);
    }

    /** The same, over jars already resolved. */
    static BotRow open(Path bot, List<String> classpath, Consumer<String> said) throws IOException {
        return over(() -> BoundBot.bind(bot, classpath), said);
    }

    private static BotRow over(Supplier<BoundBot> bind, Consumer<String> said) throws IOException {
        BoundBot bound;
        try {
            bound = bind.get();
        } catch (RuntimeException | LinkageError e) {
            throw new IOException("The bot's plugins could not be loaded: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        }
        BotRow row = new BotRow(bound);
        bound.in(() -> {
            HostRuns.install(row.requests(said), OptionalLong::empty, null);
            HostPluginValues.installForwarding(bound.config(), bound.state(), bound.services(), row::write);
            return null;
        });
        return row;
    }

    /** The bot's plugins that did not load, each with why: their types are drawn by the host's own rows. */
    List<String> notLoaded() {
        return bot.plugins().failures().stream().map(PluginLoader.PluginFailure::describe).toList();
    }

    /** Every parameter Studio shows of the bot, one that is refused here too. */
    List<ParamKey> parameters() {
        return bot.in(() -> shown().stream().flatMap(row -> JavaParameters.key(bot.config(), bot.state(), row).stream()).toList());
    }

    /** The row of one parameter, in its bot's plugin set; on the FX thread. */
    Drawn draw(ParamKey parameter) {
        // A click runs outside any PluginHost.in, so the set is the one shown too, as a bot's settings do.
        PluginHost.show(bot.plugins());
        return bot.in(() -> drawn(parameter));
    }

    private List<JavaParameter> shown() {
        HostParamScope scope = HostParamScope.over(HostPluginValues.live());
        return JavaParameters.scan(bot.config(), bot.state()).stream().filter(scope::shown).toList();
    }

    private Drawn drawn(ParamKey key) {
        // Before the row is read: a value set between the two is then refused at the save, never written over.
        Optional<String> body = ThisPcValues.of(bot.config(), bot.state()).flatMap(mine -> mine.values().body(key));
        List<JavaParameter> rows = shown();
        JavaParameter parameter = rows.stream()
                .filter(row -> JavaParameters.key(bot.config(), bot.state(), row).filter(key::equals).isPresent())
                .findFirst().orElse(null);
        if (parameter == null) return Drawn.refused(GONE);
        BotRecords records = BotRecords.scan(bot.config(), bot.state(), PluginHost.grammar());
        Optional<String> refused = refusal(parameter, records);
        if (refused.isPresent()) return Drawn.refused(refused.get());

        List<ParamValueWidgets.ValueEditor> editors = new ArrayList<>();
        Node node = ParamValueWidgets.build(parameter.className(), parameter.row(), parameter.form(), bot.config(),
                ApiDocs.EMPTY, records, JavaChoices.offered(bot.config(), bot.state(), rows)
                        .getOrDefault(parameter.qualified(), List.of()), editors);
        // No reader: the row only says why its type has no editor.
        if (editors.isEmpty()) return Drawn.refused(ON_THE_PC);
        ParamValueWidgets.ValueEditor editor = editors.getFirst();
        seen.put(key, body);
        return new Drawn(node, Optional.of(new ValueEditors.Editor(node, () -> bot.in(editor.read()))),
                Optional.empty());
    }

    /** Why nobody away from this PC may change {@code parameter}; empty when they may. */
    private static Optional<String> refusal(JavaParameter parameter, BotRecords records) {
        if (Secrets.in(parameter.form(), records, PluginHost.grammar())
                || parameter.row().value().map(JavaValue::node).filter(Secrets::named).isPresent()) {
            return Optional.of(SECRET);
        }
        if (parameter.row().duringRun()) return Optional.of(DURING_RUN);
        // An old field's value is in the bot's code, where a group's is this PC's.
        if (!parameter.group()) return Optional.of(ON_THE_PC);
        if (!parameter.editable()) return Optional.of(sentence(parameter.note()));
        return Optional.empty();
    }

    /**
     * What a plugin's editor writes besides its own value. Another parameter of that plugin is written on this PC, as
     * the row itself is, never into its declaration; everything else is the bot's code. The bot's own parameters have
     * no id a plugin names, so a blank one is refused rather than matched to them.
     */
    Optional<String> write(PluginWrite write) {
        if (!(write instanceof PluginWrite.SetValue set) || set.id() == null || set.id().isBlank()) {
            return Optional.of(ON_THE_PC);
        }
        return bot.in(() -> {
            JavaParameter parameter = JavaParameters.scan(bot.config(), bot.state()).stream()
                    .filter(row -> set.id().equals(row.managedId())).findFirst().orElse(null);
            if (parameter == null) return Optional.of(ON_THE_PC);
            BotRecords records = BotRecords.scan(bot.config(), bot.state(), PluginHost.grammar());
            Optional<String> refused = refusal(parameter, records);
            if (refused.isPresent()) return refused;
            ThisPcValues mine = ThisPcValues.of(bot.config(), bot.state()).orElse(null);
            ParamDeclaration declared = mine == null ? null : mine.declaration(bot.config(), parameter).orElse(null);
            if (declared == null) return Optional.of(ON_THE_PC);
            // An editor may write its own row's value this way too: over what the row shows, as a pick is.
            Optional<String> shown = seen.get(declared.key());
            return shown == null ? mine.values().write(declared, set.value(), label(declared))
                    : replace(mine, declared, shown, set.value());
        });
    }

    private Optional<String> replace(ThisPcValues mine, ParamDeclaration declared, Optional<String> from,
                                     JavaValue value) {
        BotValues.Replaced done = mine.values().replace(declared, from, value, label(declared));
        seen.put(declared.key(), done.seen());
        return done.refused();
    }

    /** {@code parameter}'s row is no longer shown: nothing more is picked in it. */
    void left(ParamKey parameter) {
        seen.remove(parameter);
    }

    /**
     * Writes what was picked in {@code parameter}'s row over the value it was drawn from, or last saved; why not when
     * it could not be, {@link BotValues#CHANGED_MEANWHILE} when the value is another by now.
     */
    Optional<String> save(ParamKey parameter, JavaValue value) {
        Optional<String> from = seen.get(parameter);
        if (from == null) return Optional.of(GONE);
        return bot.in(() -> {
            ThisPcValues mine = ThisPcValues.of(bot.config(), bot.state()).orElse(null);
            ParamDeclaration declared = declared(mine, parameter).orElse(null);
            if (declared == null) return Optional.of(GONE);
            return replace(mine, declared, from, value);
        });
    }

    /** Whether the value {@code parameter}'s row was drawn from, or last saved, is still the bot's. */
    boolean current(ParamKey parameter) {
        return bot.in(() -> {
            ThisPcValues mine = ThisPcValues.of(bot.config(), bot.state()).orElse(null);
            return declared(mine, parameter).isPresent()
                    && mine.values().body(parameter).equals(seen.get(parameter));
        });
    }

    private static Optional<ParamDeclaration> declared(ThisPcValues mine, ParamKey parameter) {
        if (mine == null) return Optional.empty();
        return mine.byPlace().values().stream().filter(each -> each.key().equals(parameter)).findFirst();
    }

    private static String label(ParamDeclaration parameter) {
        return "Set " + parameter.name() + " from the phone";
    }

    /** A plugin's runs and its status line: no run starts from a picker, and each line is told. */
    private HostRuns.Requests requests(Consumer<String> said) {
        return new HostRuns.Requests() {
            @Override
            public void start() {
                said.accept(ON_THE_PC);
            }

            @Override
            public void startEntry(String title, String mainClass, String arguments, List<String> pins) {
                said.accept(ON_THE_PC);
            }

            @Override
            public void stop() {
                said.accept(ON_THE_PC);
            }

            @Override
            public void status(String message) {
                said.accept(message);
            }
        };
    }

    private static String sentence(String note) {
        if (note == null || note.isBlank()) return ON_THE_PC;
        String whole = Character.toUpperCase(note.charAt(0)) + note.substring(1);
        return whole.endsWith(".") ? whole : whole + ".";
    }

    @Override
    public void close() {
        bot.close();
    }
}
