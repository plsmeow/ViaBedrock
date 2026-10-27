/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class StartGameServerConfigurationTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void optionalPresenceLeavesTheFollowingTelemetryFieldsAligned(final boolean presence) {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            buffer.writeBoolean(true); // server configuration
            buffer.writeBoolean(false); // gathering
            buffer.writeBoolean(false); // store entry point
            buffer.writeBoolean(presence);
            if (presence) {
                BedrockTypes.STRING.write(buffer, "override");
            }
            final String[] telemetry = {"server", "scenario", "world", "owner"};
            for (final String field : telemetry) {
                BedrockTypes.STRING.write(buffer, field);
            }

            final var wrapper = new PacketWrapperImpl(ClientboundBedrockPackets.START_GAME, buffer, null);
            JoinPackets.readServerConfiguration(wrapper);
            for (final String field : telemetry) {
                assertEquals(field, wrapper.read(BedrockTypes.STRING));
            }
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

}
