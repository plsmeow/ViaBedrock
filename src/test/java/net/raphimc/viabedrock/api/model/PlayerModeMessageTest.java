/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerModeMessageTest {

    @Test
    void ownsEveryLayerAndPreservesFloatBitsAcrossTheWire() {
        final var layers = new ArrayList<PlayerModeMessage.Layer>();
        for (int i = 0; i < 6; i++) {
            layers.add(new PlayerModeMessage.Layer(i, 0xFFFFF, 1 << i, 0x80000000, 0x7FC00001 + i, 1));
        }
        final var state = new PlayerModeMessage.State(5, 6, 0, layers);
        final var message = new PlayerModeMessage(10, UUID.randomUUID(), UUID.randomUUID(), 17, state, true,
                new PlayerModeTiming(-1, 105, 25, 100, -1, -1));
        layers.clear();
        assertEquals(6, state.layers().size());
        final var decodedAbilities = state.abilities();
        decodedAbilities.abilityLayers().clear();
        assertEquals(6, state.abilities().abilityLayers().size());
        final var buffer = Unpooled.buffer();
        try {
            PlayerModeMessage.TYPE.write(buffer, message);
            assertTrue(buffer.readableBytes() <= PlayerModeMessage.MAX_PAYLOAD_BYTES);
            final int length = buffer.readableBytes();
            assertEquals(message, PlayerModeMessage.TYPE.read(buffer));
            for (int i = 0; i < length; i++) {
                final var truncated = buffer.slice(0, i);
                assertThrows(RuntimeException.class, () -> PlayerModeMessage.TYPE.read(truncated));
            }
            buffer.readerIndex(0).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> PlayerModeMessage.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new PlayerModeMessage.State(0, 0, 80, List.of(state.layers().getFirst(), state.layers().getFirst())));
        assertThrows(IllegalArgumentException.class, () -> new PlayerModeMessage.Layer(6, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new PlayerModeMessage.Layer(0, 0, 1, 0, 0, 0));
    }

    @Test
    void snapshotsRetainDeclarationsWithoutSharingMutableAbilitySets() {
        final var abilities = new PlayerAbilities(10, (byte) 0, (byte) 0);
        final var state = PlayerModeMessage.State.capture(5, 1, 0, abilities);
        abilities.abilityLayers().values().forEach(layer -> layer.setAbility(AbilitiesIndex.Flying, true));
        assertFalse(state.abilities().getBooleanValue(AbilitiesIndex.Flying));
        assertEquals(1, state.eventMode());
        assertEquals(80, PlayerModeMessage.State.portalDuration(0, 0));
        assertEquals(0, PlayerModeMessage.State.portalDuration(6, 0));
        assertEquals(80, PlayerModeMessage.State.portalDuration(6, 80));
    }

    @Test
    void distinguishesExactFollowingBindingsMissingInputsAndExpiredHistory() {
        assertEquals(new MovementCorrectionTiming.Placement(24, true, false), new PlayerModeTiming(102, 105, 25, 100, 22, 24).locate(20, 25));
        assertEquals(new MovementCorrectionTiming.Placement(25, false, false), new PlayerModeTiming(102, 105, 25, 100, -1, 24).locate(20, 25));
        assertEquals(new MovementCorrectionTiming.Placement(26, true, true), new PlayerModeTiming(102, 105, 25, 100, 22, -1).locate(20, 25));
        assertEquals(new MovementCorrectionTiming.Placement(26, true, true), new PlayerModeTiming(105, 105, 25, 100, 25, -1).locate(20, 25));
        assertEquals(new MovementCorrectionTiming.Placement(25, false, false), new PlayerModeTiming(-1, 105, 25, 100, -1, -1).locate(20, 25));
        assertNull(new PlayerModeTiming(102, 105, 25, 100, 22, 24).locate(24, 25));
        assertEquals(new MovementCorrectionTiming.Placement(27, true, false), new PlayerModeTiming(106, 105, 25, 100, -1, -1).locate(20, 28));
        assertThrows(IllegalArgumentException.class, () -> new PlayerModeTiming(99, 105, 25, 100, -1, -1));
        assertThrows(IllegalArgumentException.class, () -> new PlayerModeTiming(0, 105, 25, 100, -1, -1));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_MODE_PLACEMENT", matches = ".+")
    void matchesOriginalModeEventPlacementWithSparseInputBindings() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_MODE_PLACEMENT")))).getAsJsonObject();
        int compared = 0;
        for (var entry : reference.getAsJsonArray("cases")) {
            final var row = entry.getAsJsonObject();
            final int count = row.get("count").getAsInt();
            final int current = row.get("currentOffset").getAsInt();
            final int present = row.get("present").getAsInt();
            final long start = Long.parseUnsignedLong(row.get("start").getAsString());
            final long tick = Long.parseUnsignedLong(row.get("tick").getAsString());
            if (!row.get("hasHistory").getAsBoolean() || !row.get("accepted").getAsBoolean() || !row.get("local").getAsBoolean()
                    || current != count - 1 || (present & 1 << current) == 0 || tick == 0 || Long.compareUnsigned(tick, start) < 0) {
                continue;
            }
            final long offset = tick - start;
            final long source = Long.compareUnsigned(offset, count) < 0 && (present & 1 << (int) offset) != 0 ? offset : -1;
            final long next = source >= 0 && source + 1 < count && (present & 1 << (int) (source + 1)) != 0 ? source + 1 : -1;
            final var placement = new PlayerModeTiming(tick, start + current, current, start, source, next).locate(0, current);
            assertNotNull(placement);
            assertEquals(row.get("pending").getAsInt() != 0, placement.pending());
            if (!placement.pending()) {
                assertEquals(row.getAsJsonArray("cachedOffsets").get(0).getAsLong(), placement.frame());
            }
            assertEquals(!row.getAsJsonArray("dirty").isEmpty(), placement.dirty() && !placement.pending());
            compared++;
        }
        assertTrue(compared >= 100);
    }

}
