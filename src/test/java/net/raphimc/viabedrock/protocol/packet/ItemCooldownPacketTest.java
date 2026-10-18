/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.ItemCooldown;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ItemCooldownPacketTest {

    @ParameterizedTest
    @ValueSource(ints = {55, 0, -1, 32768})
    void translatesSharedCategoriesAndClearsExpiredCooldowns(final int ticks) throws Exception {
        final String category = "Probe shared: Ω";
        final ByteBuf input = Unpooled.buffer();
        final ByteBuf output = Unpooled.buffer();
        try {
            BedrockTypes.STRING.write(input, category);
            BedrockTypes.VAR_INT.write(input, ticks);
            final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.PLAYER_START_ITEM_COOLDOWN, input, null);
            new TestProtocol().translate(packet);
            packet.writeToBuffer(output);

            assertEquals(ClientboundPackets26_3.COOLDOWN.getId(), Types.VAR_INT.read(output));
            assertEquals(new ItemCooldown(category, 2.75F).javaComponent().cooldownGroup(), Types.STRING.read(output));
            assertEquals(Math.max(0, ticks), Types.VAR_INT.read(output));
            assertEquals(0, input.readableBytes());
            assertEquals(0, output.readableBytes());
        } finally {
            input.release();
            output.release();
        }
    }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            InventoryPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }

    }

}
