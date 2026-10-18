/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CameraAimAssistControlsTest {

    @Test
    void interactionPairsMatchAllNativeCameraNamesAndByteSchemes() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var rows = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-control-policy.json"))).getAsJsonObject().getAsJsonArray("cases");
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            assertEquals(row.get("allowed").getAsBoolean(), CameraAimAssistControls.allowsInteraction(row.get("camera").getAsString(), row.get("scheme").getAsInt()), row.toString());
        }
        assertEquals(2048, rows.size());
        assertFalse(CameraAimAssistControls.allowsInteraction("minecraft:free", -1));
        assertFalse(CameraAimAssistControls.allowsInteraction("minecraft:free", 256));
        assertFalse(CameraAimAssistControls.allowsInteraction(null, 1));
    }

}
