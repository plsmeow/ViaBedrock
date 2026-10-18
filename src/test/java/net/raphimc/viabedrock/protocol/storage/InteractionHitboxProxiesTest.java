/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.Vector3d;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.api.model.NativeActorHitboxes;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.NativeActorPickingMessage;
import net.raphimc.viabedrock.api.model.NativeActorAttack;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.BoatEntity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

class InteractionHitboxProxiesTest {

    @Test
    void movesEveryPartWithoutReplacingAliasIdentityAndRemovesStaleTargets() {
        final var ids = new AtomicInteger(100);
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var proxies = new InteractionHitboxProxies(ids::getAndIncrement, changes::add);
        final var first = box(Position3f.ZERO, new Position3f(1F, 2F, 1F));
        final var second = box(new Position3f(3F, 1F, 0F), new Position3f(2F, 2F, 2F));
        proxies.update(7, Position3f.ZERO, List.of(first));
        assertTrue(changes.isEmpty());
        proxies.spawn(7, new Position3f(10F, 20F, 30F), List.of(first, second));
        assertEquals(2, changes.size());
        final var original = proxies.alias(100);
        assertEquals(new Position3f(10F, 19F, 30F), original.position());
        assertEquals(new Position3f(13F, 20F, 30F), proxies.alias(101).position());
        changes.clear();
        proxies.update(7, new Position3f(11F, 22F, 33F), List.of(first, second));
        assertEquals(2, changes.size());
        assertEquals(original.uuid(), proxies.alias(100).uuid());
        assertEquals(new Position3f(11F, 21F, 33F), proxies.alias(100).position());
        proxies.update(7, new Position3f(11F, 22F, 33F), List.of(first));
        assertNull(proxies.alias(101));
        assertInstanceOf(InteractionHitboxProxies.Remove.class, changes.getLast());
        proxies.remove(7);
        assertNull(proxies.alias(100));
        final int count = changes.size();
        proxies.remove(7);
        assertEquals(count, changes.size());
    }

    @Test
    void emptyMetadataFallsBackAndLaterBoxesGetFreshAliases() {
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var ids = new AtomicInteger(10);
        final var proxies = new InteractionHitboxProxies(ids::getAndIncrement, changes::add);
        final var box = box(Position3f.ZERO, new Position3f(1F, 2F, 1F));
        proxies.spawn(1, Position3f.ZERO, List.of(box));
        proxies.update(1, Position3f.ZERO, List.of());
        assertNull(proxies.alias(10));
        proxies.update(1, Position3f.ZERO, List.of(box));
        assertNotNull(proxies.alias(11));
        assertEquals(3, changes.size());
        proxies.update(1, Position3f.ZERO, List.of(box));
        assertEquals(3, changes.size());
    }

    @Test
    void nonemptyDegenerateBoxesStillOwnPickingTargets() {
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var proxies = new InteractionHitboxProxies(() -> 10, changes::add);
        proxies.spawn(7, Position3f.ZERO, List.of(box(Position3f.ZERO, Position3f.ZERO)));
        assertEquals(1, changes.size());
        assertNotNull(proxies.alias(10));
        assertEquals(Position3f.ZERO, proxies.alias(10).box().dimensions());
        proxies.update(7, Position3f.ZERO, List.of());
        assertNull(proxies.alias(10));
    }

    @Test
    void reusesOwnerOnlyAfterRemovingAllPriorAliasTargets() {
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var ids = new AtomicInteger(10);
        final var proxies = new InteractionHitboxProxies(ids::getAndIncrement, changes::add);
        proxies.spawn(1, Position3f.ZERO, List.of(box(Position3f.ZERO, new Position3f(1F, 2F, 1F))));
        proxies.spawn(1, Position3f.ZERO, List.of(box(Position3f.ZERO, new Position3f(2F, 3F, 2F))));
        assertNull(proxies.alias(10));
        assertNotNull(proxies.alias(11));
        assertInstanceOf(InteractionHitboxProxies.Remove.class, changes.get(1));
    }

    @Test
    void productionTrackerRoutesAliasToNativeOwnerAndUsesClickedProxyOrigin() throws Exception {
        final var holder = new AtomicReference<EntityTracker>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) ->
                        method.getName().equals("get") && args[0] == EntityTracker.class ? holder.get() : null);
        final var tracker = new EntityTracker(user);
        holder.set(tracker);
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var proxies = new InteractionHitboxProxies(tracker::getNextJavaEntityId, changes::add);
        final var field = EntityTracker.class.getDeclaredField("pickingHitboxes");
        field.setAccessible(true);
        field.set(tracker, proxies);
        final var actor = tracker.addEntity(7, 42, null, EntityTypes26_3.INTERACTION);
        actor.setPosition(new Position3f(10F, 20F, 30F));
        proxies.spawn(actor.uniqueId(), actor.position(), List.of(box(new Position3f(3F, 1F, -2F), new Position3f(1F, 2F, 1F))));
        final var alias = ((InteractionHitboxProxies.Spawn) changes.getFirst()).proxy();
        assertSame(actor, tracker.getEntityByJid(alias.javaId()));
        assertEquals(42, tracker.getEntityByJid(alias.javaId()).runtimeId());
        final var relative = new Vector3d(.25D, .5D, -.25D);
        assertEquals(new Position3f(13.25F, 20.5F, 27.75F), tracker.interactionClickPosition(alias.javaId(), relative));
        assertEquals(new Position3f(10.25F, 20.5F, 29.75F), tracker.interactionClickPosition(actor.javaId(), relative));
        assertEquals(new Position3f(10F, 20F, 30F), actor.position());
        tracker.removeEntity(actor);
        assertNull(tracker.getEntityByJid(alias.javaId()));
        assertNull(proxies.alias(alias.javaId()));
    }

    @Test
    void ordinaryBoatHitUsesTheDisplayedHullOriginAfterMovement() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final var tracker = new EntityTracker(user);
        final var boat = tracker.addEntity(new BoatEntity(user, 7, 42, "minecraft:boat",
                tracker.getNextJavaEntityId(), UUID.randomUUID(), EntityTypes26_3.OAK_BOAT), false);
        boat.setPosition(new Position3f(-497.5F, 64.375F, -113.5F));
        final var relative = new Vector3d(0D, .5625D, -.125D);
        assertEquals(new Position3f(-497.5F, 64.5625F, -113.625F), tracker.interactionClickPosition(boat.javaId(), relative));
        boat.setPosition(new Position3f(-493.5F, 65.375F, -110.5F));
        assertEquals(new Position3f(-493.5F, 65.5625F, -110.625F), tracker.interactionClickPosition(boat.javaId(), relative));
    }

    @Test
    void ordinaryPlayerHitUsesFeetInsteadOfTheBedrockEyeOrigin() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final var tracker = new EntityTracker(user);
        final var player = tracker.addEntity(new PlayerEntity(user, 42, tracker.getNextJavaEntityId(), UUID.randomUUID(),
                new PlayerAbilities(7, (byte) 0, (byte) 0, new HashMap<>())), false);
        player.setPosition(new Position3f(10F, 65.62001F, 30F));
        assertEquals(new Position3f(10.25F, 65F, 29.75F),
                tracker.interactionClickPosition(player.javaId(), new Vector3d(.25D, 1D, -.25D)));
    }

    @Test
    void productionSparseMetadataSpawnMovementEmptyRestoreAndRemovalKeepAliasesConsistent() throws Exception {
        final var holder = new AtomicReference<EntityTracker>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) ->
                        method.getName().equals("get") && args[0] == EntityTracker.class ? holder.get() : null);
        final var tracker = new EntityTracker(user);
        holder.set(tracker);
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var proxies = new InteractionHitboxProxies(tracker::getNextJavaEntityId, changes::add);
        final var proxyField = EntityTracker.class.getDeclaredField("pickingHitboxes");
        proxyField.setAccessible(true);
        proxyField.set(tracker, proxies);
        final var typesField = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("bedrockEntityDataTypes");
        typesField.setAccessible(true);
        final Object previousTypes = typesField.get(BedrockProtocol.MAPPINGS);
        try {
            typesField.set(BedrockProtocol.MAPPINGS, Map.of());
            final var actor = tracker.addEntity(7, 42, null, EntityTypes26_3.INTERACTION);
            actor.setPosition(Position3f.ZERO);
            final CompoundTag box = new CompoundTag();
            box.putFloat("MinX", -.5F);
            box.putFloat("MinZ", -.5F);
            box.putFloat("MaxX", .5F);
            box.putFloat("MaxY", 2F);
            box.putFloat("MaxZ", .5F);
            final CompoundTag tag = new CompoundTag();
            tag.put("Hitboxes", new ListTag<>(List.of(box)));
            final var metadata = new EntityData(118, EntityDataTypesBedrock.TAG, tag);
            final List<EntityData> translated = new ArrayList<>();
            actor.updateEntityData(new EntityData[]{metadata}, translated);
            assertTrue(translated.isEmpty());
            assertTrue(changes.isEmpty());
            tracker.entitySpawned(actor);
            final var alias = ((InteractionHitboxProxies.Spawn) changes.getFirst()).proxy();
            assertEquals(2F, alias.box().dimensions().y());
            actor.setPosition(new Position3f(10F, 20F, 30F));
            assertEquals(new Position3f(10F, 19F, 30F), proxies.alias(alias.javaId()).position());
            actor.updateEntityData(new EntityData[]{new EntityData(118, EntityDataTypesBedrock.TAG, new CompoundTag())}, translated);
            assertNull(tracker.getEntityByJid(alias.javaId()));
            actor.updateEntityData(new EntityData[]{metadata}, translated);
            final var replacement = ((InteractionHitboxProxies.Spawn) changes.getLast()).proxy();
            assertNotEquals(alias.uuid(), replacement.uuid());
            tracker.removeEntity(actor);
            assertNull(proxies.alias(replacement.javaId()));
            assertTrue(proxies.parts(actor.uniqueId()).isEmpty());
        } finally {
            typesField.set(BedrockProtocol.MAPPINGS, previousTypes);
        }
    }

    @Test
    void localPlayerNeverCreatesSelfPickingAliases() throws Exception {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final var tracker = new EntityTracker(user);
        final List<InteractionHitboxProxies.Change> changes = new ArrayList<>();
        final var proxies = new InteractionHitboxProxies(tracker::getNextJavaEntityId, changes::add);
        final var field = EntityTracker.class.getDeclaredField("pickingHitboxes");
        field.setAccessible(true);
        field.set(tracker, proxies);
        final var player = new ClientPlayerEntity(user, 42, UUID.randomUUID(), new PlayerAbilities(7, (byte) 0, (byte) 0, new HashMap<>()));
        tracker.entitySpawned(player);
        assertTrue(changes.isEmpty());
        assertTrue(proxies.parts(player.uniqueId()).isEmpty());
    }

    @Test
    void exactGeometryPublicationRequiresBothCapabilitiesAndCompletedPlayJoin() throws Exception {
        final var state = new AtomicReference<>(State.PLAY);
        final var protocolInfoType = UserConnection.class.getMethod("getProtocolInfo").getReturnType();
        final Object protocolInfo = Proxy.newProxyInstance(protocolInfoType.getClassLoader(), new Class<?>[]{protocolInfoType},
                (proxy, method, args) -> method.getName().equals("getServerState") ? state.get() : null);
        final var channels = new ChannelStorage();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getProtocolInfo" -> protocolInfo;
                    case "has" -> args[0] == ChannelStorage.class;
                    case "get" -> args[0] == ChannelStorage.class ? channels : null;
                    default -> null;
                });
        final var tracker = new EntityTracker(user);
        final var joined = EntityTracker.class.getDeclaredField("nativeActorsJoined");
        joined.setAccessible(true);
        joined.setBoolean(tracker, true);
        final var available = EntityTracker.class.getDeclaredMethod("nativePickingAvailable");
        available.setAccessible(true);
        assertEquals(false, available.invoke(tracker));
        channels.addChannels(List.of(NativeActorMessage.CHANNEL));
        assertEquals(false, available.invoke(tracker));
        channels.addChannels(List.of(NativeActorPickingMessage.CHANNEL));
        assertEquals(true, available.invoke(tracker));
        final var registrations = new AtomicInteger();
        final PacketWrapper registration = new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user) {
            @Override
            public void send(final Class<? extends Protocol> protocol, final boolean skipCurrentPipeline) {
                registrations.incrementAndGet();
            }
        };
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(registration);
            tracker.sendNativePickingSnapshots();
            assertEquals(1, registrations.get());
            assertEquals("minecraft:register", registration.get(Types.STRING, 0));
            assertArrayEquals(NativeActorAttack.CHANNEL.getBytes(StandardCharsets.UTF_8), registration.get(Types.REMAINING_BYTES, 0));
            tracker.sendNativePickingSnapshots();
            assertEquals(1, registrations.get());
        }
        final var boat = new BoatEntity(null, 7, 42, "minecraft:boat", 9, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        assertTrue(tracker.resolvedPickingHitboxes(boat).isEmpty());
        boat.entityData().put(ActorDataIds.RESERVED_053, new EntityData(53, EntityDataTypesBedrock.FLOAT, 1.4F));
        boat.entityData().put(ActorDataIds.RESERVED_054, new EntityData(54, EntityDataTypesBedrock.FLOAT, .455F));
        final var physical = boat.boundingBoxDimensions();
        assertEquals(1, tracker.resolvedPickingHitboxes(boat).size());
        assertEquals(physical, boat.boundingBoxDimensions());
        final CompoundTag authored = new CompoundTag();
        final CompoundTag part = new CompoundTag();
        part.putFloat("MaxX", 1F);
        part.putFloat("MaxY", 2F);
        part.putFloat("MaxZ", 3F);
        authored.put("Hitboxes", new ListTag<>(List.of(part)));
        boat.entityData().put(ActorDataIds.HITBOX, new EntityData(118, EntityDataTypesBedrock.TAG, authored));
        assertEquals(boat.pickingHitboxes(), tracker.resolvedPickingHitboxes(boat));
        boat.entityData().remove(ActorDataIds.HITBOX);
        channels.removeChannels(List.of(NativeActorPickingMessage.CHANNEL));
        assertTrue(tracker.resolvedPickingHitboxes(boat).isEmpty());
        channels.addChannels(List.of(NativeActorPickingMessage.CHANNEL));
        final var current = new ChannelStorage();
        current.addChannels(List.of(NativeActorMessage.CURRENT_CHANNEL, NativeActorPickingMessage.CHANNEL));
        final UserConnection currentUser = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getProtocolInfo" -> protocolInfo;
                    case "has" -> args[0] == ChannelStorage.class;
                    case "get" -> args[0] == ChannelStorage.class ? current : null;
                    default -> null;
                });
        final var currentTracker = new EntityTracker(currentUser);
        joined.setBoolean(currentTracker, true);
        assertEquals(true, available.invoke(currentTracker));
        current.removeChannels(List.of(NativeActorMessage.CURRENT_CHANNEL));
        assertEquals(false, available.invoke(currentTracker));
        current.addChannels(List.of(NativeActorMessage.QUERY_CHANNEL));
        assertEquals(true, available.invoke(currentTracker));
        current.removeChannels(List.of(NativeActorMessage.QUERY_CHANNEL));
        assertEquals(false, available.invoke(currentTracker));
        current.addChannels(List.of(NativeActorMessage.CURRENT_CHANNEL));
        state.set(State.LOGIN);
        assertEquals(false, available.invoke(tracker));
        assertEquals(false, available.invoke(currentTracker));
        state.set(State.PLAY);
        joined.setBoolean(tracker, false);
        assertEquals(false, available.invoke(tracker));
    }

    @Test
    void nativeAttackRequiresTheCurrentPublishedOwnerAndLifetimeForBothOwnersAndAliases() throws Exception {
        final var protocolInfoType = UserConnection.class.getMethod("getProtocolInfo").getReturnType();
        final Object protocolInfo = Proxy.newProxyInstance(protocolInfoType.getClassLoader(), new Class<?>[]{protocolInfoType},
                (proxy, method, args) -> method.getName().equals("getServerState") ? State.PLAY : null);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(NativeActorMessage.CHANNEL, NativeActorPickingMessage.CHANNEL));
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getProtocolInfo" -> protocolInfo;
                    case "has" -> args[0] == ChannelStorage.class;
                    case "get" -> args[0] == ChannelStorage.class ? channels : null;
                    default -> null;
                });
        final var tracker = new EntityTracker(user);
        for (String field : List.of("nativeActorsJoined", "nativeAttackAdvertised")) {
            final var flag = EntityTracker.class.getDeclaredField(field);
            flag.setAccessible(true);
            flag.setBoolean(tracker, true);
        }
        final var boat = tracker.addEntity(new BoatEntity(user, 7, 42, "minecraft:boat",
                tracker.getNextJavaEntityId(), UUID.randomUUID(), EntityTypes26_3.OAK_BOAT), false);
        final UUID lifetime = UUID.randomUUID();
        final var publishedField = EntityTracker.class.getDeclaredField("publishedPicking");
        publishedField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final var published = (Map<Long, NativeActorPickingMessage.Snapshot>) publishedField.get(tracker);
        published.put(boat.uniqueId(), new NativeActorPickingMessage.Snapshot(boat.javaUuid(), lifetime, 0F, List.of()));
        final var attack = new NativeActorAttack(boat.javaId(), boat.javaUuid(), lifetime, new Position3f(10F, 20F, 30F));
        assertSame(boat, tracker.nativeAttackTarget(attack));
        assertNull(tracker.nativeAttackTarget(new NativeActorAttack(boat.javaId(), UUID.randomUUID(), lifetime, attack.position())));
        assertNull(tracker.nativeAttackTarget(new NativeActorAttack(boat.javaId(), boat.javaUuid(), UUID.randomUUID(), attack.position())));
        final var proxies = new InteractionHitboxProxies(tracker::getNextJavaEntityId, change -> { });
        final var proxiesField = EntityTracker.class.getDeclaredField("pickingHitboxes");
        proxiesField.setAccessible(true);
        proxiesField.set(tracker, proxies);
        proxies.spawn(boat.uniqueId(), Position3f.ZERO, List.of(box(Position3f.ZERO, new Position3f(1F, 2F, 1F))));
        final int alias = proxies.parts(boat.uniqueId()).getFirst().javaId();
        final var aliasAttack = new NativeActorAttack(alias, boat.javaUuid(), lifetime, attack.position());
        assertSame(boat, tracker.nativeAttackTarget(aliasAttack));
        proxies.remove(boat.uniqueId());
        assertNull(tracker.nativeAttackTarget(aliasAttack));
        published.remove(boat.uniqueId());
        assertNull(tracker.nativeAttackTarget(attack));
        published.put(boat.uniqueId(), new NativeActorPickingMessage.Snapshot(boat.javaUuid(), lifetime, 0F, List.of()));
        channels.removeChannels(List.of(NativeActorPickingMessage.CHANNEL));
        assertNull(tracker.nativeAttackTarget(attack));
    }

    private static NativeActorHitboxes.Box box(final Position3f pivot, final Position3f dimensions) {
        return new NativeActorHitboxes.Box(pivot, Position3f.ZERO, dimensions);
    }

}
