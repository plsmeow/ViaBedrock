/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientActorSoundsTest {

    // The native random range includes its upper bound; this picks the largest value.
    private static final IntUnaryOperator MAX_RANDOM = bound -> bound - 1;

    @Test
    void ambientSoundWaitsForTheIntervalPlusRandomRangeAfterTheFirstTick() {
        final Map<ActorDataIds, EntityData> data = ambientData(2F, 1F, "ambient.in.raid");
        final ClientActorSounds sounds = new ClientActorSounds();

        // 40 interval ticks plus up to 20 random ticks; the countdown starts on the second tick.
        assertEquals(List.of(61, 121), ambientTicks(sounds, data, 130, tick -> false));
    }

    @Test
    void immobileMobsPauseTheAmbientCountdown() {
        final Map<ActorDataIds, EntityData> data = ambientData(1F, 0F, "ambient");
        final ClientActorSounds sounds = new ClientActorSounds();

        assertEquals(List.of(31), ambientTicks(sounds, data, 40, tick -> tick > 5 && tick <= 15));
    }

    @Test
    void ambientIntervalsBelowOneSecondWaitTwentyTicks() {
        final Map<ActorDataIds, EntityData> data = ambientData(0F, 0F, "ambient");
        final ClientActorSounds sounds = new ClientActorSounds();

        assertEquals(List.of(21, 41), ambientTicks(sounds, data, 45, tick -> false));
    }

    @Test
    void heartbeatPlaysAtOnceThenAfterMoreThanTheIntervalHasPassed() {
        final Map<ActorDataIds, EntityData> data = new EnumMap<>(ActorDataIds.class);
        data.put(ActorDataIds.HEARTBEAT_INTERVAL_TICKS, new EntityData(ActorDataIds.HEARTBEAT_INTERVAL_TICKS.getValue(), EntityDataTypesBedrock.INT, 40));
        data.put(ActorDataIds.HEARTBEAT_SOUND_EVENT, new EntityData(ActorDataIds.HEARTBEAT_SOUND_EVENT.getValue(), EntityDataTypesBedrock.INT, 376));
        final ClientActorSounds sounds = new ClientActorSounds();

        final List<Integer> beats = new ArrayList<>();
        for (int tick = 1; tick <= 90; tick++) {
            if ("heartbeat".equals(sounds.tick(data, tick, tick == 1, false, MAX_RANDOM).heartbeat())) {
                beats.add(tick);
            }
        }
        assertEquals(List.of(1, 42, 83), beats);
    }

    @Test
    void actorsWithoutSoundDataPlayNothing() {
        final ClientActorSounds sounds = new ClientActorSounds();

        for (int tick = 1; tick <= 100; tick++) {
            assertEquals(new ClientActorSounds.Sounds(null, null), sounds.tick(new EnumMap<>(ActorDataIds.class), tick, tick == 1, false, MAX_RANDOM));
        }
    }

    private static List<Integer> ambientTicks(final ClientActorSounds sounds, final Map<ActorDataIds, EntityData> data, final int ticks,
                                              final IntPredicate immobile) {
        final List<Integer> played = new ArrayList<>();
        for (int tick = 1; tick <= ticks; tick++) {
            final ClientActorSounds.Sounds result = sounds.tick(data, tick, tick == 1, immobile.test(tick), MAX_RANDOM);
            if (result.ambient() != null) {
                assertEquals(data.get(ActorDataIds.AMBIENT_SOUND_EVENT_NAME).value(), result.ambient());
                played.add(tick);
            }
        }
        return played;
    }

    private static Map<ActorDataIds, EntityData> ambientData(final float interval, final float range, final String event) {
        final Map<ActorDataIds, EntityData> data = new EnumMap<>(ActorDataIds.class);
        data.put(ActorDataIds.AMBIENT_SOUND_INTERVAL, new EntityData(ActorDataIds.AMBIENT_SOUND_INTERVAL.getValue(), EntityDataTypesBedrock.FLOAT, interval));
        data.put(ActorDataIds.AMBIENT_SOUND_INTERVAL_RANGE, new EntityData(ActorDataIds.AMBIENT_SOUND_INTERVAL_RANGE.getValue(), EntityDataTypesBedrock.FLOAT, range));
        data.put(ActorDataIds.AMBIENT_SOUND_EVENT_NAME, new EntityData(ActorDataIds.AMBIENT_SOUND_EVENT_NAME.getValue(), EntityDataTypesBedrock.STRING, event));
        return data;
    }

}
