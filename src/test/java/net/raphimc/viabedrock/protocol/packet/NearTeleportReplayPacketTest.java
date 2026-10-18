/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.ViaManager;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.ProtocolManager;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.PlayerCorrection;
import net.raphimc.viabedrock.api.model.PlayerPosture;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PositionMode;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Native receiver 0x1410ca380 admission, from the eight original-instruction prefix cases. */
class NearTeleportReplayPacketTest {

    private static final Position3f CURRENT = new Position3f(0.5F, 65.62F, 0F);
    private final List<PacketWrapper> sent = new ArrayList<>();
    private Field managerField;
    private Object previousManager;

    @BeforeEach
    void captureSentPackets() throws Exception {
        this.managerField = Via.class.getDeclaredField("manager");
        this.managerField.setAccessible(true);
        this.previousManager = this.managerField.get(null);
        final ProtocolManager protocols = (ProtocolManager) Proxy.newProxyInstance(ProtocolManager.class.getClassLoader(),
                new Class<?>[]{ProtocolManager.class}, (proxy, method, args) -> new PacketWrapperImpl((PacketType) args[0], null, (UserConnection) args[2]) {
                    @Override
                    public void send(final Class<? extends Protocol> protocol, final boolean skipCurrentPipeline) {
                        NearTeleportReplayPacketTest.this.sent.add(this);
                    }
                });
        this.managerField.set(null, Proxy.newProxyInstance(ViaManager.class.getClassLoader(), new Class<?>[]{ViaManager.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getProtocolManager")) {
                        return protocols;
                    }
                    throw new AssertionError(method.getName());
                }));
    }

    @AfterEach
    void restoreManager() throws Exception {
        this.managerField.set(null, this.previousManager);
    }

    @Test
    void queuesModeTwoBelowSixteenBlocksAsHistoricalTeleport() throws Exception {
        for (float distance : new float[]{0F, 0.8901727199554443F, 15.999999046325684F}) {
            this.sent.clear();
            final Fixture fixture = new Fixture(true);
            final Position3f target = CURRENT.add(0F, 0F, distance);
            final var output = fixture.receive(PositionMode.Teleport, target, 0, 9, true);
            assertEquals(ClientboundPackets26_3.PLAYER_POSITION.getId(), Types.VAR_INT.readPrimitive(output));
            final int teleportId = Types.VAR_INT.readPrimitive(output);
            assertTrue(teleportId > 0);
            assertEquals(1, this.sent.size());
            final var correction = this.sent.getFirst().get(PlayerCorrection.TYPE, 0);
            assertTrue(correction.teleport());
            assertEquals(teleportId, correction.teleportId());
            assertEquals(9, correction.timing().serverTick());
            assertEquals(target, correction.position());
            assertEquals(Position3f.ZERO, correction.motion());
            // The command waits for history replay; the live core position stays at the predicted frame.
            assertEquals(CURRENT, fixture.player.position());
            output.release();
        }
    }

    @Test
    void historicalTeleportCarriesThePacketGroundState() throws Exception {
        // Native MovePlayer command apply 0x1410ea691 passes packet onGround to OnGround set/erase 0x1410e9680.
        for (boolean onGround : new boolean[]{false, true}) {
            this.sent.clear();
            final var output = new Fixture(true).receive(PositionMode.Teleport, CURRENT.add(0F, 0F, 0.89F), 0, 9, onGround);
            assertEquals(onGround, this.sent.getFirst().get(PlayerCorrection.TYPE, 0).onGround());
            output.release();
        }
    }

    @Test
    void retainsTheResettingJavaTeleportOutsideTheNativeQueueBranch() throws Exception {
        final Case[] cases = {
            new Case(PositionMode.Teleport, 16F, 0, 9, true),
            new Case(PositionMode.Teleport, 16.000001907348633F, 0, 9, true),
            new Case(PositionMode.Respawn, 0.89F, 0, 9, true),
            new Case(PositionMode.Teleport, 0.89F, 0, 9, false),
            new Case(PositionMode.Teleport, 0.89F, 0, 7, true),
            new Case(PositionMode.Teleport, 0.89F, 0, 0, true),
            new Case(PositionMode.Teleport, 0.89F, 5, 9, true)
        };
        for (Case c : cases) {
            this.sent.clear();
            final Fixture fixture = new Fixture(c.negotiated);
            final Position3f target = CURRENT.add(0F, 0F, c.distance);
            final var output = fixture.receive(c.mode, target, c.riding, c.tick, true);
            assertEquals(ClientboundPackets26_3.PLAYER_POSITION.getId(), Types.VAR_INT.readPrimitive(output), c.toString());
            assertTrue(this.sent.isEmpty(), c.toString());
            assertEquals(target, fixture.player.position(), c.toString());
            output.release();
        }
    }

    private record Case(PositionMode mode, float distance, long riding, long tick, boolean negotiated) {
    }

    private final class Fixture {
        private final ClientPlayerEntity player;
        private final UserConnection user;

        private Fixture(final boolean negotiated) {
            final ChannelStorage channels = new ChannelStorage();
            if (negotiated) {
                channels.addChannels(List.of(PlayerCorrection.CHANNEL));
            }
            final PlayerPredictionStorage predictions = new PlayerPredictionStorage();
            predictions.configureHistory(3);
            for (long tick = 8; tick <= 10; tick++) {
                predictions.remember(tick, new PlayerPrediction(tick - 8, Position3f.ZERO, Position3f.ZERO, PlayerPosture.STANDING,
                        false, false, false, false, 1F));
            }
            final EntityTracker[] trackers = new EntityTracker[1];
            final ProtocolInfo info = (ProtocolInfo) Proxy.newProxyInstance(ProtocolInfo.class.getClassLoader(),
                    new Class<?>[]{ProtocolInfo.class}, (proxy, method, args) -> method.getName().equals("getServerState") ? State.PLAY : null);
            this.user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("getProtocolInfo")) {
                            return info;
                        }
                        if (!method.getName().equals("get")) {
                            return null;
                        }
                        if (args[0] == EntityTracker.class) {
                            return trackers[0];
                        } else if (args[0] == ChannelStorage.class) {
                            return channels;
                        } else if (args[0] == PlayerPredictionStorage.class) {
                            return predictions;
                        }
                        return null;
                    });
            trackers[0] = new EntityTracker(this.user);
            this.player = trackers[0].addEntity(new ClientPlayerEntity(this.user, 1, UUID.randomUUID(),
                    new PlayerAbilities(1, (byte) 0, (byte) 0)), false);
            this.player.setPosition(CURRENT);
        }

        private ByteBuf receive(final PositionMode mode, final Position3f target, final long riding, final long tick,
                                final boolean onGround) throws Exception {
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, 1L);
                BedrockTypes.POSITION_3F.write(input, target);
                BedrockTypes.POSITION_3F.write(input, new Position3f(10F, 20F, 20F));
                input.writeByte(mode.getValue());
                input.writeBoolean(onGround);
                BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, riding);
                input.writeBoolean(false);
                BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(input, tick);
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.MOVE_PLAYER, input, this.user);
                new TestProtocol().translate(packet);
                assertFalse(packet.isCancelled());
                assertFalse(input.isReadable());
                final var output = Unpooled.buffer();
                packet.writeToBuffer(output);
                return output;
            } finally {
                input.release();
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
