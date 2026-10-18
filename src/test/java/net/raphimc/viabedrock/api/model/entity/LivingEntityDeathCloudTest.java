/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivingEntityDeathCloudTest {

    @Test
    void deathCloudIsDueOnceWhenTheTwentyTickDeathAnimationEnds() {
        final var entity = new LivingEntity(null, 1, 2, "minecraft:pig", 3, null, EntityTypes26_3.PIG);
        assertFalse(entity.tickDeathCloud());
        entity.startDeath();
        for (int tick = 1; tick < LivingEntity.DEATH_CLOUD_TICKS; tick++) {
            assertFalse(entity.tickDeathCloud(), "tick " + tick);
        }
        assertTrue(entity.tickDeathCloud());
        assertFalse(entity.tickDeathCloud());
    }

    @Test
    void respawningBeforeTheAnimationEndsCancelsTheCloud() {
        final var entity = new LivingEntity(null, 1, 2, "minecraft:player", 3, null, EntityTypes26_3.PLAYER);
        entity.startDeath();
        entity.tickDeathCloud();
        entity.setHealth(20F);
        for (int tick = 0; tick < LivingEntity.DEATH_CLOUD_TICKS * 2; tick++) {
            assertFalse(entity.tickDeathCloud());
        }
    }

}
