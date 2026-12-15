// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app.params;

import com.botmaker.core.plugin.PluginHost;
import com.botmaker.core.project.ProjectConfig;
import com.botmaker.core.project.params.BotEnums;
import com.botmaker.core.project.params.BotRecords;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueTypes;
import com.botmaker.studio.ui.fx.FxHeadlessTest;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A parameter of the bot's own enum, GoogleSignIn's {@code List<TwoStepWay> twoStepWays()} (2026-12-15): a ranked list
 * of its constants, ticked and ordered, where it was shown as Java nobody could edit.
 */
class BotEnumOrderTest extends FxHeadlessTest {

    private static final ValueTypes.BotClass WAY = new ValueTypes.BotClass("com.refbot.params.bot.TwoStepWay", List.of());

    @Override
    public void start(Stage stage) {
    }

    private record Built(ValueEditors.Editor editor, BotRecords records) {
    }

    private Built editorFor(Path root, java.lang.reflect.Type form, String written) throws IOException {
        ProjectConfig config = ProjectConfig.forProject("refbot", root);
        Files.createDirectories(config.mainPackageDir());
        BotEnums.add(config, null, "TwoStepWay", List.of("TAP_YES", "SMS_CODE", "BACKUP_CODE"));
        BotRecords records = BotRecords.scan(config, null, PluginHost.grammar());
        ValueEditors.Editor[] built = new ValueEditors.Editor[1];
        interact(() -> built[0] = ParamValueWidgets.editor(PluginHost.grammar(), form, SourceNode.parse(written),
                records, ValueEditors.Context.of(config)));
        return new Built(built[0], records);
    }

    private static List<HBox> rows(Node column) {
        return ((Pane) column).getChildren().stream().filter(HBox.class::isInstance).map(HBox.class::cast).toList();
    }

    private static CheckBox box(HBox row) {
        return assertInstanceOf(CheckBox.class, row.getChildren().getFirst());
    }

    @Test
    void aListOfTheBotsEnumIsEditable(@TempDir Path root) throws IOException {
        Built built = editorFor(root, ValueTypes.listOf(WAY), "List.of(TwoStepWay.SMS_CODE)");
        assertNull(ParamValueWidgets.whyNotEditable(ValueTypes.listOf(WAY), built.records()));
    }

    @Test
    void theHeldOnesComeFirstInTheirOrderThenTheRestUnticked(@TempDir Path root) throws IOException {
        Built built = editorFor(root, ValueTypes.listOf(WAY), "List.of(TwoStepWay.SMS_CODE, TwoStepWay.TAP_YES)");
        List<HBox> rows = rows(built.editor().node());

        assertEquals(List.of("SMS_CODE", "TAP_YES", "BACKUP_CODE"),
                rows.stream().map(row -> box(row).getTooltip().getText()).toList());
        assertEquals(List.of(true, true, false), rows.stream().map(row -> box(row).isSelected()).toList());
    }

    @Test
    void untouchedItRewritesNothingAndMovedItWritesTheNewRank(@TempDir Path root) throws IOException {
        String written = "List.of(TwoStepWay.SMS_CODE, TwoStepWay.TAP_YES)";
        Built built = editorFor(root, ValueTypes.listOf(WAY), written);
        assertEquals(written, built.editor().read().get().orElseThrow().source());

        // TAP_YES up: the second row's ↑.
        HBox second = rows(built.editor().node()).get(1);
        interact(() -> ((Button) second.getChildren().get(2)).fire());

        String read = built.editor().read().get().orElseThrow().source();
        assertTrue(read.indexOf("TAP_YES") >= 0 && read.indexOf("TAP_YES") < read.indexOf("SMS_CODE"), read);
        assertTrue(!read.contains("BACKUP_CODE"), read);
    }

    @Test
    void aTickAddsTheConstantAtItsRow(@TempDir Path root) throws IOException {
        Built built = editorFor(root, ValueTypes.listOf(WAY), "List.of(TwoStepWay.TAP_YES)");
        CheckBox backup = box(rows(built.editor().node()).get(2));
        interact(backup::fire);

        String read = built.editor().read().get().orElseThrow().source();
        assertTrue(read.indexOf("TAP_YES") < read.indexOf("BACKUP_CODE"), read);
    }

    @Test
    void oneConstantIsADropdown(@TempDir Path root) throws IOException {
        Built built = editorFor(root, WAY, "TwoStepWay.SMS_CODE");
        ComboBox<?> box = assertInstanceOf(ComboBox.class, built.editor().node());
        assertEquals(3, box.getItems().size());
        assertEquals("SMS_CODE", ((Enum<?>) box.getValue()).name());
    }
}
