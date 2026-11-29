/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LevelEventParticlesTest {

    @Test
    void jumpPreventedUsesTheSupportingBlockOnlyAtBlockBoundaries() {
        // Standing on a block puts the feet exactly on its top face.
        assertEquals(new BlockPosition(3, 63, -5), WorldEffectPackets.jumpPreventedBlock(new Position3f(3.7F, 64F, -4.2F)));
        // Inside a partial block, such as a slab, the native client keeps the floored block.
        assertEquals(new BlockPosition(3, 64, -5), WorldEffectPackets.jumpPreventedBlock(new Position3f(3.7F, 64.5F, -4.2F)));
    }

    @Test
    void pointCloudReadsIndexedPositionsAndDirectionsWithZeroDefaults() {
        final CompoundTag data = new CompoundTag();
        data.putInt("particalType", 41);
        data.putInt("size", 2);
        data.putFloat("p0x", 1F);
        data.putFloat("p0y", 2F);
        data.putFloat("p0z", 3F);
        data.putFloat("d0x", 0.1F);
        data.putFloat("d0y", 0.2F);
        data.putFloat("d0z", 0.3F);
        data.putFloat("p1x", -4F);
        data.putFloat("d1z", 0.5F);

        assertEquals(List.of(
                new WorldEffectPackets.PointCloudParticle(new Position3f(1F, 2F, 3F), new Position3f(0.1F, 0.2F, 0.3F)),
                new WorldEffectPackets.PointCloudParticle(new Position3f(-4F, 0F, 0F), new Position3f(0F, 0F, 0.5F))
        ), WorldEffectPackets.pointCloudParticles(data));
    }

}
