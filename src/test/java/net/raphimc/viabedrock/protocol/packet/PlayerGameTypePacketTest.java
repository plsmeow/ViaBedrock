/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.google.common.collect.HashBiMap;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.ViaManager;
import com.viaversion.viaversion.api.protocol.ProtocolManager;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.mapping.PacketMapping;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.protocol.ProtocolPipeline;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.channel.Channel;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import com.viaversion.viaversion.api.platform.providers.ViaProviders;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.provider.SkinProvider;
import net.raphimc.viabedrock.protocol.storage.ScoreboardTracker;
import net.raphimc.viabedrock.api.model.PlayerModeMessage;
import net.raphimc.viabedrock.protocol.storage.PlayerModeStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.PlayerPosture;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerListStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class PlayerGameTypePacketTest {

    @Test
    void remoteUpdatesRetainRawInheritanceOutsideRenderDistance() throws Exception {
        final var fixture = new Fixture();
        final var players = fixture.players;
        final UUID remote = UUID.randomUUID();
        players.addPlayer(remote, 20, remote.toString());

        for (final var mode : new GameType[]{GameType.Creative, GameType.Default, GameType.Spectator, GameType.Undefined}) {
            final var packet = fixture.updatePlayer(20, mode);
            assertFalse(packet.isCancelled());
            assertEquals(ClientboundPackets26_3.PLAYER_INFO_UPDATE, packet.getPacketType());
            assertEquals(remote, packet.get(Types.UUID, 0));
            assertEquals(mode == GameType.Creative ? GameMode.CREATIVE.ordinal()
                    : mode == GameType.Spectator ? GameMode.SPECTATOR.ordinal() : GameMode.SURVIVAL.ordinal(),
                    packet.get(Types.VAR_INT, 1));
            final boolean inherited = mode == GameType.Default || mode == GameType.Undefined;
            assertEquals(inherited ? Map.of(remote, GameMode.SPECTATOR) : Map.of(),
                    players.getGameModeUpdates(GameType.Survival, GameType.Spectator));
        }
        players.removePlayer(remote);
        assertTrue(fixture.updatePlayer(20, GameType.Default).isCancelled());
        assertTrue(players.getGameModeUpdates(GameType.Survival, GameType.Spectator).isEmpty());
    }

    @Test
    void defaultPacketsRefreshOnlyChangedRemoteProfilesAndPreserveLocalEvents() throws Exception {
        final var fixture = new Fixture();
        final UUID inherited = UUID.randomUUID();
        final UUID undefined = UUID.randomUUID();
        fixture.players.setGameType(inherited, 20, GameType.Default);
        fixture.players.setGameType(undefined, 21, GameType.Undefined);
        fixture.players.setGameType(UUID.randomUUID(), 22, GameType.Creative);
        fixture.players.setGameType(UUID.randomUUID(), 23, GameType.Spectator);
        fixture.local.setGameType(GameType.Survival);

        fixture.updateDefault(GameType.Spectator);
        assertEquals(List.of(Map.of(inherited, GameMode.SPECTATOR, undefined, GameMode.SPECTATOR),
                Map.of(fixture.local.javaUuid(), GameMode.SURVIVAL)), fixture.profileUpdates());
        assertEquals(GameMode.SURVIVAL, fixture.local.javaGameMode());

        fixture.sent.clear();
        fixture.updateDefault(GameType.Survival);
        assertEquals(List.of(Map.of(inherited, GameMode.SURVIVAL, undefined, GameMode.SURVIVAL),
                Map.of(fixture.local.javaUuid(), GameMode.SURVIVAL)), fixture.profileUpdates());

        fixture.players.removePlayer(inherited);
        fixture.players.removePlayer(undefined);
        fixture.sent.clear();
        fixture.updateDefault(GameType.Creative);
        assertEquals(List.of(Map.of(fixture.local.javaUuid(), GameMode.SURVIVAL)), fixture.profileUpdates());
    }

    @Test
    void localUpdatesWithoutListEntriesKeepInheritanceAndTheGameModeEvent() throws Exception {
        final var fixture = new Fixture();
        final var packet = fixture.updatePlayer(10, GameType.Default);
        assertFalse(packet.isCancelled());
        assertEquals(fixture.local.javaUuid(), packet.get(Types.UUID, 0));
        assertEquals(GameMode.SURVIVAL, fixture.local.javaGameMode());
        assertTrue(fixture.profileUpdates().isEmpty());

        fixture.sent.clear();
        fixture.updateDefault(GameType.Spectator);
        assertEquals(GameMode.SPECTATOR, fixture.local.javaGameMode());
        assertEquals(List.of(Map.of(fixture.local.javaUuid(), GameMode.SPECTATOR)), fixture.profileUpdates());
    }

    @Test
    void playerListRefreshKeepsTheLocalAuthoritativeModeWithoutRemoteCacheEntries() throws Exception {
        final var fixture = new Fixture();
        final UUID remote = UUID.randomUUID();
        fixture.players.setGameType(remote, 20, GameType.Adventure);
        for (final var mode : new GameType[]{GameType.Creative, GameType.Spectator, GameType.Survival}) {
            fixture.local.setGameType(mode);
            fixture.sent.clear();
            fixture.refreshProfiles(remote);
            assertEquals(Map.of(fixture.local.javaUuid(), fixture.local.javaGameMode(), remote, GameMode.ADVENTURE),
                    fixture.addedProfileModes());
        }
    }

    @Test
    void negotiatedModeEventsFollowJavaDefaultsAndKeepTheActualInputTick() throws Exception {
        final var fixture = new Fixture();
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(PlayerModeMessage.CHANNEL));
        fixture.storage.put(ChannelStorage.class, channels);
        fixture.storage.put(PlayerModeStorage.class, new PlayerModeStorage());
        final var predictions = new PlayerPredictionStorage();
        fixture.storage.put(PlayerPredictionStorage.class, predictions);
        predictions.remember(100, null);
        predictions.remember(101, prediction(21));
        predictions.remember(102, prediction(22));
        final var joined = EntityTracker.class.getDeclaredField("nativeActorsJoined");
        joined.setAccessible(true);
        joined.set(fixture.storage.get(EntityTracker.class), true);
        fixture.updatePlayer(10, GameType.Default, 101);
        assertEquals(2, fixture.sent.size());
        final var event = Unpooled.wrappedBuffer(fixture.sent.get(0));
        final var payload = Unpooled.wrappedBuffer(fixture.sent.get(1));
        try {
            assertEquals(ClientboundPackets26_3.GAME_EVENT.getId(), Types.VAR_INT.readPrimitive(event));
            assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(payload));
            assertEquals(PlayerModeMessage.CHANNEL, Types.STRING.read(payload));
            final var message = PlayerModeMessage.TYPE.read(payload);
            assertTrue(message.change());
            assertEquals(101, message.timing().tick());
            assertEquals(21, message.timing().sourceFrame());
            assertEquals(22, message.timing().followingFrame());
            assertEquals(GameType.Default.getValue(), message.state().gameType());
            assertEquals(GameType.Survival.getValue(), message.state().eventMode());
            assertEquals(fixture.local.nativeActorSnapshot().lifetime(), message.lifetime());
        } finally {
            event.release();
            payload.release();
        }
        channels.removeChannels(List.of(PlayerModeMessage.CHANNEL));
        fixture.sent.clear();
        fixture.updatePlayer(10, GameType.Spectator, 102);
        assertEquals(1, fixture.sent.size());
    }

    private static PlayerPrediction prediction(final long frame) {
        return new PlayerPrediction(frame, new Position3f(0, 0, 0), new Position3f(0, 0, 0), PlayerPosture.STANDING, false, false, false, false, 1F);
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final List<byte[]> sent = new ArrayList<>();
        private final PlayerListStorage players = new PlayerListStorage();
        private final ViaProviders providers = new ViaProviders();
        private final TestProtocol protocol = new TestProtocol();
        private final UserConnection user;
        private final ClientPlayerEntity local;

        private Fixture() throws Exception {
            this.providers.register(SkinProvider.class, new SkinProvider() {
                @Override
                public void setSkin(final UserConnection user, final UUID uuid, final SkinData skin) {
                }
            });
            this.storage.put(ScoreboardTracker.class, new ScoreboardTracker());
            final ProtocolPipeline pipeline = (ProtocolPipeline) Proxy.newProxyInstance(ProtocolPipeline.class.getClassLoader(),
                    new Class<?>[]{ProtocolPipeline.class}, (proxy, method, args) -> List.of());
            final ProtocolInfo info = (ProtocolInfo) Proxy.newProxyInstance(ProtocolInfo.class.getClassLoader(),
                    new Class<?>[]{ProtocolInfo.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getPipeline" -> pipeline;
                        case "getServerState", "getClientState", "getState" -> State.PLAY;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final Channel channel = (Channel) Proxy.newProxyInstance(Channel.class.getClassLoader(),
                    new Class<?>[]{Channel.class}, (proxy, method, args) -> UnpooledByteBufAllocator.DEFAULT);
            this.user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                    new Class<?>[]{UserConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "get" -> this.storage.get(args[0]);
                        case "getProtocolInfo" -> info;
                        case "getChannel" -> channel;
                        case "sendRawPacket" -> {
                            final ByteBuf buffer = (ByteBuf) args[0];
                            try {
                                final byte[] bytes = new byte[buffer.readableBytes()];
                                buffer.readBytes(bytes);
                                this.sent.add(bytes);
                            } finally {
                                buffer.release();
                            }
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final var entities = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("bedrockEntities");
            entities.setAccessible(true);
            final Object previousEntities = entities.get(BedrockProtocol.MAPPINGS);
            final GameSessionStorage session;
            try {
                entities.set(BedrockProtocol.MAPPINGS, HashBiMap.create());
                session = new GameSessionStorage(this.user);
            } finally {
                entities.set(BedrockProtocol.MAPPINGS, previousEntities);
            }
            session.setLevelGameType(GameType.Survival);
            this.storage.put(GameSessionStorage.class, session);
            this.storage.put(PlayerListStorage.class, this.players);
            final var tracker = new EntityTracker(this.user);
            this.storage.put(EntityTracker.class, tracker);
            this.local = tracker.addEntity(new ClientPlayerEntity(this.user, 100, UUID.randomUUID(),
                    new PlayerAbilities(10, (byte) 0, (byte) 0)), false);
        }

        private PacketWrapper updatePlayer(final long uniqueId, final GameType gameType) throws Exception {
            return this.updatePlayer(uniqueId, gameType, 0);
        }

        private PacketWrapper updatePlayer(final long uniqueId, final GameType gameType, final long tick) throws Exception {
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.VAR_INT.write(input, gameType.getValue());
                BedrockTypes.VAR_LONG.write(input, uniqueId);
                BedrockTypes.UNSIGNED_VAR_LONG.write(input, tick);
                return this.translate(ClientboundBedrockPackets.UPDATE_PLAYER_GAME_TYPE, input);
            } finally {
                input.release();
            }
        }

        private void updateDefault(final GameType gameType) throws Exception {
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.VAR_INT.write(input, gameType.getValue());
                assertTrue(this.translate(ClientboundBedrockPackets.SET_DEFAULT_GAME_TYPE, input).isCancelled());
            } finally {
                input.release();
            }
        }

        private PacketWrapper translate(final ClientboundBedrockPackets type, final ByteBuf input) throws Exception {
            final var packet = new PacketWrapperImpl(type, input, this.user);
            final var mapping = this.protocol.clientbound(packet);
            mapping.applyType(packet);
            final ProtocolManager protocolManager = (ProtocolManager) Proxy.newProxyInstance(ProtocolManager.class.getClassLoader(),
                    new Class<?>[]{ProtocolManager.class}, (proxy, method, args) ->
                            new PacketWrapperImpl((PacketType) args[0], (ByteBuf) args[1], (UserConnection) args[2]));
            final ViaManager manager = (ViaManager) Proxy.newProxyInstance(ViaManager.class.getClassLoader(),
                    new Class<?>[]{ViaManager.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getProviders" -> this.providers;
                        default -> protocolManager;
                    });
            final var managerField = Via.class.getDeclaredField("manager");
            managerField.setAccessible(true);
            final Object previousManager = managerField.get(null);
            try {
                managerField.set(null, manager);
                mapping.handler().handle(packet);
            } finally {
                managerField.set(null, previousManager);
            }
            assertFalse(input.isReadable());
            return packet;
        }

        private void refreshProfiles(final UUID remote) throws Exception {
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.write(input, 2);
                for (final UUID uuid : new UUID[]{this.local.javaUuid(), remote}) {
                    BedrockTypes.UNSIGNED_VAR_INT.write(input, 1); // Add variant
                    input.writeByte(0); // ordinal
                    BedrockTypes.UUID.write(input, uuid);
                    BedrockTypes.VAR_LONG.write(input, uuid.equals(remote) ? 20L : 10L);
                    BedrockTypes.STRING.write(input, uuid.toString());
                    for (int i = 0; i < 3; i++) {
                        BedrockTypes.STRING.write(input, "");
                    }
                    input.writeIntLE(0);
                    BedrockTypes.SKIN.write(input, new SkinData("", "", null, List.of(), null, "", "", "",
                            false, false, false, false, "", "", "wide", "#FF000000", List.of(), List.of(), false, "", ""));
                    input.writeBoolean(false).writeBoolean(false).writeBoolean(false).writeIntLE(0);
                }
                assertTrue(this.translate(ClientboundBedrockPackets.PLAYER_LIST, input).isCancelled());
            } finally {
                input.release();
            }
        }

        private Map<UUID, GameMode> addedProfileModes() throws Exception {
            final Map<UUID, GameMode> result = new HashMap<>();
            for (final byte[] bytes : this.sent) {
                final var input = Unpooled.wrappedBuffer(bytes);
                try {
                    if (Types.VAR_INT.read(input) != ClientboundPackets26_3.PLAYER_INFO_UPDATE.getId()) {
                        continue;
                    }
                    final var actions = Types.PROFILE_ACTIONS_ENUM1_21_4.read(input);
                    assertTrue(actions.get(0));
                    assertTrue(actions.get(2));
                    final int size = Types.VAR_INT.read(input);
                    for (int i = 0; i < size; i++) {
                        final UUID uuid = Types.UUID.read(input);
                        Types.STRING.read(input);
                        Types.PROFILE_PROPERTY_ARRAY.read(input);
                        result.put(uuid, GameMode.values()[Types.VAR_INT.read(input)]);
                        Types.BOOLEAN.read(input);
                        Types.OPTIONAL_TAG.read(input);
                    }
                    assertFalse(input.isReadable());
                } finally {
                    input.release();
                }
            }
            return result;
        }

        private List<Map<UUID, GameMode>> profileUpdates() {
            final var profiles = new ArrayList<Map<UUID, GameMode>>();
            int events = 0;
            for (final byte[] bytes : this.sent) {
                final var input = Unpooled.wrappedBuffer(bytes);
                try {
                    final int id = Types.VAR_INT.read(input);
                    if (id == ClientboundPackets26_3.PLAYER_INFO_UPDATE.getId()) {
                        final var actions = Types.PROFILE_ACTIONS_ENUM1_21_4.read(input);
                        assertEquals(1, actions.cardinality());
                        assertTrue(actions.get(2)); // UPDATE_GAME_MODE
                        final int size = Types.VAR_INT.read(input);
                        final Map<UUID, GameMode> modes = new HashMap<>();
                        for (int i = 0; i < size; i++) {
                            modes.put(Types.UUID.read(input), GameMode.values()[Types.VAR_INT.read(input)]);
                        }
                        profiles.add(modes);
                    } else {
                        assertEquals(ClientboundPackets26_3.GAME_EVENT.getId(), id);
                        assertEquals(3, Types.UNSIGNED_BYTE.read(input).intValue()); // CHANGE_GAME_MODE
                        assertEquals((float) this.local.javaGameMode().ordinal(), Types.FLOAT.read(input));
                        events++;
                    }
                    assertFalse(input.isReadable());
                } finally {
                    input.release();
                }
            }
            assertEquals(1, events);
            return profiles;
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            ClientPlayerPackets.register(this);
            HudPackets.register(this);
        }

        private PacketMapping clientbound(final PacketWrapper packet) {
            return this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
        }
    }

}
