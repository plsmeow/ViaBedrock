/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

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
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.NativeActorStates;
import net.raphimc.viabedrock.api.model.ActorSpatialCommand;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.api.model.NativeActorBoundsMessage;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.packet.MultiStatePackets;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeActorPublicationTest {

    @Test
    void metadataPublishesBeforeSpatialBootstrapAndRemovalRetiresItsDependencies() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        final var tracker = spy(new EntityTracker(user));
        final var channels = new ChannelStorage();
        when(user.get(any())).thenAnswer(call -> mock((Class<?>) call.getArgument(0)));
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        when(user.get(EntityTracker.class)).thenReturn(tracker);
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        when(tracker.nativeActorsJoined()).thenReturn(true);
        channels.addChannels(Set.of(NativeActorMessage.CURRENT_CHANNEL, NativeActorBoundsMessage.CHANNEL, ActorSpatialCommand.CHANNEL));
        final var actor = new BoatEntity(user, 170, 91, "minecraft:boat", 7, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        when(tracker.getEntityByUid(actor.uniqueId())).thenReturn(actor);
        actor.setPosition(new Position3f(.5F, 70.375F, .5F));
        actor.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, 1.4F));
        actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, .455F));
        final var registry = new NativeActorStates();
        try (var factory = mockStatic(PacketWrapper.class)) {
            factory.when(() -> PacketWrapper.create(any(PacketType.class), eq(user))).thenAnswer(call -> {
                final var packet = spy(new PacketWrapperImpl(call.getArgument(0), null, user));
                doAnswer(_ -> {
                    final var bytes = Unpooled.buffer();
                    try {
                        packet.writeToBuffer(bytes);
                        assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(bytes));
                        final String channel = Types.STRING.read(bytes);
                        if (channel.equals(ActorSpatialCommand.CHANNEL)) {
                            registry.apply(ActorSpatialCommand.TYPE.read(bytes), null);
                        } else if (channel.equals(NativeActorBoundsMessage.CHANNEL)) {
                            registry.apply(NativeActorBoundsMessage.TYPE.read(bytes), null);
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
            actor.onEntityDataChanged();
            assertNotNull(registry.movement(actor.javaUuid()));
            assertEquals(actor.position(), registry.movement(actor.javaUuid()).position(registry.movement(actor.javaUuid()).interpolation()));
            actor.remove();
            assertNull(registry.movement(actor.javaUuid()));
            actor.sendNativeActorSnapshot();
            assertNotNull(registry.movement(actor.javaUuid()));
            assertNotNull(registry.bounds(actor.javaUuid()));
        }
    }

    @Test
    void registrationUpgradeAndDowngradeReemitEqualStateWithTheSelectedCodec() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        final var tracker = spy(new EntityTracker(user));
        final var channels = new ChannelStorage();
        when(user.get(any())).thenAnswer(call -> mock((Class<?>) call.getArgument(0)));
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        when(user.get(EntityTracker.class)).thenReturn(tracker);
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        when(user.has(EntityTracker.class)).thenReturn(true);
        when(tracker.nativeActorsJoined()).thenReturn(true);
        final var actor = new Entity(user, -170, 91, "minecraft:player", 1, UUID.randomUUID(), EntityTypes26_3.PLAYER);
        when(tracker.getEntityByUid(actor.uniqueId())).thenReturn(actor);
        doAnswer(_ -> {
            actor.sendNativeActorSnapshot(true);
            return null;
        }).when(tracker).sendNativeActorSnapshots();
        final List<String> selected = new ArrayList<>();
        final List<NativeActorMessage> messages = new ArrayList<>();
        final List<NativeActorBoundsMessage> bounds = new ArrayList<>();
        try (var factory = mockStatic(PacketWrapper.class)) {
            factory.when(() -> PacketWrapper.create(any(PacketType.class), eq(user))).thenAnswer(call -> {
                final var packet = spy(new PacketWrapperImpl(call.getArgument(0), null, user));
                doAnswer(_ -> {
                    final var bytes = Unpooled.buffer();
                    try {
                        packet.writeToBuffer(bytes);
                        assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(bytes));
                        final String channel = Types.STRING.read(bytes);
                        if (channel.equals(NativeActorBoundsMessage.CHANNEL)) {
                            bounds.add(NativeActorBoundsMessage.TYPE.read(bytes));
                        } else {
                            selected.add(channel);
                            messages.add(NativeActorMessage.type(channel).read(bytes));
                        }
                        assertFalse(bytes.isReadable());
                    } finally {
                        bytes.release();
                    }
                    return null;
                }).when(packet).send(eq(BedrockProtocol.class), eq(true));
                return packet;
            });
            actor.sendNativeActorSnapshot();
            assertTrue(messages.isEmpty());
            capability(user, "minecraft:register", NativeActorMessage.CHANNEL);
            actor.sendNativeActorSnapshot();
            assertEquals(1, messages.size());
            assertNull(((NativeActorMessage.Snapshot) messages.getFirst()).uniqueId());
            capability(user, "minecraft:register", NativeActorMessage.CURRENT_CHANNEL);
            actor.sendNativeActorSnapshot();
            assertEquals(2, messages.size());
            assertEquals(-170L, ((NativeActorMessage.Snapshot) messages.getLast()).uniqueId());
            capability(user, "minecraft:unregister", NativeActorMessage.CURRENT_CHANNEL);
            assertFalse(channels.hasChannel(NativeActorMessage.CURRENT_CHANNEL));
            assertEquals(3, messages.size());
            assertNull(((NativeActorMessage.Snapshot) messages.getLast()).uniqueId());
            capability(user, "minecraft:register", NativeActorMessage.CURRENT_CHANNEL);
            assertEquals(4, messages.size());
            capability(user, "minecraft:unregister", NativeActorMessage.CURRENT_CHANNEL);
            capability(user, "minecraft:unregister", NativeActorMessage.CHANNEL);
            assertEquals(5, messages.size());
            capability(user, "minecraft:register", NativeActorMessage.CURRENT_CHANNEL);
            assertEquals(6, messages.size());
            capability(user, "minecraft:register", NativeActorBoundsMessage.CHANNEL);
            assertEquals(7, messages.size());
            assertEquals(1, bounds.size());
            assertNull(bounds.getFirst().width());
            actor.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, .6F));
            actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, 2.1F));
            actor.sendNativeActorSnapshot();
            assertEquals(7, messages.size());
            assertEquals(2, bounds.size());
            assertEquals(.6F, bounds.getLast().width());
            assertEquals(2.1F, bounds.getLast().height());
            actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, 3F));
            actor.sendNativeActorSnapshot();
            actor.sendNativeActorSnapshot();
            assertEquals(3, bounds.size());
            assertEquals(.6F, bounds.getLast().width());
            assertEquals(3F, bounds.getLast().height());
            capability(user, "minecraft:unregister", NativeActorBoundsMessage.CHANNEL);
            actor.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, 4F));
            actor.sendNativeActorSnapshot();
            assertEquals(3, bounds.size());
            capability(user, "minecraft:register", NativeActorBoundsMessage.CHANNEL);
            assertEquals(4, bounds.size());
            assertEquals(4F, bounds.getLast().height());
            assertEquals(actor.nativeActorSnapshot().lifetime(), bounds.getLast().lifetime());
            actor.entityData().put(ActorDataIds.SKIN_ID, new EntityData(104, EntityDataTypesBedrock.INT, 2));
            actor.entityData().put(ActorDataIds.TRADE_TIER, new EntityData(101, EntityDataTypesBedrock.INT, 3));
            capability(user, "minecraft:register", NativeActorMessage.QUERY_CHANNEL);
            final var queryState = (NativeActorMessage.Snapshot) messages.getLast();
            assertEquals(0L, queryState.targetId());
            assertNull(queryState.integerMetadata());
            capability(user, "minecraft:register", NativeActorMessage.METADATA_CHANNEL);
            final var metadataState = (NativeActorMessage.Snapshot) messages.getLast();
            assertEquals(2, metadataState.integerMetadata().get(ActorDataIds.SKIN_ID));
            assertEquals(3, metadataState.integerMetadata().get(ActorDataIds.TRADE_TIER));
            actor.sendNativeActorSnapshot();
            final int published = messages.size();
            capability(user, "minecraft:unregister", NativeActorMessage.METADATA_CHANNEL);
            assertEquals(published + 1, messages.size());
            assertNull(((NativeActorMessage.Snapshot) messages.getLast()).integerMetadata());
            capability(user, "minecraft:unregister", NativeActorMessage.QUERY_CHANNEL);
            assertNull(((NativeActorMessage.Snapshot) messages.getLast()).targetId());
            assertEquals(metadataState.lifetime(), messages.getLast().lifetime());
            actor.remove();
            assertInstanceOf(NativeActorMessage.Remove.class, messages.getLast());
            assertEquals(List.of(NativeActorMessage.CHANNEL, NativeActorMessage.CURRENT_CHANNEL,
                    NativeActorMessage.CHANNEL, NativeActorMessage.CURRENT_CHANNEL, NativeActorMessage.CHANNEL,
                    NativeActorMessage.CURRENT_CHANNEL, NativeActorMessage.CURRENT_CHANNEL, NativeActorMessage.CURRENT_CHANNEL,
                    NativeActorMessage.QUERY_CHANNEL, NativeActorMessage.METADATA_CHANNEL,
                    NativeActorMessage.QUERY_CHANNEL, NativeActorMessage.CURRENT_CHANNEL,
                    NativeActorMessage.CURRENT_CHANNEL), selected);
            assertEquals(messages.getFirst().lifetime(), messages.getLast().lifetime());
        }
    }

    private static void capability(final UserConnection user, final String channel, final String capability) throws Exception {
        final var bytes = Unpooled.buffer();
        try {
            Types.STRING.write(bytes, channel);
            bytes.writeBytes(capability.getBytes(StandardCharsets.UTF_8));
            final var packet = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_PAYLOAD, bytes, user);
            MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(packet);
            assertTrue(packet.isCancelled());
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }

}
