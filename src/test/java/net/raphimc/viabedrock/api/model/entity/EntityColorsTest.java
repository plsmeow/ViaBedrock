/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EntityColorsTest {

    @Test
    void capturesTypedNativeColorBytesWithoutReusingIntegersOrStaleValues() {
        final var entity = new Entity(null, 1, 2, "minecraft:cat", 3, UUID.randomUUID(), EntityTypes26_3.CAT);
        assertEquals(new NativeActorMessage.Colors(0, 0), entity.nativeColors());
        for (final int primary : new int[]{0, 15, 128, 255}) {
            entity.entityData().put(ActorDataIds.COLOR_INDEX, new EntityData(3, EntityDataTypesBedrock.BYTE, (byte) primary));
            entity.entityData().put(ActorDataIds.COLOR_2_INDEX, new EntityData(82, EntityDataTypesBedrock.BYTE, (byte) (255 - primary)));
            final var captured = entity.nativeColors();
            assertEquals(new NativeActorMessage.Colors(primary, 255 - primary), captured);
            entity.entityData().put(ActorDataIds.COLOR_INDEX, new EntityData(3, EntityDataTypesBedrock.INT, 14));
            entity.entityData().remove(ActorDataIds.COLOR_2_INDEX);
            assertEquals(new NativeActorMessage.Colors(0, 0), entity.nativeColors());
            assertEquals(new NativeActorMessage.Colors(primary, 255 - primary), captured);
            assertFalse(entity.nativeIntegerMetadata().containsKey(ActorDataIds.COLOR_2_INDEX));
        }
    }

}
