/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.GlobalBlockPosition;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.enums.Dimension;

/**
 * The local player's last death location for recovery compasses. Java receives it in login and
 * respawn packets, and clients with this channel also receive changes between respawns.
 */
public record LastDeathLocation(GlobalBlockPosition position) {

    public static final String CHANNEL = "viabedrock:last_death_location_v1";
    public static final LastDeathLocation NONE = new LastDeathLocation(null);
    public static final Type<LastDeathLocation> TYPE = new Type<>(LastDeathLocation.class) {
        @Override
        public LastDeathLocation read(final ByteBuf buffer) {
            if (Types.VAR_INT.readPrimitive(buffer) != 1) {
                throw new IllegalArgumentException("Unsupported last death location payload version");
            }
            final LastDeathLocation location = new LastDeathLocation(Types.OPTIONAL_GLOBAL_POSITION.read(buffer));
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Unexpected last death location payload fields");
            }
            return location;
        }

        @Override
        public void write(final ByteBuf buffer, final LastDeathLocation value) {
            Types.VAR_INT.writePrimitive(buffer, 1);
            Types.OPTIONAL_GLOBAL_POSITION.write(buffer, value.position());
        }
    };

    /**
     * Reads PLAYER_LAST_DEATH_POS (BlockPos), PLAYER_LAST_DEATH_DIMENSION (Int) and PLAYER_HAS_DIED
     * (Byte). A player who has not died has no location, even when the position slots hold values.
     */
    public static LastDeathLocation fromActorData(final EntityData position, final EntityData dimension, final EntityData hasDied) {
        if (hasDied == null || !(hasDied.value() instanceof Number died) || died.byteValue() == 0
                || position == null || !(position.value() instanceof BlockPosition block)
                || dimension == null || !(dimension.value() instanceof Number dimensionId)) {
            return NONE;
        }
        final Dimension javaDimension = Dimension.getByValue(dimensionId.intValue());
        if (javaDimension == null) {
            return NONE;
        }
        return new LastDeathLocation(new GlobalBlockPosition(javaDimension.getKey(), block.x(), block.y(), block.z()));
    }

}
