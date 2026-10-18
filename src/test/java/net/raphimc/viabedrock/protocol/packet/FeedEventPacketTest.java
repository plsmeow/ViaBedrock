/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import java.util.HexFormat;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class FeedEventPacketTest {

    @Test
    void feedMatchesTheNativeClientBytes() throws Exception {
        // A native 1.26.60.5 client eating bread as runtime actor 1353 sent 1bc90a398080a81000;
        // BDS 1.26.66.1 rejects the event without the trailing fire-at-position byte.
        final var packet = new PacketWrapperImpl(ServerboundBedrockPackets.ENTITY_EVENT, null, null);
        ClientPlayerPackets.writeFeedEvent(packet, 1353, 17104896);
        final var buffer = Unpooled.buffer();
        try {
            packet.writeToBuffer(buffer);
            assertEquals(ServerboundBedrockPackets.ENTITY_EVENT.getId(), Types.VAR_INT.readPrimitive(buffer));
            final byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            assertEquals("c90a398080a81000", HexFormat.of().formatHex(bytes));
        } finally {
            buffer.release();
        }
    }

}
