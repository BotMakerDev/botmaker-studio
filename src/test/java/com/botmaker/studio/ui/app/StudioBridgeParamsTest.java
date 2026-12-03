// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.project.params.JavaParameter;
import com.botmaker.core.project.params.ParameterRow;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Which parameter the MCP's {@code params set_default} and {@code reset} mean by a name. */
class StudioBridgeParamsTest {

    private static JavaParameter parameter(String folder, String owner) {
        ParameterRow row = ParameterRow.named("account", "GoogleAccount").build();
        return new JavaParameter(Path.of("params", folder, "Google.java"), "Google", row, null, "", true, "", owner, "",
                true);
    }

    /** A caller holds its own Google.account beside each called bot's copy (2026-12-03): the name means its own. */
    @Test
    void theBotsOwnParameterWinsOverACalledBotsCopyOfTheSameName() {
        JavaParameter own = parameter("bot", "");
        List<JavaParameter> all = List.of(parameter("com_x/sign_out", "GoogleSignOut"), own,
                parameter("com_x/sign_in", "botmaker-google-sign-in"));
        assertSame(own, StudioBridge.parameterNamed(all, "Google.account"));
        assertSame(own, StudioBridge.parameterNamed(all, "account"));
    }

    @Test
    void twoCopiesAndNoOwnParameterStillNeedAClassName() {
        List<JavaParameter> all = List.of(parameter("com_x/sign_out", "GoogleSignOut"),
                parameter("com_x/sign_in", "botmaker-google-sign-in"));
        assertThrows(IllegalArgumentException.class, () -> StudioBridge.parameterNamed(all, "Google.account"));
    }
}
