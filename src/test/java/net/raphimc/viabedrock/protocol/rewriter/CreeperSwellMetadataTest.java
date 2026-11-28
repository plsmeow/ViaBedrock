/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreeperSwellMetadataTest extends MobMetadataFixture {

    CreeperSwellMetadataTest() {
        super(EntityTypes26_3.CREEPER, List.of(EntityDataFields.SHARED_FLAGS, EntityDataFields.SILENT, EntityDataFields.NO_GRAVITY,
                EntityDataFields.LIVING_ENTITY_FLAGS, EntityDataFields.MOB_FLAGS, EntityDataFields.SWELL_DIR,
                EntityDataFields.IS_POWERED, EntityDataFields.IS_IGNITED));
    }

    @Test
    void swellsWhileIgnitedAndShrinksAfterBedrockClearsTheFlag() {
        final Entity creeper = this.actor("minecraft:creeper");

        final List<EntityData> ignited = this.update(creeper, flags(ActorFlags.IGNITED));
        assertEquals(1, this.value(ignited, EntityDataFields.SWELL_DIR));
        // Java's ignition latch would keep the creeper swelling after the native fuse goes out.
        assertEquals(false, this.value(ignited, EntityDataFields.IS_IGNITED));

        final List<EntityData> calmed = this.update(creeper, flags());
        assertEquals(-1, this.value(calmed, EntityDataFields.SWELL_DIR));
        assertEquals(false, this.value(calmed, EntityDataFields.IS_IGNITED));
    }

}
