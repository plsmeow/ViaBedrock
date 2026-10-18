/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.ActorMotionCommand;
import net.raphimc.viabedrock.api.model.VehiclePredictionContext;
import net.raphimc.viabedrock.api.model.entity.BoatEntity;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.PlayerPosture;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TickedMotionPacketTest {

    @Test
    void transportsTickedLocalMotionOnlyWithNegotiatedInputHistory() throws Exception {
        final var predictions = new PlayerPredictionStorage();
        for (int frame = 20; frame <= 25; frame++) {
            predictions.remember(frame + 80, new PlayerPrediction(frame, Position3f.ZERO, Position3f.ZERO,
                    PlayerPosture.STANDING, false, false, false, false, 1F));
        }
        final var channels = new ChannelStorage();
        final ProtocolInfo info = (ProtocolInfo) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{ProtocolInfo.class},
                (proxy, method, args) -> method.getName().equals("getServerState") ? State.CONFIGURATION : null);
        final EntityTracker[] holder = new EntityTracker[1];
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("getProtocolInfo") ? info : method.getName().equals("get") ? args[0] == EntityTracker.class ? holder[0]
                        : args[0] == PlayerPredictionStorage.class ? predictions : args[0] == ChannelStorage.class ? channels : null : null);
        final var tracker = holder[0] = new EntityTracker(user);
        final var player = new ClientPlayerEntity(user, 2, UUID.randomUUID(), new PlayerAbilities(1, (byte) 0, (byte) 0));
        player.setPosition(Position3f.ZERO);
        tracker.addEntity(player, false);
        final var remote = tracker.addEntity(new Entity(user, 3, 4, "minecraft:pig", 32, UUID.randomUUID(), EntityTypes26_3.PIG), false);
        final var motion = new Position3f(1.2345679F, -.12345679F, Float.MIN_VALUE);
        for (boolean negotiated : new boolean[]{false, true}) {
            if (negotiated) {
                channels.addChannels(List.of(ActorMotionCommand.CHANNEL));
            }
            for (Entity actor : List.of(player, remote)) {
                for (long tick : new long[]{0, 99, 102, 105, -1}) {
                    final var input = Unpooled.buffer();
                    try {
                        BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, actor.runtimeId());
                        BedrockTypes.POSITION_3F.write(input, motion);
                        BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, tick);
                        final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.SET_ENTITY_MOTION, input, user);
                        new TestProtocol().translate(packet);
                        if (negotiated && actor == player && tick != 0) {
                            assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD, packet.getPacketType());
                            assertEquals(ActorMotionCommand.CHANNEL, packet.get(Types.STRING, 0));
                            final var command = packet.get(ActorMotionCommand.TYPE, 0);
                            assertEquals(tick, command.timing().serverTick());
                            assertEquals(25, command.timing().inputFrame());
                            assertEquals(tick == 99 ? 21 : tick == 102 ? 23 : -1, command.timing().followingFrame());
                            assertEquals(motion, command.motion());
                            assertEquals(player.nativeActorSnapshot().lifetime(), command.lifetime());
                            assertFalse(command.vehicle());
                        } else {
                            assertEquals(ClientboundPackets26_3.SET_ENTITY_MOTION, packet.getPacketType());
                            assertEquals(actor.javaId(), packet.get(Types.VAR_INT, 0));
                        }
                        assertFalse(input.isReadable());
                    } finally {
                        input.release();
                    }
                }
            }
        }
    }

    @Test
    void bindsControlledVehicleMotionToEveryNativeIdentityField() throws Exception {
        final UserConnection user = mock(UserConnection.class);
        final EntityTracker tracker = mock(EntityTracker.class);
        final VehiclePredictionStorage vehicles = mock(VehiclePredictionStorage.class);
        final ClientPlayerEntity player = mock(ClientPlayerEntity.class);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(ActorMotionCommand.CHANNEL));
        final var predictions = new PlayerPredictionStorage();
        predictions.remember(105, new PlayerPrediction(25, Position3f.ZERO, Position3f.ZERO, PlayerPosture.STANDING,
                false, false, false, false, 1F));
        when(user.get(EntityTracker.class)).thenReturn(tracker);
        when(user.get(PlayerPredictionStorage.class)).thenReturn(predictions);
        when(user.get(VehiclePredictionStorage.class)).thenReturn(vehicles);
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        when(tracker.getClientPlayer()).thenReturn(player);
        final var boat = new BoatEntity(user, 3, 4, "minecraft:boat", 32, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        when(tracker.getEntityByRid(boat.runtimeId())).thenReturn(boat);
        when(tracker.isLocallyControlledVehicle(boat)).thenReturn(true);
        final UUID lifetime = boat.nativeActorSnapshot().lifetime();
        for (int changed = 0; changed < 6; changed++) {
            final var identity = new VehiclePredictionContext.Identity(boat.javaId() + (changed == 1 ? 1 : 0),
                    changed == 2 ? UUID.randomUUID() : boat.javaUuid(), changed == 3 ? UUID.randomUUID() : lifetime,
                    boat.runtimeId() + (changed == 4 ? 1 : 0), boat.uniqueId() + (changed == 5 ? 1 : 0));
            when(vehicles.context()).thenReturn(new VehiclePredictionContext(7, identity));
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, boat.runtimeId());
                BedrockTypes.POSITION_3F.write(input, new Position3f(.5F, 1, -.5F));
                BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, 105);
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.SET_ENTITY_MOTION, input, user);
                new TestProtocol().translate(packet);
                if (changed == 0) {
                    assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD, packet.getPacketType());
                    assertEquals(7, packet.get(ActorMotionCommand.TYPE, 0).vehicleEpoch());
                } else {
                    assertEquals(ClientboundPackets26_3.SET_ENTITY_MOTION, packet.getPacketType());
                }
                assertFalse(input.isReadable());
            } finally {
                input.release();
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        TestProtocol() {
            EntityPackets.register(this);
        }

        void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
