/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PlayerLocationPacketTest {

    @Test
    void readsBothVariantAndLocationDiscriminators() throws Exception {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            BedrockTypes.VAR_LONG.write(buffer, 42L);
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0);
            BedrockTypes.VAR_INT.write(buffer, 0);
            BedrockTypes.POSITION_3F.write(buffer, new Position3f(-8.5F, 64F, 200.25F));

            final var location = OtherPlayerPackets.readPlayerLocation(
                new PacketWrapperImpl(ClientboundBedrockPackets.PLAYER_LOCATION, buffer, null));
            assertNotNull(location);
            assertEquals(42L, location.uniqueId());
            assertEquals(-8.5F, location.position().x());
            assertEquals(64F, location.position().y());
            assertEquals(200.25F, location.position().z());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void hidesWithoutReadingCoordinates() throws Exception {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            BedrockTypes.VAR_LONG.write(buffer, 42L);
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 1);
            BedrockTypes.VAR_INT.write(buffer, 1);

            final var location = OtherPlayerPackets.readPlayerLocation(
                new PacketWrapperImpl(ClientboundBedrockPackets.PLAYER_LOCATION, buffer, null));
            assertNotNull(location);
            assertNull(location.position());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

}
