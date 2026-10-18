/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import java.util.Map;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeActorIntegerQueriesTest {

    @Test
    void preservesSignedFloatConversionDefaultsAndUnavailableLegacyMetadata() {
        assertTrue(NativeActorIntegerQueries.values("minecraft:cow", null).isEmpty());
        final var empty = NativeActorIntegerQueries.values("minecraft:cow", Map.of());
        assertEquals(0F, empty.get("skin_id"));
        assertEquals(0F, empty.get("trade_tier"));
        assertEquals(0F, empty.get("max_trade_tier"));
        assertEquals(0F, empty.get("structural_integrity"));
        for (final int value : new int[]{0, 1, -1, 4, 5, 16777217, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            final var values = NativeActorIntegerQueries.values("minecraft:cow", Map.of(ActorDataIds.SKIN_ID, value, ActorDataIds.TRADE_TIER, value,
                    ActorDataIds.MAX_TRADE_TIER, -value, ActorDataIds.STRUCTURAL_INTEGRITY, value));
            assertEquals((float) value, values.get("skin_id"));
            assertEquals((float) value, values.get("trade_tier"));
            assertEquals((float) -value, values.get("max_trade_tier"));
            assertEquals((float) value, values.get("structural_integrity"));
            assertThrows(UnsupportedOperationException.class, values::clear);
        }
    }

    @Test
    void readsTypedNativeDataOnlyForTheActorTypesThatOwnIt() {
        final Map<ActorDataIds, Integer> metadata = Map.of(ActorDataIds.INV, 120, ActorDataIds.VALUE, 17,
                ActorDataIds.FUSE_TIME, 40, ActorDataIds.DATA_LIFETIME_TICKS, -5, ActorDataIds.HEARTBEAT_INTERVAL_TICKS, 30);
        final var wither = NativeActorIntegerQueries.values("minecraft:wither", metadata);
        assertEquals(120F, wither.get("invulnerable_ticks"));
        assertEquals(0F, wither.get("texture_frame_index"));
        assertEquals(40F, wither.get("fuse_time"));
        assertEquals(0F, wither.get("life_span"), "negative lifetimes clamp to 0");
        assertEquals(1.5F, wither.get("heartbeat_interval"));
        final var orb = NativeActorIntegerQueries.values("minecraft:xp_orb", metadata);
        assertEquals(0F, orb.get("invulnerable_ticks"));
        assertEquals(3F, orb.get("texture_frame_index"));
    }

    @Test
    void picksExperienceOrbFramesAtTheNativeThresholds() {
        assertEquals(0F, NativeActorIntegerQueries.experienceFrame(2));
        assertEquals(1F, NativeActorIntegerQueries.experienceFrame(3));
        assertEquals(9F, NativeActorIntegerQueries.experienceFrame(2476));
        assertEquals(10F, NativeActorIntegerQueries.experienceFrame(2477));
    }

}
