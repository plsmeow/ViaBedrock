/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeActorEntityTest {

    @Test
    void integerQueriesRetainOnlyTypedValuesAndSnapshotSparseMetadata() {
        final Entity actor = new Entity(null, 1, 2, "minecraft:villager_v2", 3, UUID.randomUUID(), EntityTypes26_3.VILLAGER);
        assertEquals(Map.of("skin_id", 0F, "trade_tier", 0F, "max_trade_tier", 0F, "structural_integrity", 0F), tradeQueries(actor.nativeActorSnapshot().integerMetadata()));
        actor.entityData().put(ActorDataIds.SKIN_ID, new EntityData(104, EntityDataTypesBedrock.INT, 16777217));
        actor.entityData().put(ActorDataIds.TRADE_TIER, new EntityData(101, EntityDataTypesBedrock.INT, -1));
        final var captured = actor.nativeActorSnapshot();
        actor.retainEntityProperties(Map.of("fixture:unrelated", true));
        assertEquals(captured.integerMetadata(), actor.nativeActorSnapshot().integerMetadata());
        actor.entityData().put(ActorDataIds.SKIN_ID, new EntityData(104, EntityDataTypesBedrock.FLOAT, 2F));
        actor.entityData().put(ActorDataIds.TRADE_TIER, new EntityData(101, EntityDataTypesBedrock.LONG, 3L));
        assertEquals(Map.of("skin_id", 0F, "trade_tier", 0F, "max_trade_tier", 0F, "structural_integrity", 0F), tradeQueries(actor.nativeActorSnapshot().integerMetadata()));
        assertEquals(Map.of("skin_id", 16777216F, "trade_tier", -1F, "max_trade_tier", 0F, "structural_integrity", 0F), tradeQueries(captured.integerMetadata()));
        assertThrows(UnsupportedOperationException.class, () -> captured.integerMetadata().clear());
        actor.entityData().put(ActorDataIds.SKIN_ID, new EntityData(104, EntityDataTypesBedrock.BYTE, (byte) 2));
        assertFalse(actor.nativeActorSnapshot().integerMetadata().containsKey(ActorDataIds.SKIN_ID));
        actor.entityData().remove(ActorDataIds.SKIN_ID);
        assertFalse(actor.nativeActorSnapshot().integerMetadata().containsKey(ActorDataIds.SKIN_ID));
    }

    @Test
    void targetQueryMetadataRetainsOnlyTypedLongValuesAcrossSparseUpdates() {
        final Entity actor = new Entity(null, 1, 2, "minecraft:zombie", 3, UUID.randomUUID(), EntityTypes26_3.ZOMBIE);
        assertEquals(0L, actor.nativeActorSnapshot().targetId());
        for (long target : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
            actor.entityData().put(ActorDataIds.TARGET, new EntityData(6, EntityDataTypesBedrock.LONG, target));
            final var captured = actor.nativeActorSnapshot();
            actor.retainEntityProperties(Map.of("fixture:unrelated", target));
            assertEquals(target, actor.nativeActorSnapshot().targetId());
            actor.entityData().put(ActorDataIds.TARGET, new EntityData(6, EntityDataTypesBedrock.INT, 1));
            assertEquals(0L, actor.nativeActorSnapshot().targetId());
            assertEquals(target, captured.targetId());
        }
        actor.entityData().remove(ActorDataIds.TARGET);
        assertEquals(0L, actor.nativeActorSnapshot().targetId());
    }

    @Test
    void retainsPhysicalDimensionsSeparatelyFromScaleAndSparseActorInputs() {
        final Entity actor = new Entity(null, 1, 2, "minecraft:npc", 3, UUID.randomUUID(), EntityTypes26_3.INTERACTION);
        assertNull(actor.nativeActorBounds().width());
        assertNull(actor.nativeActorBounds().height());
        actor.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, .6F));
        actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, 2.1F));
        final var before = actor.nativeActorBounds();
        actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, 3F));
        actor.entityData().put(ActorDataIds.RESERVED_038, new EntityData(38, EntityDataTypesBedrock.FLOAT, 2F));
        final var after = actor.nativeActorBounds();
        assertEquals(.6F, after.width());
        assertEquals(2.1F, before.height());
        assertEquals(3F, after.height());
        assertEquals(actor.nativeActorSnapshot().lifetime(), after.lifetime());
        assertEquals(6F, NativeActorBoundsMessage.scaledDimension(after.height(), actor.nativeActorSnapshot().scale()));
        actor.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.INT, 1));
        assertNull(actor.nativeActorBounds().width());
        assertNotEquals(before.lifetime(), new Entity(null, 1, 2, "minecraft:npc", 3, actor.javaUuid(), EntityTypes26_3.INTERACTION).nativeActorBounds().lifetime());
    }

    @Test
    void negativeScaleCollapsesBoundsWithoutDiscardingMetadata() {
        final Entity actor = new Entity(null, 1, 2, "minecraft:boat", 3, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        actor.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, 1.4F));
        actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, .455F));
        for (float scale : new float[]{-.5F, -2F, -Float.MAX_VALUE, -0F}) {
            actor.entityData().put(ActorDataIds.RESERVED_038, new EntityData(38, EntityDataTypesBedrock.FLOAT, scale));
            final var snapshot = actor.nativeActorSnapshot();
            final var bounds = actor.nativeActorBounds();
            assertEquals(scale, snapshot.scale());
            assertEquals(1.4F, bounds.width());
            assertEquals(.455F, bounds.height());
            assertEquals(Optional.of(.005F), actor.boundingBoxDimensions().width());
            assertEquals(Optional.of(.005F), actor.boundingBoxDimensions().height());
            assertEquals(.005F, NativeActorBoundsMessage.scaledDimension(bounds.width(), snapshot.scale()));
            assertEquals(.005F, NativeActorBoundsMessage.scaledDimension(bounds.height(), snapshot.scale()));
        }
        actor.entityData().put(ActorDataIds.RESERVED_038, new EntityData(38, EntityDataTypesBedrock.FLOAT, 2F));
        assertEquals(Optional.of(2.8F), actor.boundingBoxDimensions().width());
        assertEquals(Optional.of(.91F), actor.boundingBoxDimensions().height());
    }

    @Test
    void snapshotsSparseRetainedInputsAndKeepsTheActorLifetimeStable() {
        final UUID uuid = UUID.randomUUID();
        final Entity actor = new Entity(null, 1, 2, "minecraft:pig", 3, uuid, EntityTypes26_3.PIG);
        actor.retainEntityProperties(Map.of("fixture:mode", "a", "fixture:enabled", true));
        actor.entityData().put(ActorDataIds.RESERVED_0, new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG,
                Long.MIN_VALUE | (1L << ActorFlags.CHARGING.getValue())));
        actor.entityData().put(ActorDataIds.VARIANT, new EntityData(ActorDataIds.VARIANT.getValue(), EntityDataTypesBedrock.INT, 17));
        actor.entityData().put(ActorDataIds.DATA_SPELL_CASTING_COLOR,
                new EntityData(ActorDataIds.DATA_SPELL_CASTING_COLOR.getValue(), EntityDataTypesBedrock.INT, 0x89123456));
        actor.entityData().put(ActorDataIds.NAME,
                new EntityData(ActorDataIds.NAME.getValue(), EntityDataTypesBedrock.STRING, "§aDinnerbone"));
        final var before = actor.nativeActorSnapshot();
        actor.retainEntityProperties(Map.of("fixture:mode", "b"));
        final var after = actor.nativeActorSnapshot();
        assertEquals(before.lifetime(), after.lifetime());
        assertEquals("a", before.properties().get("fixture:mode"));
        assertEquals("b", after.properties().get("fixture:mode"));
        assertEquals(true, after.properties().get("fixture:enabled"));
        assertEquals(17, after.variant());
        assertEquals(0x89123456, after.spellColor());
        assertTrue(after.flags().contains(ActorFlags.CHARGING));
        final Entity replacement = new Entity(null, 1, 2, "minecraft:pig", 3, uuid, EntityTypes26_3.PIG);
        assertNotEquals(before.lifetime(), replacement.nativeActorSnapshot().lifetime());
        actor.entityData().put(ActorDataIds.DATA_SPELL_CASTING_COLOR,
                new EntityData(ActorDataIds.DATA_SPELL_CASTING_COLOR.getValue(), EntityDataTypesBedrock.FLOAT, 42F));
        assertNull(actor.nativeActorSnapshot().spellColor());
        assertEquals(1F, after.scale());
        assertEquals("§aDinnerbone", after.name());
        actor.entityData().put(ActorDataIds.NAME,
                new EntityData(ActorDataIds.NAME.getValue(), EntityDataTypesBedrock.STRING, ""));
        assertEquals("", actor.nativeActorSnapshot().name());
        actor.entityData().put(ActorDataIds.NAME,
                new EntityData(ActorDataIds.NAME.getValue(), EntityDataTypesBedrock.INT, 17));
        assertEquals("", actor.nativeActorSnapshot().name());
    }

    @Test
    void snapshotsCarryOnlyTheShortLongAndFloatDataThatNativeQueriesRead() {
        final Entity wither = new Entity(null, 1, 2, "minecraft:wither", 3, UUID.randomUUID(), EntityTypes26_3.WITHER);
        wither.entityData().put(ActorDataIds.AERIAL_ATTACK, new EntityData(52, EntityDataTypesBedrock.SHORT, (short) 1));
        wither.entityData().put(ActorDataIds.OWNER, new EntityData(5, EntityDataTypesBedrock.LONG, -1L));
        wither.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, .6F));
        wither.entityData().put(ActorDataIds.SITTING_AMOUNT, new EntityData(89, EntityDataTypesBedrock.INT, 1));
        assertEquals(Map.of(ActorDataIds.AERIAL_ATTACK, (short) 1, ActorDataIds.OWNER, -1L),
                wither.nativeActorSnapshot().numericMetadata());
    }

    @Test
    void snapshotsCarryTheSeatRotationLockAndCameraRadiusThatTheNativeCameraReads() {
        final Entity rider = new Entity(null, 1, 2, "minecraft:zombie", 3, UUID.randomUUID(), EntityTypes26_3.ZOMBIE);
        rider.entityData().put(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION, new EntityData(57, EntityDataTypesBedrock.BYTE, (byte) 1));
        rider.entityData().put(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION_DEGREES, new EntityData(58, EntityDataTypesBedrock.FLOAT, 90F));
        rider.entityData().put(ActorDataIds.SEAT_ROTATION_OFFSET_DEGREES, new EntityData(60, EntityDataTypesBedrock.FLOAT, -30F));
        rider.entityData().put(ActorDataIds.SEAT_THIRD_PERSON_CAMERA_RADIUS, new EntityData(134, EntityDataTypesBedrock.FLOAT, 7.5F));
        // Native 0x146f2d2d0 reads the lock only as a BYTE, so another type is left out.
        rider.entityData().put(ActorDataIds.SEAT_CAMERA_RELAX_DISTANCE_SMOOTHING, new EntityData(135, EntityDataTypesBedrock.FLOAT, 2F));
        assertEquals(Map.of(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION, (byte) 1,
                        ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION_DEGREES, 90F, ActorDataIds.SEAT_ROTATION_OFFSET_DEGREES, -30F,
                        ActorDataIds.SEAT_THIRD_PERSON_CAMERA_RADIUS, 7.5F),
                rider.nativeActorSnapshot().numericMetadata());
        rider.entityData().put(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION, new EntityData(57, EntityDataTypesBedrock.INT, 1));
        assertFalse(rider.nativeActorSnapshot().numericMetadata().containsKey(ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION));
    }

    @Test
    void snapshotsCarryTheBoatRowTimesThatTheNativePaddlesRead() {
        final Entity boat = new Entity(null, 1, 2, "minecraft:boat", 3, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        boat.entityData().put(ActorDataIds.ROW_TIME_LEFT, new EntityData(13, EntityDataTypesBedrock.FLOAT, 1.25F));
        boat.entityData().put(ActorDataIds.ROW_TIME_RIGHT, new EntityData(14, EntityDataTypesBedrock.FLOAT, .5F));
        assertEquals(Map.of(ActorDataIds.ROW_TIME_LEFT, 1.25F, ActorDataIds.ROW_TIME_RIGHT, .5F),
                boat.nativeActorSnapshot().numericMetadata());
    }

    private static Map<String, Float> tradeQueries(final Map<ActorDataIds, Integer> metadata) {
        final var values = new HashMap<>(NativeActorIntegerQueries.values("minecraft:villager_v2", metadata));
        values.keySet().retainAll(Set.of("skin_id", "trade_tier", "max_trade_tier", "structural_integrity"));
        return values;
    }

}
