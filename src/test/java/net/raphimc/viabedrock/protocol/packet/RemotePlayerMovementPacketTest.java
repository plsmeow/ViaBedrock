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
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.RemotePlayerMovement;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RemotePlayerMovementPacketTest {

    @Test
    void registeredMovementHandlersDeliverModesAndExactJavaTargets() throws Exception {
        final var fixture = new Fixture();
        try (var packets = mockStatic(PacketWrapper.class);
             var helpers = mockStatic(PacketFactory.class)) {
            fixture.capture(packets);
            for (int mode = 0; mode <= 3; mode++) {
                fixture.receipts.clear();
                final var input = Unpooled.buffer();
                try {
                    fixture.playerMove(input, mode, mode == 1 ? 102 : 0);
                    final var packet = fixture.translate(ClientboundBedrockPackets.MOVE_PLAYER, input);
                    assertFalse(input.isReadable());
                    final var receipt = fixture.receipts.getFirst();
                    assertEquals(1, fixture.receipts.size());
                    assertEquals(mode, receipt.mode());
                    assertEquals(mode == 1, receipt.riding());
                    assertEquals(fixture.player.nativeActorSnapshot().lifetime(), receipt.lifetime());
                    assertEquals(fixture.player.javaUuid(), receipt.uuid());
                    assertEquals(receipt.javaTarget(), target(packet));
                    assertEquals(Position3f.ZERO, fixture.player.lastReceivedPosition());
                    if (mode == 3) {
                        assertEquals(new Position3f(22.75F, 135, -135), receipt.rotation());
                        assertEquals(90F, receipt.javaTarget().yaw());
                        assertEquals(22.5F, receipt.javaTarget().pitch());
                        assertEquals(new Position3f(37, 123, 19), receipt.position());
                        assertEquals(new Position3f(1.5F, 73.24002F, 4.5F), fixture.player.position());
                    }
                } finally {
                    input.release();
                }
            }
            for (boolean delta : new boolean[]{false, true}) {
                fixture.receipts.clear();
                final var input = Unpooled.buffer();
                try {
                    BedrockTypes.UNSIGNED_VAR_LONG.write(input, fixture.player.runtimeId());
                    if (delta) {
                        input.writeBoolean(true);
                        BedrockTypes.FLOAT_LE.write(input, 2.5F);
                        input.writeBoolean(false).writeBoolean(false);
                        input.writeBoolean(false).writeBoolean(false).writeBoolean(false);
                        input.writeBoolean(true).writeBoolean(false).writeBoolean(false).writeBoolean(true);
                        BedrockTypes.UNSIGNED_VAR_LONG.write(input, -1L);
                    } else {
                        input.writeByte(1);
                        BedrockTypes.POSITION_3F.write(input, new Position3f(1.5F, 73.24002F, 4.5F));
                        input.writeByte(16).writeByte(64).writeByte(32);
                    }
                    final var packet = fixture.translate(delta ? ClientboundBedrockPackets.MOVE_ENTITY_DELTA : ClientboundBedrockPackets.MOVE_ENTITY_ABSOLUTE, input);
                    final var receipt = fixture.receipts.getFirst();
                    assertEquals(1, fixture.receipts.size());
                    assertEquals(RemotePlayerMovement.ACTOR, receipt.mode());
                    assertEquals(delta ? -1L : 0L, receipt.duration());
                    assertEquals(delta ? 249 : 1, receipt.flags());
                    assertEquals(receipt.javaTarget(), target(packet));
                    assertFalse(input.isReadable());
                } finally {
                    input.release();
                }
            }
        }
    }

    @Test
    void unnegotiatedOrUnpublishedActorsKeepLegacyPackets() throws Exception {
        for (int state = 0; state < 4; state++) {
            final var fixture = new Fixture();
            if (state == 0) {
                fixture.channels.removeChannels(Set.of(RemotePlayerMovement.CHANNEL));
            }
            if (state == 1) {
                when(fixture.tracker.nativeActorsJoined()).thenReturn(false);
            }
            if (state == 2) {
                when(fixture.tracker.getEntityByUid(fixture.player.uniqueId())).thenReturn(null);
            }
            if (state == 3) {
                final var local = new ClientPlayerEntity(fixture.user, 101, new UUID(5, 6), new PlayerAbilities(23, (byte) 0, (byte) 0));
                when(fixture.tracker.getEntityByRid(101)).thenReturn(local);
            }
            try (var packets = mockStatic(PacketWrapper.class);
                 var helpers = mockStatic(PacketFactory.class)) {
                fixture.capture(packets);
                final var input = Unpooled.buffer();
                try {
                    fixture.playerMove(input, 0, 0);
                    assertEquals(ClientboundPackets26_3.ENTITY_POSITION_SYNC, fixture.translate(ClientboundBedrockPackets.MOVE_PLAYER, input).getPacketType());
                    assertTrue(fixture.receipts.isEmpty());
                } finally {
                    input.release();
                }
                fixture.boat.sendRemotePlayerMovement(0, false, (short) 0, 3);
                assertTrue(fixture.receipts.isEmpty());
            }
        }
    }

    private static RemotePlayerMovement.JavaTarget target(final PacketWrapper packet) throws Exception {
        final var bytes = Unpooled.buffer();
        try {
            packet.writeToBuffer(bytes);
            final int type = Types.VAR_INT.readPrimitive(bytes);
            assertEquals(7, Types.VAR_INT.readPrimitive(bytes));
            if (type == ClientboundPackets26_3.MOVE_ENTITY_ROT.getId()) {
                final boolean ground = bytes.readBoolean();
                final var target = new RemotePlayerMovement.JavaTarget(false, 0, 0, 0,
                        MathUtil.byte2Float(bytes.readByte()), MathUtil.byte2Float(bytes.readByte()), ground);
                assertFalse(bytes.isReadable());
                return target;
            }
            assertEquals(ClientboundPackets26_3.ENTITY_POSITION_SYNC.getId(), type);
            assertEquals(1, Types.VAR_INT.readPrimitive(bytes));
            assertEquals(1, Types.VAR_INT.readPrimitive(bytes));
            final double x = bytes.readDouble();
            final double y = bytes.readDouble();
            final double z = bytes.readDouble();
            assertEquals(3, Types.VAR_INT.readPrimitive(bytes));
            final var target = new RemotePlayerMovement.JavaTarget(true, x, y, z, bytes.readFloat(), bytes.readFloat(), bytes.readBoolean());
            assertFalse(bytes.isReadable());
            return target;
        } finally {
            bytes.release();
        }
    }

    private static final class Fixture {
        private final UserConnection user = mock(UserConnection.class);
        private final EntityTracker tracker = spy(new EntityTracker(this.user));
        private final ChannelStorage channels = new ChannelStorage();
        private final PlayerEntity player;
        private final Entity boat;
        private final List<RemotePlayerMovement> receipts = new ArrayList<>();

        private Fixture() {
            final var info = mock(ProtocolInfo.class);
            when(this.user.get(any())).thenAnswer(call -> mock((Class<?>) call.getArgument(0)));
            when(this.user.getProtocolInfo()).thenReturn(info);
            when(info.getServerState()).thenReturn(State.PLAY);
            when(this.user.get(EntityTracker.class)).thenReturn(this.tracker);
            when(this.user.get(ChannelStorage.class)).thenReturn(this.channels);
            when(this.tracker.nativeActorsJoined()).thenReturn(false);
            this.channels.addChannels(Set.of(NativeActorMessage.CURRENT_CHANNEL, RemotePlayerMovement.CHANNEL));
            this.player = new PlayerEntity(this.user, 101, 7, new UUID(1, 2), new PlayerAbilities(21, (byte) 0, (byte) 0));
            this.tracker.addEntity(this.player, false);
            when(this.tracker.getEntityByUid(this.player.uniqueId())).thenReturn(this.player);
            this.boat = new Entity(this.user, 22, 102, "minecraft:boat", 8, new UUID(3, 4), EntityTypes26_3.OAK_BOAT);
            this.tracker.addEntity(this.boat, false);
            this.player.setPosition(Position3f.ZERO);
            this.player.setRotation(Position3f.ZERO);
            when(this.tracker.nativeActorsJoined()).thenReturn(true);
        }

        private void capture(final MockedStatic<PacketWrapper> packets) {
            packets.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(call -> {
                final var packet = spy(new PacketWrapperImpl(call.getArgument(0), null, this.user));
                doAnswer(_ -> {
                    final var bytes = Unpooled.buffer();
                    try {
                        packet.writeToBuffer(bytes);
                        assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(bytes));
                        if (Types.STRING.read(bytes).equals(RemotePlayerMovement.CHANNEL)) {
                            this.receipts.add(RemotePlayerMovement.TYPE.read(bytes));
                        }
                    } finally {
                        bytes.release();
                    }
                    return null;
                }).when(packet).send(eq(BedrockProtocol.class), eq(true));
                return packet;
            });
        }

        private void playerMove(final ByteBuf input, final int mode, final long riding) {
            BedrockTypes.UNSIGNED_VAR_LONG.write(input, this.player.runtimeId());
            BedrockTypes.POSITION_3F.write(input, mode == 3 ? new Position3f(37, 123, 19) : new Position3f(1.5F, 73.24002F, 4.5F));
            BedrockTypes.POSITION_3F.write(input, mode == 3 ? new Position3f(22.75F, 135, -135) : new Position3f(22.5F, 90, 45));
            input.writeByte(mode).writeBoolean(true);
            BedrockTypes.UNSIGNED_VAR_LONG.write(input, riding);
            input.writeBoolean(false);
            BedrockTypes.UNSIGNED_VAR_LONG.write(input, 200L);
        }

        private PacketWrapper translate(final ClientboundBedrockPackets type, final ByteBuf input) throws Exception {
            final var packet = new PacketWrapperImpl(type, input, this.user);
            new TestProtocol().translate(packet);
            return packet;
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            OtherPlayerPackets.register(this);
            EntityPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
