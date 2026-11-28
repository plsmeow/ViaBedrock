/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MobTargetPoseMetadataTest extends MobMetadataFixture {

    MobTargetPoseMetadataTest() {
        super(EntityTypes26_3.SKELETON, List.of(EntityDataFields.SHARED_FLAGS, EntityDataFields.SILENT, EntityDataFields.NO_GRAVITY,
                EntityDataFields.LIVING_ENTITY_FLAGS, EntityDataFields.MOB_FLAGS));
    }

    @Test
    void raisesTheBowWhileTheSkeletonHasTargetsAndKeepsNoAi() {
        final Entity skeleton = this.actor("minecraft:skeleton");
        assertEquals((byte) 0x01, this.value(this.update(skeleton, flags(ActorFlags.NOAI)), EntityDataFields.MOB_FLAGS));
        assertEquals((byte) 0x05, this.value(this.update(skeleton, target(42L)), EntityDataFields.MOB_FLAGS));
        // A later flag update must not drop the pose that TARGET established.
        assertEquals((byte) 0x04, this.value(this.update(skeleton, flags()), EntityDataFields.MOB_FLAGS));
        assertEquals((byte) 0x00, this.value(this.update(skeleton, target(0L)), EntityDataFields.MOB_FLAGS));
    }

    @Test
    void limitsThePoseToMobsWhoseNativeControllerReadsTheTarget() {
        assertTrue(EntityMetadataRewriter.showsTargetPose(this.actor("minecraft:stray", EntityTypes26_3.STRAY)));
        assertTrue(EntityMetadataRewriter.showsTargetPose(this.actor("minecraft:husk", EntityTypes26_3.HUSK)));
        assertTrue(EntityMetadataRewriter.showsTargetPose(this.actor("minecraft:zombie_pigman", EntityTypes26_3.ZOMBIFIED_PIGLIN)));
        assertFalse(EntityMetadataRewriter.showsTargetPose(this.actor("minecraft:drowned", EntityTypes26_3.DROWNED)));
        assertFalse(EntityMetadataRewriter.showsTargetPose(this.actor("minecraft:creeper", EntityTypes26_3.CREEPER)));
    }

    private static EntityData target(final long id) {
        return new EntityData(ActorDataIds.TARGET.getValue(), EntityDataTypesBedrock.LONG, id);
    }

}
