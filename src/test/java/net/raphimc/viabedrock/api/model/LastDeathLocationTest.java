/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.GlobalBlockPosition;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LastDeathLocationTest {

    private static final EntityData POSITION = new EntityData(ActorDataIds.PLAYER_LAST_DEATH_POS.getValue(),
            EntityDataTypesBedrock.BLOCK_POSITION, new BlockPosition(-20, 64, 33));
    private static final EntityData NETHER = new EntityData(ActorDataIds.PLAYER_LAST_DEATH_DIMENSION.getValue(),
            EntityDataTypesBedrock.INT, 1);

    @Test
    void deathDataPointsTheRecoveryCompassAtTheDeathDimension() {
        assertEquals(new GlobalBlockPosition("minecraft:the_nether", -20, 64, 33),
                LastDeathLocation.fromActorData(POSITION, NETHER, hasDied(1)).position());
    }

    @Test
    void playerWhoHasNotDiedHasNoLocation() {
        assertNull(LastDeathLocation.fromActorData(POSITION, NETHER, hasDied(0)).position());
        assertNull(LastDeathLocation.fromActorData(POSITION, NETHER, null).position());
        assertNull(LastDeathLocation.fromActorData(null, NETHER, hasDied(1)).position());
    }

    @Test
    void unknownDimensionHasNoLocation() {
        final EntityData unknown = new EntityData(ActorDataIds.PLAYER_LAST_DEATH_DIMENSION.getValue(), EntityDataTypesBedrock.INT, 7);
        assertNull(LastDeathLocation.fromActorData(POSITION, unknown, hasDied(1)).position());
    }

    @Test
    void payloadRoundTripsPresentAndClearedLocations() {
        final LastDeathLocation present = new LastDeathLocation(new GlobalBlockPosition("minecraft:overworld", 1, -2, 3));
        for (LastDeathLocation location : new LastDeathLocation[]{LastDeathLocation.NONE, present}) {
            final ByteBuf buffer = Unpooled.buffer();
            LastDeathLocation.TYPE.write(buffer, location);
            assertEquals(location, LastDeathLocation.TYPE.read(buffer));
        }
    }

    private static EntityData hasDied(final int value) {
        return new EntityData(ActorDataIds.PLAYER_HAS_DIED.getValue(), EntityDataTypesBedrock.BYTE, (byte) value);
    }

}
