/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PassengerOfBlockArguments_EmoteType;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.model.PassengerOfBlocks;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;

final class PassengerOfBlockPacketsTest {

    private static final long UNIQUE_ID = -7;
    private static final PassengerOfBlocks SEAT = new PassengerOfBlocks(new BlockPosition(10, 64, -3),
            new Position3f(0.5F, 0.25F, 0.5F), 270F, 45F, PassengerOfBlockArguments_EmoteType.Riding);

    @Test
    void seatedActorMovesToTheBlockCornerPlusOffsetAndFacesTheSeat() throws Exception {
        final var context = new Context();
        final Entity actor = new Entity(context.user, UNIQUE_ID, 3, "minecraft:pig", 41, UUID.randomUUID(), EntityTypes26_3.PIG);
        actor.setPosition(new Position3f(1, 2, 3));
        actor.setRotation(new Position3f(-20F, 10F, 30F));
        when(context.tracker.getEntityByUid(UNIQUE_ID)).thenReturn(actor);

        try (var packets = mockStatic(PacketFactory.class)) {
            final ByteBuf output = context.translate(SEAT);
            try {
                assertEquals(ClientboundPackets26_3.ENTITY_POSITION_SYNC.getId(), Types.VAR_INT.read(output));
                assertEquals(41, Types.VAR_INT.read(output));
                assertEquals(1, Types.VAR_INT.read(output));
                assertEquals(1, Types.VAR_INT.read(output));
                assertEquals(10.5D, Types.DOUBLE.read(output));
                assertEquals(64.25D, Types.DOUBLE.read(output));
                assertEquals(-2.5D, Types.DOUBLE.read(output));
                assertEquals(3, Types.VAR_INT.read(output));
                assertEquals(270F, Types.FLOAT.read(output));
                assertEquals(-20F, Types.FLOAT.read(output));
            } finally {
                output.release();
            }
            assertEquals(new Position3f(-20F, 270F, 270F), actor.rotation());
            packets.verify(() -> PacketFactory.sendJavaRotateHead(context.user, actor));
            packets.verify(() -> PacketFactory.sendJavaEntityMotion(context.user, actor, Position3f.ZERO));
        }
    }

    @Test
    void leavingTheSeatKeepsTheActorInPlace() throws Exception {
        final var context = new Context();
        final Entity actor = new Entity(context.user, UNIQUE_ID, 3, "minecraft:pig", 41, UUID.randomUUID(), EntityTypes26_3.PIG);
        actor.setPosition(new Position3f(10.5F, 64.25F, -2.5F));
        when(context.tracker.getEntityByUid(UNIQUE_ID)).thenReturn(actor);

        assertNull(context.translate(null));
        assertEquals(new Position3f(10.5F, 64.25F, -2.5F), actor.position());
    }

    @Test
    void seatedLocalPlayerIsTeleportedWithAbsoluteRotationAndNoVelocity() throws Exception {
        final var context = new Context();
        final var player = mock(ClientPlayerEntity.class, CALLS_REAL_METHODS);
        doReturn(new Position3f(15F, 25F, 35F)).when(player).rotation();
        doNothing().when(player).setPosition(any());
        doNothing().when(player).setRotation(any());
        doNothing().when(player).writePlayerPositionPacketToClient(any(), any(), anyBoolean());
        when(context.tracker.getEntityByUid(UNIQUE_ID)).thenReturn(player);
        when(context.tracker.getClientPlayer()).thenReturn(player);

        final ByteBuf output = context.translate(SEAT);
        try {
            assertEquals(ClientboundPackets26_3.PLAYER_POSITION.getId(), Types.VAR_INT.read(output));
        } finally {
            output.release();
        }
        verify(player).setPosition(new Position3f(10.5F, 64.25F, -2.5F));
        verify(player).setRotation(new Position3f(15F, 270F, 270F));
        verify(player).writePlayerPositionPacketToClient(any(), same(Relative.NONE), eq(true));
    }

    private static final class Context {
        private final UserConnection user = mock(UserConnection.class);
        private final EntityTracker tracker = mock(EntityTracker.class);
        private final TestProtocol protocol = new TestProtocol();

        private Context() {
            when(this.user.get(EntityTracker.class)).thenReturn(this.tracker);
        }

        /** Returns the Java packet bytes, or null when the packet is cancelled. */
        private ByteBuf translate(final PassengerOfBlocks seat) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            final ByteBuf output = Unpooled.buffer();
            try {
                BedrockTypes.VAR_LONG.write(input, UNIQUE_ID);
                BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS.write(input, seat);
                final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.SET_PASSENGER_OF_BLOCK, input, this.user);
                this.protocol.translate(packet);
                assertEquals(0, input.readableBytes());
                if (packet.isCancelled()) {
                    return null;
                }
                packet.writeToBuffer(output);
                return Unpooled.wrappedBuffer(ByteBufUtil.getBytes(output));
            } finally {
                input.release();
                output.release();
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            PassengerOfBlockPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
