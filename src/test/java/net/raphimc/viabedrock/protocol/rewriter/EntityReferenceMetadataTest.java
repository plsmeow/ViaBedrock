/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.google.common.collect.ImmutableBiMap;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.ViaManager;
import com.viaversion.viaversion.api.platform.ViaPlatform;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.debug.DebugHandlerImpl;
import com.viaversion.viaversion.exception.CancelException;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.libs.fastutil.ints.Int2IntOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.EntityLink;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.packet.EntityPackets;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.ProtocolManager;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.NativeProjectileOwnerMessage;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.WorldPacketBuffer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ActorEvent;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class EntityReferenceMetadataTest {

    private final Map<Field, Object> previousMappings = new HashMap<>();
    private UserConnection user;
    private EntityTracker tracker;
    private final List<MetadataUpdate> sent = new ArrayList<>();
    private Field managerField;
    private Object previousManager;
    private final List<PacketType> packetOrder = new ArrayList<>();
    private final List<NativeProjectileOwnerMessage> owners = new ArrayList<>();
    private final List<Spawn> spawns = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();

    @BeforeAll
    static void initializeTypes() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
    }

    @BeforeEach
    void setUp() throws Exception {
        this.replaceMapping("bedrockEntityDataTypes", Map.of());
        this.replaceMapping("bedrockEntities", ImmutableBiMap.of());
        this.replaceMapping("javaEntityDataFields", Map.of(
                EntityTypes26_3.GUARDIAN, List.of(EntityDataFields.ATTACK_TARGET),
                EntityTypes26_3.ELDER_GUARDIAN, List.of(EntityDataFields.ATTACK_TARGET),
                EntityTypes26_3.WITHER, List.of(EntityDataFields.TARGET_A, EntityDataFields.TARGET_B, EntityDataFields.TARGET_C),
                EntityTypes26_3.WOLF, List.of(EntityDataFields.OWNERUUID),
                EntityTypes26_3.FISHING_BOBBER, List.of(EntityDataFields.HOOKED_ENTITY)));
        final AtomicReference<EntityTracker> storage = new AtomicReference<>();
        final ProtocolInfo info = (ProtocolInfo) Proxy.newProxyInstance(ProtocolInfo.class.getClassLoader(), new Class<?>[]{ProtocolInfo.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getServerState", "getClientState" -> State.PLAY;
                    case "protocolVersion" -> ProtocolVersion.v26_3;
                    default -> null;
                });
        final Map<Class<?>, Object> integrations = new HashMap<>();
        this.user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getProtocolInfo")) {
                        return info;
                    }
                    if (method.getName().equals("put")) {
                        integrations.put(args[0].getClass(), args[0]);
                        return null;
                    }
                    if (!method.getName().equals("get")) {
                        return null;
                    }
                    final Class<?> type = (Class<?>) args[0];
                    if (type == EntityTracker.class) {
                        return storage.get();
                    }
                    if (type == WorldPacketBuffer.class) {
                        // Play-ready fixtures do not install a resource or initialization buffer.
                        return integrations.get(type);
                    }
                    if (!integrations.containsKey(type)) {
                        // Additional patch stacks can request storage without adding a dependency to this test.
                        try {
                            integrations.put(type, type.getConstructor(UserConnection.class).newInstance(this.user));
                        } catch (final NoSuchMethodException ignored) {
                            try {
                                integrations.put(type, type.getConstructor().newInstance());
                            } catch (final NoSuchMethodException unavailable) {
                                integrations.put(type, null);
                            }
                        }
                    }
                    return integrations.get(type);
                });
        this.tracker = new EntityTracker(this.user);
        storage.set(this.tracker);
        final ProtocolManager protocols = (ProtocolManager) Proxy.newProxyInstance(ProtocolManager.class.getClassLoader(),
                new Class<?>[]{ProtocolManager.class}, (proxy, method, args) -> {
                    assertEquals("createPacketWrapper", method.getName());
                    return new PacketWrapperImpl((PacketType) args[0], (ByteBuf) args[1], (UserConnection) args[2]) {
                        @Override
                        public void send(final Class<? extends Protocol> type, final boolean skipCurrentPipeline) {
                            try {
                                EntityReferenceMetadataTest.this.packetOrder.add(this.getPacketType());
                                if (this.getPacketType() == ClientboundPackets26_3.ADD_ENTITY) {
                                    this.resetReader();
                                    final int id = this.read(Types.VAR_INT);
                                    final UUID uuid = this.read(Types.UUID);
                                    this.read(Types.VAR_INT);
                                    for (int axis = 0; axis < 3; axis++) {
                                        this.read(Types.DOUBLE);
                                    }
                                    this.read(Types.LOW_PRECISION_VECTOR);
                                    for (int axis = 0; axis < 3; axis++) {
                                        this.read(Types.BYTE);
                                    }
                                    EntityReferenceMetadataTest.this.spawns.add(new Spawn(id, uuid, this.read(Types.VAR_INT)));
                                } else if (this.getPacketType() == ClientboundPackets26_3.CUSTOM_PAYLOAD) {
                                    this.resetReader();
                                    assertEquals(NativeProjectileOwnerMessage.CHANNEL, this.read(Types.STRING));
                                    final var buffer = Unpooled.buffer();
                                    try {
                                        NativeProjectileOwnerMessage.TYPE.write(buffer, this.read(NativeProjectileOwnerMessage.TYPE));
                                        EntityReferenceMetadataTest.this.owners.add(NativeProjectileOwnerMessage.TYPE.read(buffer));
                                        assertEquals(0, buffer.readableBytes());
                                    } finally {
                                        buffer.release();
                                    }
                                } else if (this.getPacketType() == ClientboundPackets26_3.SET_ENTITY_LINK) {
                                    this.resetReader();
                                    EntityReferenceMetadataTest.this.links.add(new Link(this.read(Types.INT), this.read(Types.INT)));
                                } else if (this.getPacketType() == ClientboundPackets26_3.SET_ENTITY_DATA) {
                                    this.resetReader();
                                    EntityReferenceMetadataTest.this.sent.add(new MetadataUpdate(this.read(Types.VAR_INT),
                                            this.read(VersionedTypes.V26_3.entityDataList)));
                                }
                            } catch (final Exception error) {
                                throw new AssertionError(error);
                            }
                        }
                    };
                });
        this.managerField = Via.class.getDeclaredField("manager");
        this.managerField.setAccessible(true);
        this.previousManager = this.managerField.get(null);
        this.managerField.set(null, Proxy.newProxyInstance(ViaManager.class.getClassLoader(), new Class<?>[]{ViaManager.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getProtocolManager" -> protocols;
                    case "getPlatform" -> Proxy.newProxyInstance(ViaPlatform.class.getClassLoader(), new Class<?>[]{ViaPlatform.class},
                            (platform, operation, parameters) -> operation.getName().equals("getLogger") ? Logger.getAnonymousLogger() : null);
                    case "isDebug" -> false;
                    case "debugHandler" -> new DebugHandlerImpl();
                    default -> null;
                }));
    }

    @AfterEach
    void restoreMappings() throws Exception {
        if (this.managerField != null) {
            this.managerField.set(null, this.previousManager);
        }
        for (final var entry : this.previousMappings.entrySet()) {
            entry.getKey().set(BedrockProtocol.MAPPINGS, entry.getValue());
        }
    }

    @Test
    void clearsAndRestoresGuardianTargetsIncludingEldersWithoutTruncatingNativeIds() {
        final Entity target = this.target(-231928233983L, 41);
        for (final EntityTypes26_3 type : new EntityTypes26_3[]{EntityTypes26_3.GUARDIAN, EntityTypes26_3.ELDER_GUARDIAN}) {
            final Entity guardian = this.actor(type);
            assertEquals(target.javaId(), this.value(this.update(guardian, ActorDataIds.TARGET, target.uniqueId()), 0));
            assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, 0), 0));
            assertEquals(0L, (long) guardian.entityData().get(ActorDataIds.TARGET).value());
            assertEquals(target.javaId(), this.value(this.update(guardian, ActorDataIds.TARGET, target.uniqueId()), 0));
        }
    }

    @Test
    void resolvesFishingTargetsWithJavaOffsetAndClearsRemovedTargets() {
        final Entity hook = this.tracker.addEntity(this.actor(EntityTypes26_3.FISHING_BOBBER), false);
        final long nativeTarget = -257698037758L;
        assertEquals(0, this.value(this.update(hook, ActorDataIds.TARGET, 0), 0));
        assertEquals(0, this.value(this.update(hook, ActorDataIds.TARGET, nativeTarget), 0));
        final Entity late = this.target(nativeTarget, 41);
        this.tracker.entitySpawned(late);
        assertEquals(42, this.singleUpdate(hook, 0));
        this.tracker.removeEntity(late);
        assertEquals(0, this.singleUpdate(hook, 0));
        assertEquals(nativeTarget, (long) hook.entityData().get(ActorDataIds.TARGET).value());
        final Entity returned = this.target(nativeTarget, 51);
        this.tracker.entitySpawned(returned);
        assertEquals(52, this.singleUpdate(hook, 0));
        assertEquals(0, this.value(this.update(hook, ActorDataIds.TARGET, 0), 0));
        this.tracker.removeEntity(returned);
        this.tracker.entitySpawned(this.target(nativeTarget, 61));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void replacesHookedTargetsAndDetachesWhenTheFishingHookIsRemoved() {
        final Entity hook = this.tracker.addEntity(this.actor(EntityTypes26_3.FISHING_BOBBER), false);
        final Entity first = this.target(-257698037758L, 41);
        final Entity second = this.target(-257698037757L, 51);
        assertEquals(42, this.value(this.update(hook, ActorDataIds.TARGET, first.uniqueId()), 0));
        assertEquals(52, this.value(this.update(hook, ActorDataIds.TARGET, second.uniqueId()), 0));
        this.tracker.removeEntity(first);
        assertTrue(this.sent.isEmpty());
        this.tracker.removeEntity(hook);
        this.tracker.removeEntity(second);
        this.tracker.entitySpawned(this.target(second.uniqueId(), 61));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void clearsEveryWitherHeadIndependentlyAndRestoresItsTarget() {
        final Entity target = this.target(-231928233974L, 73);
        final Entity wither = this.actor(EntityTypes26_3.WITHER);
        final ActorDataIds[] heads = {ActorDataIds.TARGET_A, ActorDataIds.TARGET_B, ActorDataIds.TARGET_C};
        for (int index = 0; index < heads.length; index++) {
            assertEquals(target.javaId(), this.value(this.update(wither, heads[index], target.uniqueId()), index));
        }
        for (int index = 0; index < heads.length; index++) {
            assertEquals(0, this.value(this.update(wither, heads[index], -1), index));
            assertEquals(-1L, (long) wither.entityData().get(heads[index]).value());
            assertEquals(target.javaId(), this.value(this.update(wither, heads[index], target.uniqueId()), index));
        }
    }

    @Test
    void clearsAndRestoresTameableOwnerUuidWhileRetainingNativeIdentity() {
        final Entity first = this.target(-9L, 11);
        final Entity second = this.target(-12L, 12);
        final Entity wolf = this.actor(EntityTypes26_3.WOLF);
        assertEquals(first.javaUuid(), this.value(this.update(wolf, ActorDataIds.OWNER, first.uniqueId()), 0));
        assertNull(this.value(this.update(wolf, ActorDataIds.OWNER, -1), 0));
        assertEquals(-1L, (long) wolf.entityData().get(ActorDataIds.OWNER).value());
        assertEquals(second.javaUuid(), this.value(this.update(wolf, ActorDataIds.OWNER, second.uniqueId()), 0));
    }

    @Test
    void resolvesAfterSpawnAndClearsOnDespawnWithoutErasingTheNativeTarget() {
        final Entity guardian = this.tracker.addEntity(this.actor(EntityTypes26_3.GUARDIAN), false);
        final Entity first = this.target(-9, 41);
        assertEquals(first.javaId(), this.value(this.update(guardian, ActorDataIds.TARGET, first.uniqueId()), 0));
        final long pending = -231928233983L;
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, pending), 0));
        final Entity late = this.target(pending, 51);
        assertTrue(this.sent.isEmpty());
        this.tracker.entitySpawned(late);
        assertEquals(late.javaId(), this.singleUpdate(guardian, 0));
        this.tracker.entitySpawned(late);
        assertTrue(this.sent.isEmpty());
        this.tracker.removeEntity(late);
        assertEquals(0, this.singleUpdate(guardian, 0));
        assertEquals(pending, (long) guardian.entityData().get(ActorDataIds.TARGET).value());
        final Entity returned = this.target(pending, 52);
        this.tracker.entitySpawned(returned);
        assertEquals(returned.javaId(), this.singleUpdate(guardian, 0));
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, 0), 0));
        this.tracker.removeEntity(returned);
        this.tracker.entitySpawned(this.target(pending, 53));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void coalescesWitherHeadsAndKeepsReplacedPendingTargetsIndependent() {
        final Entity wither = this.tracker.addEntity(this.actor(EntityTypes26_3.WITHER), false);
        final long pending = -231928233974L;
        final ActorDataIds[] heads = {ActorDataIds.TARGET_A, ActorDataIds.TARGET_B, ActorDataIds.TARGET_C};
        for (int index = 0; index < heads.length; index++) {
            assertEquals(0, this.value(this.update(wither, heads[index], pending), index));
        }
        final Entity late = this.target(pending, 61);
        this.tracker.entitySpawned(late);
        assertEquals(1, this.sent.size());
        assertEquals(wither.javaId(), this.sent.get(0).entityId());
        final List<EntityData> data = this.sent.remove(0).data();
        assertEquals(3, data.size());
        for (int index = 0; index < heads.length; index++) {
            assertEquals(late.javaId(), this.value(List.of(data.get(index)), index));
        }
        assertEquals(0, this.value(this.update(wither, heads[0], pending - 1), 0));
        this.tracker.removeEntity(late);
        final List<EntityData> cleared = this.sent.remove(0).data();
        assertEquals(2, cleared.size());
        assertEquals(0, this.value(List.of(cleared.get(0)), 1));
        assertEquals(0, this.value(List.of(cleared.get(1)), 2));
        final Entity other = this.target(pending - 1, 62);
        this.tracker.entitySpawned(other);
        assertEquals(other.javaId(), this.singleUpdate(wither, 0));
        this.tracker.removeEntity(wither);
        this.tracker.removeEntity(other);
        this.tracker.entitySpawned(this.target(pending, 63));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void retainsPendingOwnerIdentityAcrossUnloadAndCancelsExplicitClearing() {
        final Entity wolf = this.tracker.addEntity(this.actor(EntityTypes26_3.WOLF), false);
        final Entity previous = this.target(-9, 11);
        assertEquals(previous.javaUuid(), this.value(this.update(wolf, ActorDataIds.OWNER, previous.uniqueId()), 0));
        final long pending = -12L;
        assertNull(this.value(this.update(wolf, ActorDataIds.OWNER, pending), 0));
        final Entity late = this.target(pending, 12);
        this.tracker.entitySpawned(late);
        assertEquals(late.javaUuid(), this.singleUpdate(wolf, 0));
        this.tracker.removeEntity(late);
        assertNull(this.singleUpdate(wolf, 0));
        assertEquals(pending, (long) wolf.entityData().get(ActorDataIds.OWNER).value());
        final Entity returned = this.target(pending, 13);
        this.tracker.entitySpawned(returned);
        assertEquals(returned.javaUuid(), this.singleUpdate(wolf, 0));
        assertNull(this.value(this.update(wolf, ActorDataIds.OWNER, -1), 0));
        this.tracker.removeEntity(returned);
        this.tracker.entitySpawned(this.target(pending, 14));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void doesNotResurrectSupersededOrRemovedSourceReferences() {
        final Entity guardian = this.tracker.addEntity(this.actor(EntityTypes26_3.GUARDIAN), false);
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, -20), 0));
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, -21), 0));
        this.tracker.entitySpawned(this.target(-20, 71));
        assertTrue(this.sent.isEmpty());
        this.tracker.removeEntity(guardian);
        this.tracker.entitySpawned(this.target(-21, 72));
        assertTrue(this.sent.isEmpty());
        final Entity replacement = this.tracker.addEntity(this.actor(EntityTypes26_3.GUARDIAN), false);
        assertEquals(0, this.value(this.update(replacement, ActorDataIds.TARGET, -22), 0));
        final Entity target = this.target(-22, 73);
        this.tracker.entitySpawned(target);
        assertEquals(target.javaId(), this.singleUpdate(replacement, 0));
    }

    @Test
    void releasesPendingReferencesDuringRespawnPreparation() {
        final Entity guardian = this.tracker.addEntity(this.actor(EntityTypes26_3.GUARDIAN), false);
        final Entity wolf = this.tracker.addEntity(new Entity(this.user, 11, 11, EntityTypes26_3.WOLF.identifier(), 6,
                UUID.randomUUID(), EntityTypes26_3.WOLF), false);
        final long pending = -231928233983L;
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, pending), 0));
        assertNull(this.value(this.update(wolf, ActorDataIds.OWNER, pending), 0));
        this.tracker.prepareForRespawn();
        this.tracker.entitySpawned(this.target(pending, 81));
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void sendsLateReferenceMetadataAfterTheProductionActorSpawnPacket() throws Exception {
        final Entity guardian = this.tracker.addEntity(this.actor(EntityTypes26_3.GUARDIAN), false);
        final long targetId = -231928233983L;
        assertEquals(0, this.value(this.update(guardian, ActorDataIds.TARGET, targetId), 0));
        this.spawnActor(targetId, EntityTypes26_3.END_CRYSTAL, new EntityData[0]);
        assertEquals(ClientboundPackets26_3.ADD_ENTITY, this.packetOrder.get(0));
        assertTrue(this.packetOrder.subList(1, this.packetOrder.size()).stream()
                .allMatch(type -> type == ClientboundPackets26_3.SET_ENTITY_DATA));
        final MetadataUpdate resolved = this.sent.get(0);
        assertEquals(guardian.javaId(), resolved.entityId());
        assertEquals(this.tracker.getEntityByUid(targetId).javaId(), this.value(resolved.data(), 0));
    }

    @Test
    void writesKnownOwnerSpawnDataAndPublishesAfterSpawningAcrossProjectileFamilies() throws Exception {
        final Entity target = this.target(-227633266687L, 141);
        this.user.get(ChannelStorage.class).addChannels(List.of(NativeProjectileOwnerMessage.CHANNEL));
        final EntityTypes26_3[] types = {EntityTypes26_3.SMALL_FIREBALL, EntityTypes26_3.ARROW, EntityTypes26_3.TRIDENT,
            EntityTypes26_3.FIREWORK_ROCKET, EntityTypes26_3.FISHING_BOBBER, EntityTypes26_3.WIND_CHARGE, EntityTypes26_3.SPLASH_POTION};
        for (final EntityTypes26_3 type : types) {
            this.packetOrder.clear();
            this.spawnActor(-100L - type.ordinal(), type,
                    new EntityData[]{new EntityData(ActorDataIds.OWNER.getValue(), EntityDataTypesBedrock.LONG, target.uniqueId())});
            final Spawn spawn = this.spawns.remove(0);
            assertEquals(target.javaId(), spawn.owner());
            assertEquals(ClientboundPackets26_3.ADD_ENTITY, this.packetOrder.get(0));
            final var owner = (NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0);
            assertEquals(spawn.uuid(), owner.uuid());
            assertEquals(spawn.id(), owner.entityId());
            assertEquals(target.javaUuid(), owner.owner().uuid());
            assertEquals(target.javaId(), owner.owner().entityId());
        }
    }

    @Test
    void resolvesLateProjectileOwnersAndRestoresTheirNewJavaIdentityAfterUnload() {
        this.user.get(ChannelStorage.class).addChannels(List.of(NativeProjectileOwnerMessage.CHANNEL));
        final Entity projectile = this.tracker.addEntity(this.actor(EntityTypes26_3.SNOWBALL), false);
        final long nativeOwner = -227633266687L;
        assertTrue(this.update(projectile, ActorDataIds.OWNER, nativeOwner).isEmpty());
        assertNull(((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner());
        final Entity late = this.target(nativeOwner, 71);
        this.tracker.entitySpawned(late);
        assertEquals(late.javaId(), ((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner().entityId());
        this.tracker.removeEntity(late);
        assertNull(((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner());
        assertEquals(nativeOwner, (long) projectile.entityData().get(ActorDataIds.OWNER).value());
        final Entity returned = this.target(nativeOwner, 72);
        this.tracker.entitySpawned(returned);
        final var restored = (NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0);
        assertEquals(returned.javaId(), restored.owner().entityId());
        assertEquals(returned.javaUuid(), restored.owner().uuid());
        this.tracker.entitySpawned(returned);
        assertTrue(this.owners.isEmpty());
        this.tracker.removeEntity(projectile);
        assertEquals(new NativeProjectileOwnerMessage.Remove(projectile.javaUuid()), this.owners.remove(0));
        this.tracker.removeEntity(returned);
        this.tracker.entitySpawned(this.target(nativeOwner, 73));
        assertTrue(this.owners.isEmpty());
    }

    @Test
    void snapshotsProjectileOwnershipForLateChannelRegistrationAndCancelsClearedBindings() {
        final Entity projectile = this.tracker.addEntity(this.actor(EntityTypes26_3.ARROW), false);
        final Entity first = this.target(-19L, 81);
        final Entity second = this.target(-20L, 82);
        assertTrue(this.update(projectile, ActorDataIds.OWNER, first.uniqueId()).isEmpty());
        assertTrue(this.owners.isEmpty());
        this.user.get(ChannelStorage.class).addChannels(List.of(NativeProjectileOwnerMessage.CHANNEL));
        this.tracker.references().sendProjectileSnapshots(this.user);
        assertEquals(first.javaId(), ((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner().entityId());
        this.update(projectile, ActorDataIds.OWNER, second.uniqueId());
        assertEquals(second.javaId(), ((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner().entityId());
        this.tracker.removeEntity(first);
        assertTrue(this.owners.isEmpty());
        this.update(projectile, ActorDataIds.OWNER, -1L);
        assertNull(((NativeProjectileOwnerMessage.SetOwner) this.owners.remove(0)).owner());
        this.tracker.removeEntity(second);
        this.tracker.entitySpawned(this.target(second.uniqueId(), 83));
        assertTrue(this.owners.isEmpty());
    }

    @Test
    void ignoresNonProjectileAndMalformedOwnerSpawnFieldsWithoutTruncatingValidIds() {
        final Entity target = this.target(Long.MIN_VALUE, 41);
        final var owner = new EntityData(ActorDataIds.OWNER.getValue(), EntityDataTypesBedrock.LONG, target.uniqueId());
        final Entity projectile = this.actor(EntityTypes26_3.ARROW);
        assertEquals(target.javaId(), this.tracker.references().projectileSpawnData(projectile, new EntityData[]{owner}));
        assertEquals(0, this.tracker.references().projectileSpawnData(this.actor(EntityTypes26_3.WOLF), new EntityData[]{owner}));
        assertEquals(0, this.tracker.references().projectileSpawnData(projectile, new EntityData[0]));
        assertEquals(0, this.tracker.references().projectileSpawnData(projectile,
                new EntityData[]{new EntityData(ActorDataIds.OWNER.getValue(), EntityDataTypesBedrock.FLOAT, 41F)}));
        assertEquals(0, this.tracker.references().projectileSpawnData(projectile,
                new EntityData[]{owner, new EntityData(ActorDataIds.OWNER.getValue(), EntityDataTypesBedrock.LONG, -1L)}));
        final Entity zeroUid = this.target(0L, 42);
        assertEquals(zeroUid.javaId(), this.tracker.references().projectileSpawnData(projectile,
                new EntityData[]{new EntityData(ActorDataIds.OWNER.getValue(), EntityDataTypesBedrock.LONG, 0L)}));
    }

    @Test
    void linksLeadsToHoldersThatSpawnLaterAndClearsThemWhileTheHolderIsUnloaded() {
        final Entity cow = this.tracker.addEntity(this.actor(EntityTypes26_3.COW), false);
        final long holderId = -231928233983L;
        assertTrue(this.update(cow, ActorDataIds.LEASH_HOLDER, holderId).isEmpty());
        assertEquals(new Link(cow.javaId(), 0), this.links.remove(0));
        final Entity late = this.target(holderId, 41);
        this.tracker.entitySpawned(late);
        assertEquals(new Link(cow.javaId(), 41), this.links.remove(0));
        this.tracker.removeEntity(late);
        assertEquals(new Link(cow.javaId(), 0), this.links.remove(0));
        assertEquals(holderId, (long) cow.entityData().get(ActorDataIds.LEASH_HOLDER).value());
        final Entity returned = this.target(holderId, 52);
        this.tracker.entitySpawned(returned);
        assertEquals(new Link(cow.javaId(), 52), this.links.remove(0));
        this.tracker.removeEntity(cow);
        this.tracker.removeEntity(returned);
        this.tracker.entitySpawned(this.target(holderId, 53));
        assertTrue(this.links.isEmpty());
        assertTrue(this.sent.isEmpty());
    }

    @Test
    void clearsLeadsForHolderZeroOrMinusOneAndSkipsUnchangedHolders() {
        final Entity knot = this.target(-7L, 61);
        final Entity cow = this.tracker.addEntity(this.actor(EntityTypes26_3.COW), false);
        this.update(cow, ActorDataIds.LEASH_HOLDER, -1L);
        assertTrue(this.links.isEmpty());
        this.update(cow, ActorDataIds.LEASH_HOLDER, knot.uniqueId());
        this.update(cow, ActorDataIds.LEASH_HOLDER, knot.uniqueId());
        assertEquals(List.of(new Link(cow.javaId(), 61)), this.links);
        this.links.clear();
        // The native client treats holder 0 like -1 (REA 0x140b95130).
        this.update(cow, ActorDataIds.LEASH_HOLDER, 0L);
        this.update(cow, ActorDataIds.LEASH_HOLDER, -1L);
        assertEquals(List.of(new Link(cow.javaId(), 0)), this.links);
    }

    @Test
    void linksLeadsOnlyForJavaLeashableActors() {
        final Entity holder = this.target(-7L, 61);
        final Entity boat = this.tracker.addEntity(this.actor(EntityTypes26_3.OAK_BOAT), false);
        this.update(boat, ActorDataIds.LEASH_HOLDER, holder.uniqueId());
        assertEquals(List.of(new Link(boat.javaId(), 61)), this.links);
        this.links.clear();
        this.update(this.tracker.addEntity(new Entity(this.user, 11, 11, EntityTypes26_3.ARMOR_STAND.identifier(), 6,
                UUID.randomUUID(), EntityTypes26_3.ARMOR_STAND), false), ActorDataIds.LEASH_HOLDER, holder.uniqueId());
        assertTrue(this.links.isEmpty());
    }

    @Test
    void leashDestroyedEventDropsTheLeadLikeTheNativeHolderSetter() throws Exception {
        final Entity holder = this.target(-7L, 61);
        final Entity cow = this.tracker.addEntity(this.actor(EntityTypes26_3.COW), false);
        final long leashed = 1L << ActorFlags.LEASHED.getValue();
        cow.updateEntityData(new EntityData[]{new EntityData(ActorDataIds.LEASH_HOLDER.getValue(), EntityDataTypesBedrock.LONG, holder.uniqueId())},
                new ArrayList<>());
        cow.entityData().put(ActorDataIds.RESERVED_0, new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, leashed | 1L));
        this.links.clear();
        final var input = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_LONG.write(input, cow.runtimeId());
            Types.UNSIGNED_BYTE.write(input, (short) ActorEvent.LEASH_DESTROYED.getValue());
            BedrockTypes.VAR_INT.write(input, 1);
            BedrockTypes.OPTIONAL_POSITION_3F.write(input, null);
            new TestProtocol().transform(Direction.CLIENTBOUND, State.PLAY, PacketWrapper.create(ClientboundBedrockPackets.ENTITY_EVENT, input, this.user));
            fail("The actor event has no Java packet of its own");
        } catch (final CancelException expected) {
            // The lead is cleared through an entity link packet.
        } finally {
            input.release();
        }
        assertEquals(List.of(new Link(cow.javaId(), 0)), this.links);
        assertEquals(-1L, (long) cow.entityData().get(ActorDataIds.LEASH_HOLDER).value());
        assertEquals(1L, (long) cow.entityData().get(ActorDataIds.RESERVED_0).value());
    }

    private void spawnActor(final long uniqueId, final EntityTypes26_3 type, final EntityData[] data) throws Exception {
        this.replaceMapping("bedrockToJavaEntities", Map.of(type.identifier(), type));
        final Field typeId = EntityTypes26_3.class.getDeclaredField("id");
        typeId.setAccessible(true);
        final int previousId = typeId.getInt(type);
        typeId.setInt(type, type.ordinal());
        final var input = Unpooled.buffer();
        try {
            BedrockTypes.VAR_LONG.write(input, uniqueId);
            BedrockTypes.UNSIGNED_VAR_LONG.write(input, 20L + type.ordinal());
            BedrockTypes.STRING.write(input, type.identifier());
            BedrockTypes.POSITION_3F.write(input, new Position3f(0F, 64F, 0F));
            BedrockTypes.POSITION_3F.write(input, new Position3f(0F, 0F, 0F));
            BedrockTypes.POSITION_3F.write(input, new Position3f(0F, 0F, 0F));
            BedrockTypes.FLOAT_LE.write(input, 0F);
            BedrockTypes.UNSIGNED_VAR_INT.write(input, 0);
            BedrockTypes.ENTITY_DATA_ARRAY.write(input, data);
            BedrockTypes.ENTITY_PROPERTIES.write(input, new EntityProperties(new Int2IntOpenHashMap(), new Int2ObjectOpenHashMap<>()));
            BedrockTypes.ENTITY_LINK_ARRAY.write(input, new EntityLink[0]);
            BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS.write(input, null);
            final TestProtocol protocol = new TestProtocol();
            try {
                protocol.transform(Direction.CLIENTBOUND, State.PLAY, PacketWrapper.create(ClientboundBedrockPackets.ADD_ENTITY, input, this.user));
            } catch (final CancelException expected) {
                // The handler sends the translated spawn itself.
            } catch (final Exception error) {
                throw new AssertionError(error.getCause() == null ? error : error.getCause());
            }
        } finally {
            input.release();
            typeId.setInt(type, previousId);
        }
    }

    private Object singleUpdate(final Entity source, final int index) {
        assertEquals(1, this.sent.size());
        final MetadataUpdate update = this.sent.remove(0);
        assertEquals(source.javaId(), update.entityId());
        return this.value(update.data(), index);
    }

    private Entity actor(final EntityTypes26_3 type) {
        return new Entity(this.user, 10, 10, type.identifier(), 5, UUID.randomUUID(), type);
    }

    private Entity target(final long id, final int javaId) {
        return this.tracker.addEntity(new Entity(this.user, id, javaId, EntityTypes26_3.PLAYER.identifier(), javaId,
                UUID.randomUUID(), EntityTypes26_3.PLAYER), false);
    }

    private List<EntityData> update(final Entity actor, final ActorDataIds field, final long value) {
        final List<EntityData> result = new ArrayList<>();
        actor.updateEntityData(new EntityData[]{new EntityData(field.getValue(), EntityDataTypesBedrock.LONG, value)}, result);
        return result;
    }

    private Object value(final List<EntityData> data, final int index) {
        assertEquals(1, data.size());
        assertEquals(index, data.get(0).id());
        final var buffer = Unpooled.buffer();
        try {
            VersionedTypes.V26_3.entityDataList.write(buffer, data);
            final List<EntityData> decoded = VersionedTypes.V26_3.entityDataList.read(buffer);
            assertEquals(0, buffer.readableBytes());
            assertEquals(data, decoded);
            return decoded.get(0).value();
        } finally {
            buffer.release();
        }
    }

    private void replaceMapping(final String name, final Object value) throws Exception {
        final Field field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(name);
        field.setAccessible(true);
        this.previousMappings.putIfAbsent(field, field.get(BedrockProtocol.MAPPINGS));
        field.set(BedrockProtocol.MAPPINGS, value);
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            EntityPackets.register(this);
        }
    }

    private record Spawn(int id, UUID uuid, int owner) {
    }

    private record Link(int source, int holder) {
    }

    private record MetadataUpdate(int entityId, List<EntityData> data) {
    }

}
