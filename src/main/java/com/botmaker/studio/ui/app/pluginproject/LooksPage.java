// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.pluginproject;

import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.cli.engine.PluginView.TypeView;
import com.botmaker.core.edit.CanvasEdit;
import com.botmaker.core.edit.EditResult;
import com.botmaker.core.plugin.HostServices;
import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.plugin.PluginSet;
import com.botmaker.java.types.ProjectAnalyzer;
import com.botmaker.java.types.ResolvedType;
import com.botmaker.studio.core.CodeBlock;
import com.botmaker.studio.core.ValueSlot;
import com.botmaker.studio.plugin.HostSlotContext;
import com.botmaker.studio.services.CodeEditorService;
import com.botmaker.studio.ui.render.components.pickers.FilledPills;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A type's <i>Looks like</i> tab (plan {@code 2026-12-19-plugin-window-guidance.md} phase 8, layout B): what a bot's
 * author sees of the type, drawn against the plugin's showcase bot. On the left a canvas: the type's palette block
 * under its category, then the showcase's method of the type ({@code com.showcase.Looks}) as the bot editor draws it,
 * read-only; on the right an inspector, where a click on the block or on the slot opens what edits it: the plugin's
 * editors and pickers that claim the slot as chips above the one shown, and <i>change ▾</i> with the type's factories.
 *
 * <p>A pick writes the showcase's method only, through the showcase's own editor service: the plugin's code changes
 * only by the window's other tabs. FX thread.
 */
final class LooksPage {

    /** The showcase bot as Studio holds it: its editor service, on {@code Looks} once drawn, and its plugins. */
    interface Showcase {
        CodeEditorService context();

        PluginSet plugins();
    }

    private final TypeView type;
    private final Showcase showcase;
    private final CodeEditorService context;
    private final VBox inspector = new VBox(8);
    private final Label status = new Label();

    private LooksPage(TypeView type, Showcase showcase) {
        this.type = type;
        this.showcase = showcase;
        this.context = showcase.context();
    }

    /**
     * The tab's content for {@code type}: the build's first error when {@code failure} says the plugin does not
     * build, {@code waiting} while there is no showcase yet, else the canvas and the inspector.
     */
    static Node of(TypeView type, String failure, String waiting, Showcase showcase) {
        if (failure != null && !failure.isBlank()) {
            return padded(TypePage.hint("Doesn't build: " + failure.strip().lines().findFirst().orElse("")
                    + "\nThe tab draws the plugin's local build once it builds."));
        }
        if (showcase == null) return padded(TypePage.hint(waiting));
        LooksPage page = new LooksPage(type, showcase);
        return PluginHost.in(showcase.plugins(), page::draw);
    }

    private static Node padded(Node node) {
        VBox box = new VBox(node);
        box.setPadding(new Insets(10));
        return box;
    }

    private Node draw() {
        VBox canvas = new VBox(8);
        canvas.setPadding(new Insets(10));
        canvas.getStyleClass().add("looks-canvas");
        canvas.getChildren().addAll(palette());
        canvas.getChildren().add(TypePage.section("In a bot"));
        Optional<MethodDeclaration> method = method();
        CodeBlock drawn = method.map(m -> context.getState().getNodeToBlockMap().get(m)).orElse(null);
        Node shown = drawn == null ? null : drawn.getUINode(context);
        if (shown == null) {
            canvas.getChildren().add(TypePage.hint(method.isEmpty()
                    ? "The showcase holds no sample of " + TypePage.simple(type.name())
                      + ": the plugin declares none, and the type has no fresh value."
                    : "The showcase's method of " + TypePage.simple(type.name()) + " could not be drawn."));
        } else {
            canvas.getChildren().add(shown);
            // Read-only: a press on the canvas opens the inspector, never the slot's own control.
            shown.addEventFilter(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
            shown.addEventFilter(MouseEvent.MOUSE_CLICKED, e -> {
                e.consume();
                showSlot();
            });
        }
        status.setWrapText(true);
        status.getStyleClass().add("dialog-status");
        inspector.setPadding(new Insets(10));
        inspector.setMinWidth(220);
        inspector.getStyleClass().add("looks-inspector");
        if (initializer().isPresent()) {
            showSlot();
        } else {
            inspector.getChildren().setAll(TypePage.hint("Click the block or the slot to see what edits it."));
        }
        ScrollPane left = new ScrollPane(canvas);
        left.setFitToWidth(true);
        ScrollPane right = new ScrollPane(inspector);
        right.setFitToWidth(true);
        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.6);
        return split;
    }

    // --- The canvas ---------------------------------------------------------------------------------------------

    /** The type's palette block under its category, as the palette offers it, or why it is not there. */
    private List<Node> palette() {
        List<Node> rows = new ArrayList<>();
        Optional<GlueStep> offer = type.palette().stream().filter(s -> s.step().equals("offer")).findFirst();
        if (offer.isEmpty()) {
            rows.add(TypePage.section("Palette"));
            rows.add(TypePage.hint("Not offered in the palette: the Palette tab offers it."));
            return rows;
        }
        String category = offer.get().words().isEmpty() ? "util" : offer.get().words().getFirst();
        rows.add(TypePage.section("Palette  ▸  " + category));
        for (LibraryMember member : type.members()) {
            if (member.role() == Role.FACTORY || hidden(member)) continue;
            Label block = new Label(label(member));
            block.getStyleClass().addAll("menu-entry", "looks-palette-block");
            block.setOnMouseClicked(e -> showBlock(member, category));
            rows.add(block);
        }
        if (rows.size() == 1) rows.add(TypePage.hint("Every member is hidden from the palette."));
        return rows;
    }

    private boolean hidden(LibraryMember member) {
        return type.palette().stream().anyMatch(s -> s.step().equals("hidden")
                && s.members().stream().anyMatch(m -> m.name().equals(member.id().name())));
    }

    private String label(LibraryMember member) {
        return type.palette().stream()
                .filter(s -> s.step().equals("label") && s.members().stream()
                        .anyMatch(m -> m.name().equals(member.id().name())))
                .findFirst().map(s -> String.join(" ", s.words()))
                .orElse(member.id().name());
    }

    /** The showcase's method of this type: the one whose local is of it, read off the drawn file. */
    private Optional<MethodDeclaration> method() {
        Optional<CompilationUnit> unit = context.getState().getCompilationUnit();
        if (unit.isEmpty()) return Optional.empty();
        for (Object declared : unit.get().types()) {
            if (!(declared instanceof TypeDeclaration looks)) continue;
            for (MethodDeclaration method : looks.getMethods()) {
                if (local(method).filter(this::ofType).isPresent()) return Optional.of(method);
            }
        }
        return Optional.empty();
    }

    private static Optional<VariableDeclarationStatement> local(MethodDeclaration method) {
        if (method.getBody() == null) return Optional.empty();
        for (Object statement : method.getBody().statements()) {
            if (statement instanceof VariableDeclarationStatement local) return Optional.of(local);
        }
        return Optional.empty();
    }

    /** Whether {@code local} is of this type: by its binding, else by the name the showcase imports it by. */
    private boolean ofType(VariableDeclarationStatement local) {
        ITypeBinding binding = local.getType().resolveBinding();
        if (binding != null) return binding.getErasure().getBinaryName().equals(type.name());
        return local.getType().toString().equals(TypePage.simple(type.name()));
    }

    /** The sample's expression, asked again each time: an edit re-parses the file. */
    private Optional<Expression> initializer() {
        return method().flatMap(LooksPage::local)
                .map(local -> local.fragments().isEmpty() ? null
                        : ((VariableDeclarationFragment) local.fragments().getFirst()).getInitializer());
    }

    // --- The inspector ------------------------------------------------------------------------------------------

    /** The palette block picked: what a bot's author gets from it. */
    private void showBlock(LibraryMember member, String category) {
        inspector.getChildren().setAll(TypePage.section(label(member)),
                TypePage.hint("A block of the palette's " + category + " category: "
                        + TypePage.shown(member.id()) + ". A bot's author drops it on the canvas."));
    }

    /** The slot picked: the editors and pickers that claim it, as chips, the first shown, and change ▾. */
    private void showSlot() {
        Optional<Expression> sample = initializer();
        if (sample.isEmpty()) return;
        ResolvedType slotType = ProjectAnalyzer.resolveType(sample.get());
        HostSlotContext slot = new HostSlotContext(context, ValueSlot.at(() -> initializer().orElse(null)), slotType,
                null, -1, HostServices.forProject(context.getConfig()));
        List<PluginHost.OwnedEditor> claimants = PluginHost.in(showcase.plugins(), () -> claimants(slot));

        inspector.getChildren().setAll(TypePage.section("The slot of " + TypePage.simple(type.name())));
        VBox editor = new VBox(6);
        if (claimants.isEmpty()) {
            editor.getChildren().add(TypePage.hint("No editor of the plugin claims it: a bot's author edits it as "
                    + "an expression. The Gaps tab says what would give it one."));
        } else {
            FlowPane chips = new FlowPane(6, 6);
            ToggleGroup group = new ToggleGroup();
            for (PluginHost.OwnedEditor owned : claimants) {
                ToggleButton chip = new ToggleButton(chipName(owned));
                chip.getStyleClass().add("looks-chip");
                chip.setToggleGroup(group);
                chip.setOnAction(e -> {
                    chip.setSelected(true);
                    editor.getChildren().setAll(built(owned, slot));
                });
                chips.getChildren().add(chip);
            }
            inspector.getChildren().add(chips);
            ((ToggleButton) chips.getChildren().getFirst()).setSelected(true);
            editor.getChildren().setAll(built(claimants.getFirst(), slot));
        }
        inspector.getChildren().add(editor);
        changeMenu(sample.get()).ifPresent(inspector.getChildren()::add);
        Region gap = new Region();
        gap.setMinHeight(4);
        inspector.getChildren().addAll(gap, status,
                TypePage.hint("A pick changes the showcase's sample only, never the plugin."));
    }

    private static List<PluginHost.OwnedEditor> claimants(HostSlotContext slot) {
        List<PluginHost.OwnedEditor> claimants = new ArrayList<>();
        for (PluginHost.OwnedEditor owned : FilledPills.withEditors()) {
            try {
                if (owned.editor().matches(slot)) claimants.add(owned);
            } catch (RuntimeException | LinkageError e) {
                System.err.println("Plugin slot editor failed in the Looks like tab: " + e);
            }
        }
        return claimants;
    }

    /** The chip of an editor: its class's name, the plugin's name when another plugin's claims the slot too. */
    private static String chipName(PluginHost.OwnedEditor owned) {
        String name = owned.editor().getClass().getSimpleName();
        if (name.isBlank() || name.contains("Lambda")) name = "Editor";
        return name + " · " + owned.pluginName();
    }

    /** The editor built over the slot, in the showcase's plugins; a failure is said in its place. */
    private Node built(PluginHost.OwnedEditor owned, HostSlotContext slot) {
        try {
            Node node = PluginHost.in(showcase.plugins(), () -> owned.editor().create(slot));
            return node != null ? node : TypePage.hint("The editor drew nothing for this value.");
        } catch (RuntimeException | LinkageError e) {
            return TypePage.hint("The editor failed: " + e);
        }
    }

    /** change ▾: each factory of the type, which writes the sample as a call of it, its parts blank. */
    private Optional<Node> changeMenu(Expression sample) {
        List<LibraryMember> factories = type.members().stream().filter(m -> m.role() == Role.FACTORY).toList();
        if (factories.isEmpty()) return Optional.empty();
        // The type as the showcase names it, which its imports resolve (Looks imports what its locals are of).
        String scope = method().flatMap(LooksPage::local).map(local -> local.getType().toString())
                .orElse(TypePage.simple(type.name()));
        MenuButton change = new MenuButton("change ▾");
        change.getStyleClass().add("looks-change");
        // The factories' parts off the sample's own binding: the type is the plugin's, which the type index may lack.
        ITypeBinding bound = method().flatMap(LooksPage::local).map(local -> local.getType().resolveBinding())
                .orElse(null);
        List<IMethodBinding> statics = bound == null ? List.of() : Arrays.stream(bound.getDeclaredMethods())
                .filter(m -> Modifier.isStatic(m.getModifiers())).toList();
        for (LibraryMember factory : factories) {
            List<ResolvedType> parts = statics.stream()
                    .filter(m -> m.getName().equals(factory.id().name())
                            && factory.id().descriptor().startsWith(parameters(m)))
                    .findFirst()
                    .map(m -> Arrays.stream(m.getParameterTypes()).map(ResolvedType::of).toList())
                    .orElse(List.of());
            MenuItem item = new MenuItem(scope + "." + factory.id().name() + "("
                    + parts.stream().map(ResolvedType::simpleName).collect(Collectors.joining(", ")) + ")");
            item.setOnAction(e -> {
                EditResult result = context.edit(sample,
                        id -> new CanvasEdit.SetCall(id, scope, factory.id().name(), parts));
                status.getStyleClass().removeAll("dialog-status--error");
                if (result instanceof EditResult.Refused refused) {
                    status.setText("Not changed: " + refused.reason());
                    status.getStyleClass().add("dialog-status--error");
                } else {
                    status.setText("");
                }
            });
            change.getItems().add(item);
        }
        return Optional.of(new HBox(6, new Label("The sample's factory:"), change));
    }

    /** The parameters' part of {@code method}'s JVM descriptor, {@code (Ljava/lang/String;)}: an erasure's key is it. */
    private static String parameters(IMethodBinding method) {
        return Arrays.stream(method.getParameterTypes()).map(t -> t.getErasure().getKey())
                .collect(Collectors.joining("", "(", ")"));
    }
}
