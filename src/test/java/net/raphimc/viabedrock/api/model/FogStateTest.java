/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FogStateTest {

    @Test
    void retainsAtomicImmutableLayersAndIndependentDistanceUnits() {
        final var settings = new HashMap<String, FogState.Distance>();
        final var relative = new FogState.Distance(-0.25F, 0.75F, 0, true);
        settings.put("air", relative);
        final var layer = new FogState.Layer("test:relative", settings);
        settings.clear();
        assertEquals(-48, layer.distances().get("air").start(192));
        assertEquals(144, layer.distances().get("air").end(192));
        assertEquals(72, relative.end(96));
        assertEquals(16, new FogState.Distance(0, 16, 0, false).end(192));
        assertThrows(UnsupportedOperationException.class, () -> layer.distances().clear());
        final var layers = new ArrayList<>(List.of(layer));
        final var state = new FogState(layers, Map.of(), Map.of());
        layers.clear();
        assertEquals(List.of(layer), state.layers());
    }

    @Test
    void roundTripsAllFieldsAndRejectsTrailingAndInvalidCounts() {
        final var state = new FogState(List.of(new FogState.Layer("test:both", Map.of(
                "air", new FogState.Distance(-0.125F, 0.9375F, 0xABCDEF, true),
                "water", new FogState.Distance(2, 14.5F, 0x123456, false, new FogState.Transition(
                        new FogState.Distance(0, 0.01F, 0x14559B, false), 0.25F, 5, 0.6F, 30))))), Map.of(), Map.of());
        final var buffer = Unpooled.buffer();
        try {
            FogState.TYPE.write(buffer, state);
            assertEquals(state, FogState.TYPE.read(buffer.duplicate()));
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> FogState.TYPE.read(buffer.duplicate()));
            for (final int count : new int[]{-1, 17}) {
                buffer.clear();
                Types.VAR_INT.writePrimitive(buffer, FogState.VERSION);
                Types.VAR_INT.writePrimitive(buffer, count);
                assertThrows(IllegalArgumentException.class, () -> FogState.TYPE.read(buffer.duplicate()));
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsImmutableWorldSettingsAndRejectsAmbiguousBiomeAliases() {
        final var distance = new FogState.Distance(0, 32, 0xFF0000, false);
        final var biomes = new HashMap<String, FogState.Layer>();
        final var defaults = new HashMap<String, FogState.Distance>();
        biomes.put("the_end", new FogState.Layer("test:red", Map.of("air", distance)));
        defaults.put("water", new FogState.Distance(0, 8, 0, false));
        final var state = new FogState(List.of(), biomes, defaults);
        biomes.clear();
        defaults.clear();
        final var buffer = Unpooled.buffer();
        try {
            FogState.TYPE.write(buffer, state);
            final var decoded = FogState.TYPE.read(buffer);
            assertEquals(state, decoded);
            assertEquals(distance, decoded.biomes().get("minecraft:the_end").distances().get("air"));
            assertEquals(8, decoded.defaults().get("water").end(192));
            biomes.put("the_end", state.biomes().get("minecraft:the_end"));
            biomes.put("minecraft:the_end", state.biomes().get("minecraft:the_end"));
            assertThrows(IllegalArgumentException.class, () -> new FogState(List.of(), biomes, Map.of()));
            for (final int count : new int[]{-1, FogState.MAX_BIOMES + 1}) {
                buffer.clear();
                Types.VAR_INT.writePrimitive(buffer, FogState.VERSION);
                Types.VAR_INT.writePrimitive(buffer, 0);
                Types.VAR_INT.writePrimitive(buffer, count);
                assertThrows(IllegalArgumentException.class, () -> FogState.TYPE.read(buffer.duplicate()));
            }
            buffer.clear();
            Types.VAR_INT.writePrimitive(buffer, FogState.VERSION - 1);
            assertThrows(IllegalArgumentException.class, () -> FogState.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsNonFiniteReversedAndOutOfRangeSettings() {
        for (final float value : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(value, 16, 0, false));
            assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(0, value, 0, false));
        }
        assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(17, 16, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(-1, 16, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(-2, 1, 0, true));
        assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(0, 2, 0, true));
        assertThrows(IllegalArgumentException.class, () -> new FogState.Distance(0, 1, 0xFF000000, true));
    }

}
