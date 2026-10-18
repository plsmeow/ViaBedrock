/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData;
import net.raphimc.viabedrock.protocol.model.CameraPreset;
import net.raphimc.viabedrock.protocol.model.CameraPresetRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CameraAimAssistActivationTest {

    @Test
    void activationRequestsUseNativePresetLookupAndPerspectiveClearWithoutCommandFeedback() {
        final var activation = new CameraAimAssistActivation();
        final var definitions = definitions("minecraft:aim_assist_default", "probe:custom");
        final var aim = new CameraPreset.AimAssist(null, null, null, null);
        final var camera = camera(1, 4, CameraPresetRegistry.Base.FOLLOW_ORBIT, aim);
        assertEquals(new CameraAimAssistActivation.Request("probe:camera", 0, true), activation.update(1, camera, definitions, true));
        assertNull(activation.update(1, camera, definitions, true));
        final var moved = new CameraAimAssistView.Context(1, 100, 4, camera.base(), camera.preset());
        assertNull(activation.update(1, moved, definitions, true));
        assertEquals(new CameraAimAssistActivation.Request("", 1, false), activation.update(1, camera, definitions, false));
        assertNull(activation.update(1, camera, definitions, false));
        assertEquals(new CameraAimAssistActivation.Request("probe:camera", 0, true), activation.update(1, camera, definitions, true));
        assertEquals(new CameraAimAssistActivation.Request("", 1, true), activation.update(1, null, definitions, true));
        assertEquals(new CameraAimAssistActivation.Request("probe:camera", 0, true), activation.update(2, camera(2, 4, camera.base(), aim), definitions, true));
    }

    @Test
    void unknownReferencesPreserveActiveServerStateUntilAnotherActivationEvent() {
        final var activation = new CameraAimAssistActivation();
        final var unknown = camera(1, 4, CameraPresetRegistry.Base.FREE, new CameraPreset.AimAssist("probe:missing", null, null, null));
        assertNull(activation.update(1, unknown, definitions(), true));
        assertNull(activation.update(1, unknown, definitions("probe:missing"), true));
        assertEquals(new CameraAimAssistActivation.Request("", 1, false), activation.update(1, unknown, definitions(), false));
        assertEquals(new CameraAimAssistActivation.Request("probe:camera", 0, true), activation.update(1, unknown, definitions("probe:missing"), true));
        assertEquals(new CameraAimAssistActivation.Request("", 1, true), activation.update(1, camera(1, 5, CameraPresetRegistry.Base.FREE, null), definitions(), true));
    }

    @Test
    void cameraPerspectiveOverridesTheLocalOptionWhileFreeAndFollowHaveNoPerspectiveRestriction() {
        assertFalse(CameraAimAssistActivation.allowed(null, true));
        assertTrue(CameraAimAssistActivation.allowed(null, false));
        for (final var base : CameraPresetRegistry.Base.values()) {
            final var camera = camera(1, 1, base, null);
            assertEquals(base != CameraPresetRegistry.Base.FIRST_PERSON, CameraAimAssistActivation.allowed(camera, true));
            assertEquals(base != CameraPresetRegistry.Base.FIRST_PERSON, CameraAimAssistActivation.allowed(camera, false));
        }
    }

    @Test
    void nativeRequestUsesPacket321AndByteFieldsWithTheNativeNameLimit() {
        assertEquals(321, ServerboundBedrockPackets.CLIENT_CAMERA_AIM_ASSIST.getId());
        final var b = Unpooled.buffer();
        try {
            CameraAimAssistActivation.Request.TYPE.write(b, new CameraAimAssistActivation.Request("test", 0, true));
            assertArrayEquals(new byte[]{4, 't', 'e', 's', 't', 0, 1}, ByteBufUtil.getBytes(b));
            assertEquals(new CameraAimAssistActivation.Request("test", 0, true), CameraAimAssistActivation.Request.TYPE.read(b));
            b.clear();
            CameraAimAssistActivation.Request.TYPE.write(b, new CameraAimAssistActivation.Request("a".repeat(80), 1, false));
            assertEquals(67, b.readableBytes());
            assertEquals(new CameraAimAssistActivation.Request("a".repeat(64), 1, false), CameraAimAssistActivation.Request.TYPE.read(b));
            assertFalse(b.isReadable());
            b.clear();
            CameraAimAssistActivation.Control.TYPE.write(b, new CameraAimAssistActivation.Control(7, true));
            assertEquals(new CameraAimAssistActivation.Control(7, true), CameraAimAssistActivation.Control.TYPE.read(b));
            b.clear();
            CameraAimAssistActivation.Control.TYPE.write(b, new CameraAimAssistActivation.Control(8, false));
            b.writeByte(1);
            assertThrows(IllegalArgumentException.class, () -> CameraAimAssistActivation.Control.TYPE.read(b));
        } finally {
            b.release();
        }
    }

    @Test
    void payloadFactoryAndPerspectiveEligibilityMatchActualNativeBoundaries() throws Exception {
        final String source = System.getenv("STACKANVIL_NATIVE_CAMERA_AIM_ASSIST");
        assumeTrue(source != null);
        final var fixture = JsonParser.parseString(Files.readString(Path.of(source).resolve("native-activation-boundaries.json"))).getAsJsonObject();
        int perspectives = 0;
        for (final var element : fixture.getAsJsonArray("perspectives")) {
            final var row = element.getAsJsonObject();
            if (!row.get("validCamera").getAsBoolean()) {
                continue;
            }
            final Integer option = row.get("present").getAsBoolean() ? row.get("option").getAsInt() : null;
            assertEquals(row.get("allowed").getAsBoolean(), CameraAimAssistActivation.perspectiveAllowed(option));
            perspectives++;
        }
        assertEquals(10, perspectives);
        int requests = 0;
        for (final var element : fixture.getAsJsonArray("requests")) {
            final var row = element.getAsJsonObject();
            final var b = Unpooled.buffer();
            try {
                CameraAimAssistActivation.Request.TYPE.write(b, new CameraAimAssistActivation.Request(row.get("name").getAsString(), 0, row.get("allowed").getAsBoolean()));
                assertArrayEquals(HexFormat.of().parseHex(row.get("wireHex").getAsString()), ByteBufUtil.getBytes(b));
                requests++;
            } finally {
                b.release();
            }
        }
        assertEquals(18, requests);
    }

    private static CameraAimAssistData.Definitions definitions(final String... names) {
        return new CameraAimAssistData.Definitions(List.of(), java.util.Arrays.stream(names).map(name -> new CameraAimAssistData.Preset(name,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null)).toList(), 0);
    }

    private static CameraAimAssistView.Context camera(final long epoch, final long index, final CameraPresetRegistry.Base base, final CameraPreset.AimAssist aim) {
        final var preset = new CameraPreset("probe:camera", "", null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, aim, null, false, null);
        return new CameraAimAssistView.Context(epoch, 1, index, base, preset);
    }

}
