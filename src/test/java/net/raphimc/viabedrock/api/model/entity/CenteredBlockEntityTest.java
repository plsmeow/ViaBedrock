/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class CenteredBlockEntityTest {

    @Test
    void fallingBlocksAndPrimedTntStandOnTheBlockBelowThem() {
        final EntityTracker tracker = new EntityTracker(mock(UserConnection.class));
        // BDS 1.26.66.1 sends TNT summoned at feet y -60 at y -59.51, and Hive's hiding disguise at block y 65 at 65.5.
        final Entity tnt = tracker.addEntity(1, 1, "minecraft:tnt", EntityTypes26_3.TNT);
        tnt.setPosition(new Position3f(-2.5F, -59.51F, .5F));
        assertEquals(-60F, tnt.javaPosition().y(), 1E-4F);
        final Entity disguise = tracker.addEntity(2, 2, "minecraft:falling_block", EntityTypes26_3.FALLING_BLOCK);
        disguise.setPosition(new Position3f(44.5F, 65.5F, -41.5F));
        assertEquals(65.01F, disguise.javaPosition().y(), 1E-4F);

        disguise.setJavaPosition(new Position3f(44.5F, 70F, -41.5F));
        assertEquals(new Position3f(44.5F, 70.49F, -41.5F), disguise.position());
    }

    @Test
    void otherActorsKeepTheirBedrockPosition() {
        final EntityTracker tracker = new EntityTracker(mock(UserConnection.class));
        final Entity cow = tracker.addEntity(3, 3, "minecraft:cow", EntityTypes26_3.COW);
        cow.setPosition(new Position3f(6.49F, -60F, 34.49F));
        assertEquals(new Position3f(6.49F, -60F, 34.49F), cow.javaPosition());
    }

}
