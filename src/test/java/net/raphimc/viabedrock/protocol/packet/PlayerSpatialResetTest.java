/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.ActorSpatialCommand;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.NativeActorStates;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerSpatialResetTest {

    @Test
    void remoteResetModesRetireOnlyTheirNativeBranchAndKeepHistoricalTargets() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            for (boolean riding : new boolean[]{false, true}) {
                for (boolean vehiclePresent : new boolean[]{false, true}) {
                    final var user = mock(UserConnection.class);
                    final var info = mock(ProtocolInfo.class);
                    final var tracker = spy(new EntityTracker(user));
                    final var channels = new ChannelStorage();
                    when(user.get(any())).thenAnswer(call -> mock((Class<?>) call.getArgument(0)));
                    when(user.getProtocolInfo()).thenReturn(info);
                    when(info.getServerState()).thenReturn(State.PLAY);
                    when(user.get(EntityTracker.class)).thenReturn(tracker);
                    when(user.get(ChannelStorage.class)).thenReturn(channels);
                    when(tracker.nativeActorsJoined()).thenReturn(false);
                    channels.addChannels(Set.of(NativeActorMessage.CURRENT_CHANNEL, ActorSpatialCommand.CHANNEL));
                    final var player = new PlayerEntity(user, 101, 7, UUID.randomUUID(), new PlayerAbilities(21, (byte) 0, (byte) 0));
                    tracker.addEntity(player, false);
                    when(tracker.getEntityByUid(player.uniqueId())).thenReturn(player);
                    final var vehicle = new Entity(user, 22, 102, "minecraft:boat", 8, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
                    if (vehiclePresent) {
                        tracker.addEntity(vehicle, false);
                    }
                    final var first = new Position3f(10.25F, 20.5F, 30.75F);
                    final var next = new Position3f(-11.5F, 25F, 42F);
                    player.setPosition(first);
                    player.retainSpatialUpdate(first, Position3f.ZERO, (short) 8, 3);
                    final var registry = new NativeActorStates();
                    try (var packets = mockStatic(PacketWrapper.class);
                         var helpers = mockStatic(PacketFactory.class)) {
                        packets.when(() -> PacketWrapper.create(any(PacketType.class), eq(user))).thenAnswer(call -> {
                            final var packet = spy(new PacketWrapperImpl(call.getArgument(0), null, user));
                            doAnswer(_ -> {
                                final var bytes = Unpooled.buffer();
                                try {
                                    packet.writeToBuffer(bytes);
                                    assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(bytes));
                                    final String channel = Types.STRING.read(bytes);
                                    if (channel.equals(ActorSpatialCommand.CHANNEL)) {
                                        registry.apply(ActorSpatialCommand.TYPE.read(bytes), null);
                                    } else {
                                        registry.apply(NativeActorMessage.CURRENT_TYPE.read(bytes), null);
                                    }
                                    assertFalse(bytes.isReadable());
                                } finally {
                                    bytes.release();
                                }
                                return null;
                            }).when(packet).send(eq(BedrockProtocol.class), eq(true));
                            return packet;
                        });
                        when(tracker.nativeActorsJoined()).thenReturn(true);
                        player.sendNativeActorSnapshot();
                        player.admitSpatialUpdate(first, (short) 8, 3);
                        final var source = registry.movement(player.javaUuid());
                        final var historical = source.interpolation();
                        assertTrue(historical.active());
                        final long revision = source.command().revision();
                        final var input = Unpooled.buffer();
                        try {
                            BedrockTypes.UNSIGNED_VAR_LONG.write(input, player.runtimeId());
                            BedrockTypes.POSITION_3F.write(input, next);
                            BedrockTypes.POSITION_3F.write(input, new Position3f(12, 24, 48));
                            input.writeByte(mode).writeBoolean(true);
                            BedrockTypes.UNSIGNED_VAR_LONG.write(input, riding ? vehicle.runtimeId() : 0L);
                            input.writeBoolean(false);
                            BedrockTypes.UNSIGNED_VAR_LONG.write(input, 200L);
                            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.MOVE_PLAYER, input, user);
                            new TestProtocol().translate(packet);
                            assertFalse(input.isReadable());
                        } finally {
                            input.release();
                        }
                        final boolean reset = (mode == 1 || mode == 2) && !(riding && vehiclePresent);
                        assertEquals(!reset, source.interpolation().active());
                        assertEquals(revision + (reset ? 1 : 0), source.command().revision());
                        assertEquals(reset ? ActorSpatialCommand.Action.CLEAR_INTERPOLATION : ActorSpatialCommand.Action.MOVE, source.command().action());
                        assertEquals(first, source.position(historical));
                        assertEquals(first, player.lastReceivedPosition());
                        assertEquals((short) 8, player.lastReceivedMovementFlags());
                        assertEquals(3, player.lastReceivedInterpolationTicks());
                        if (reset) {
                            assertFalse(source.interpolation().mustComplete());
                            assertNull(source.position(source.interpolation()));
                            player.admitSpatialUpdate(next, (short) 0, 3);
                            assertTrue(source.interpolation().active());
                            assertEquals(next, source.position(source.interpolation()));
                        }
                    }
                }
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            OtherPlayerPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
