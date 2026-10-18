/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.HudElement;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.HudVisibility;
import net.raphimc.viabedrock.protocol.model.HudVisibilityUpdate;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class HudVisibilityStateTest {

    @Test
    void targetWirePreservesAllElementsAndIndependentResets() {
        final var buffer = Unpooled.wrappedBuffer(new byte[]{13, 2, 8, 10, 0, 4, 6, 12, 14, 16, 18, 20, 22, 24, 2});
        try {
            final var update = HudVisibilityUpdate.TYPE.read(buffer);
            assertEquals(HudVisibility.Reset.getValue(), update.visibility());
            assertEquals(Set.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), Set.copyOf(update.elements()));
            assertFalse(buffer.isReadable());
            final int[] elements = update.elements().stream().mapToInt(Integer::intValue).toArray();
            final var hidden = HudVisibilityState.DEFAULT.update(elements, HudVisibility.Hide);
            for (final HudElement element : HudElement.values()) {
                assertTrue(hidden.hides(element));
            }
            final var resetHealth = hidden.update(new int[]{6, 6}, HudVisibility.Reset);
            assertFalse(resetHealth.hides(HudElement.Health));
            assertTrue(resetHealth.hides(HudElement.Armor));
            assertTrue(hidden.hides(HudElement.Health));
            assertEquals(HudVisibilityState.DEFAULT, resetHealth.update(elements, HudVisibility.Reset));
        } finally {
            buffer.release();
        }
    }

    @Test
    void snapshotsRetainUnknownElementsAndDoNotShareMutableState() {
        final var mutable = new HashSet<>(Set.of(4, 512));
        final var state = new HudVisibilityState(mutable);
        mutable.clear();
        final var buffer = Unpooled.buffer();
        try {
            HudVisibilityState.TYPE.write(buffer, state);
            assertEquals(state, HudVisibilityState.TYPE.read(buffer));
            assertTrue(state.hides(HudElement.Crosshair));
            assertEquals(Set.of(512), state.update(new int[]{4}, HudVisibility.Reset).hiddenElements());
            assertEquals(state, state.update(new int[0], HudVisibility.Reset));
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsTruncatedAndUnboundedWireArrays() {
        final var full = new HudVisibilityState(IntStream.range(0, 4096).boxed().collect(Collectors.toSet()));
        assertThrows(IllegalArgumentException.class, () -> full.update(new int[]{4096}, HudVisibility.Hide));
        assertEquals(4096, full.hiddenElements().size());
        assertEquals(full, full.update(new int[]{0}, HudVisibility.Hide));
        assertThrows(IllegalArgumentException.class, () -> new HudVisibilityUpdate(IntStream.range(0, 4097).boxed().toList(), 0));
        final var buffer = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(buffer, 2);
            BedrockTypes.VAR_INT.writePrimitive(buffer, 4);
            assertThrows(IndexOutOfBoundsException.class, () -> HudVisibilityUpdate.TYPE.read(buffer));
            buffer.clear();
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(buffer, 4097);
            assertThrows(IllegalArgumentException.class, () -> HudVisibilityUpdate.TYPE.read(buffer));
            buffer.clear();
            Types.VAR_INT.writePrimitive(buffer, 2);
            assertThrows(IllegalArgumentException.class, () -> HudVisibilityState.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
