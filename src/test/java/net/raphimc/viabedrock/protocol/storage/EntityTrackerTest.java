/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ActorLinkType;
import net.raphimc.viabedrock.protocol.model.EntityLink;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class EntityTrackerTest {

    @Test
    void removesDespawnedPassengersFromVehicles() {
        final UserConnection user = user();
        final EntityTracker tracker = new EntityTracker(user);
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity removed = tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity remaining = tracker.addEntity(12, 102, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        vehicle.addPassenger(removed.uniqueId());
        vehicle.addPassenger(remaining.uniqueId());

        tracker.removeEntity(removed);

        assertEquals(List.of(remaining.uniqueId()), vehicle.passengers());
        assertEquals(List.of(remaining), tracker.getTrackedPassengers(vehicle));
    }

    @Test
    void unlinkRemovesStaleUniqueIdWithoutLivePassenger() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity remaining = tracker.addEntity(12, 102, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        vehicle.addPassenger(11);
        vehicle.addPassenger(remaining.uniqueId());

        tracker.applyEntityLink(link(vehicle.uniqueId(), 11, ActorLinkType.None));

        assertEquals(List.of(remaining.uniqueId()), vehicle.passengers());
        assertEquals(List.of(remaining), tracker.getTrackedPassengers(vehicle));
        assertEquals(List.of(vehicle), tracker.drainPassengerUpdates());
    }

    @Test
    void prunesUnknownPassengersBeforeEncodingPassengers() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity passenger = tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        vehicle.addPassenger(99);
        vehicle.addPassenger(passenger.uniqueId());

        assertEquals(List.of(passenger), tracker.getTrackedPassengers(vehicle));
        assertEquals(List.of(passenger.uniqueId()), vehicle.passengers());
    }

    @Test
    void removingVehicleClearsLocalMountState() {
        final UserConnection user = user();
        final EntityTracker tracker = new EntityTracker(user);
        final ClientPlayerEntity player = new ClientPlayerEntity(user, 1, UUID.randomUUID(), new PlayerAbilities(1, (byte) 0, (byte) 0));
        tracker.addEntity(player, false);
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        vehicle.setPosition(new Position3f(12F, 64F, 8F));
        player.setPosition(new Position3f(0F, 65.62001F, 0F));
        player.setMountEntityRuntimeId(vehicle.runtimeId());
        vehicle.addPassenger(player.uniqueId());

        tracker.removeEntity(vehicle);

        assertEquals(-1, player.mountEntityRuntimeId());
        assertEquals(new Position3f(12F, 65.62001F, 8F), player.position());
        assertSame(player, tracker.getEntityByUid(player.uniqueId()));
    }

    @Test
    void nonPlayerRidersRetainTheirArrivalOrder() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        tracker.addEntity(12, 102, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);

        tracker.applyEntityLink(link(10, 11, ActorLinkType.Passenger));
        tracker.applyEntityLink(link(10, 12, ActorLinkType.Riding));
        tracker.applyEntityLink(link(10, 12, ActorLinkType.Riding));

        assertEquals(List.of(11L, 12L), vehicle.passengers());
    }

    @Test
    void linksReceivedWithSpawnSurviveUntilBothEntitiesExist() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);

        tracker.applyEntityLink(link(10, 11, ActorLinkType.Riding));
        final Entity passenger = tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);

        assertEquals(vehicle.runtimeId(), passenger.mountEntityRuntimeId());
        assertEquals(List.of(11L), vehicle.passengers());
        tracker.applyEntityLink(link(10, 11, ActorLinkType.None));
        assertEquals(List.of(), vehicle.passengers());
        assertEquals(-1, passenger.mountEntityRuntimeId());
    }

    @Test
    void movingRemotePassengerClearsPreviousVehicleAndDespawnedMount() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity first = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity second = tracker.addEntity(20, 200, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity passenger = tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        tracker.applyEntityLink(link(10, 11, ActorLinkType.Riding));
        tracker.applyEntityLink(link(20, 11, ActorLinkType.Riding));
        tracker.applyEntityLink(link(10, 11, ActorLinkType.None));
        assertEquals(List.of(), first.passengers());
        assertEquals(second.runtimeId(), passenger.mountEntityRuntimeId());
        tracker.removeEntity(second);
        assertEquals(-1, passenger.mountEntityRuntimeId());
    }

    @Test
    void staleVehicleUnlinkCannotTeleportPlayerOffReplacementMount() {
        final UserConnection user = user();
        final EntityTracker tracker = new EntityTracker(user);
        final int[] corrections = {0};
        final ClientPlayerEntity player = new ClientPlayerEntity(user, 1, UUID.randomUUID(),
                new PlayerAbilities(1, (byte) 0, (byte) 0)) {
            @Override
            public void scheduleDismountPositionCorrection() {
                corrections[0]++;
            }
        };
        tracker.addEntity(player, false);
        final Entity first = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        final Entity second = tracker.addEntity(20, 200, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        second.setPosition(new Position3f(12F, 64F, 8F));
        final Position3f position = new Position3f(3F, 75F, 4F);
        player.setPosition(position);
        tracker.applyEntityLink(link(first.uniqueId(), player.uniqueId(), ActorLinkType.Riding));
        tracker.applyEntityLink(link(second.uniqueId(), player.uniqueId(), ActorLinkType.Riding));
        tracker.drainPassengerUpdates();

        tracker.applyEntityLink(link(first.uniqueId(), player.uniqueId(), ActorLinkType.None));

        assertEquals(second.runtimeId(), player.mountEntityRuntimeId());
        assertEquals(position, player.position());
        assertEquals(0, corrections[0]);
        assertEquals(List.of(), tracker.drainPassengerUpdates());

        tracker.applyEntityLink(link(second.uniqueId(), player.uniqueId(), ActorLinkType.None));
        tracker.applyEntityLink(link(second.uniqueId(), player.uniqueId(), ActorLinkType.None));
        assertEquals(-1, player.mountEntityRuntimeId());
        assertEquals(1, corrections[0]);
        assertEquals(List.of(), second.passengers());
    }

    @Test
    void repeatedRiderLinkPreservesExistingSeatOwnership() {
        final UserConnection user = user();
        final EntityTracker tracker = new EntityTracker(user);
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        final Entity first = actor(tracker, user, 11, false);
        final Entity second = actor(tracker, user, 12, true);
        vehicle.addPassenger(first.uniqueId());
        vehicle.addPassenger(second.uniqueId());
        first.setMountEntityRuntimeId(vehicle.runtimeId());
        second.setMountEntityRuntimeId(vehicle.runtimeId());

        tracker.applyEntityLink(link(10, 12, ActorLinkType.Riding));

        assertEquals(List.of(first.uniqueId(), second.uniqueId()), vehicle.passengers());
        assertEquals(vehicle.runtimeId(), first.mountEntityRuntimeId());
        assertEquals(vehicle.runtimeId(), second.mountEntityRuntimeId());
        assertEquals(List.of(), tracker.drainPassengerUpdates());
    }

    @Test
    void unknownRoleCannotCreateOrReplacePendingMembership() {
        final EntityTracker tracker = new EntityTracker(user());
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        tracker.applyEntityLink(link(10, 11, ActorLinkType.Riding));
        tracker.applyEntityLink(link(10, 11, null));
        tracker.applyEntityLink(link(10, 12, null));

        final Entity rider = tracker.addEntity(11, 101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        final Entity unrelated = tracker.addEntity(12, 102, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        tracker.drainPassengerUpdates();
        tracker.applyEntityLink(link(10, 12, null));

        assertEquals(List.of(rider.uniqueId()), vehicle.passengers());
        assertEquals(vehicle.runtimeId(), rider.mountEntityRuntimeId());
        assertEquals(-1, unrelated.mountEntityRuntimeId());
        assertEquals(List.of(), tracker.drainPassengerUpdates());
    }

    @Test
    void matchesNativeResolvedMembershipDecisions() throws IOException {
        final String fixture = System.getenv("STACKANVIL_NATIVE_ENTITY_LINKS");
        assumeTrue(fixture != null);
        final List<String> cases = Files.readAllLines(Path.of(fixture));
        int compared = 0;
        for (final String line : cases.subList(1, cases.size())) {
            final String[] sample = line.split("\t");
            final EntityTracker tracker = new EntityTracker(user());
            final Entity vehicle = tracker.addEntity(101, 1001, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
            final Entity passenger = tracker.addEntity(202, 2002, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
            final boolean member = Integer.parseInt(sample[0]) != 0;
            if (member) {
                vehicle.addPassenger(passenger.uniqueId());
                passenger.setMountEntityRuntimeId(vehicle.runtimeId());
            }
            final boolean added = Integer.parseInt(sample[4]) != 0;
            final boolean removed = Integer.parseInt(sample[5]) != 0;

            tracker.applyEntityLink(new EntityLink(vehicle.uniqueId(), passenger.uniqueId(),
                    ActorLinkType.getByValue(Integer.parseInt(sample[1])), Integer.parseInt(sample[2]) != 0,
                    Integer.parseInt(sample[3]) != 0, 1.25F));

            final boolean retained = added || member && !removed;
            assertEquals(retained ? List.of(passenger.uniqueId()) : List.of(), vehicle.passengers());
            assertEquals(retained ? vehicle.runtimeId() : -1, passenger.mountEntityRuntimeId());
            assertEquals(added || removed ? List.of(vehicle) : List.of(), tracker.drainPassengerUpdates());
            compared++;
        }
        assertEquals(40, compared);
    }

    @Test
    void playerPrecedesNonPlayerWithoutReplacingAnExistingPlayer() {
        final UserConnection user = user();
        final EntityTracker tracker = new EntityTracker(user);
        final Entity vehicle = tracker.addEntity(10, 100, EntityTypes26_3.OAK_BOAT.identifier(), EntityTypes26_3.OAK_BOAT);
        actor(tracker, user, 11, false);
        actor(tracker, user, 12, true);
        actor(tracker, user, 13, true);
        tracker.applyEntityLink(link(10, 11, ActorLinkType.Passenger));
        tracker.applyEntityLink(link(10, 12, ActorLinkType.Passenger));
        assertEquals(List.of(12L, 11L), vehicle.passengers());

        tracker.applyEntityLink(link(10, 13, ActorLinkType.Riding));

        assertEquals(List.of(12L, 11L, 13L), vehicle.passengers());
    }

    @Test
    void selfMountCannotBecomePendingOrResolvedMembership() {
        final EntityTracker tracker = new EntityTracker(user());
        tracker.applyEntityLink(link(10, 10, ActorLinkType.Riding));
        final Entity actor = tracker.addEntity(10, 100, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
        tracker.applyEntityLink(link(10, 10, ActorLinkType.Passenger));

        assertEquals(List.of(), actor.passengers());
        assertEquals(-1, actor.mountEntityRuntimeId());
        assertEquals(List.of(), tracker.drainPassengerUpdates());
    }

    @Test
    void matchesNativeSeatInsertionsForBothLinkRoles() throws IOException {
        final String fixture = System.getenv("STACKANVIL_NATIVE_SEAT_INSERTIONS");
        assumeTrue(fixture != null);
        final List<String> cases = Files.readAllLines(Path.of(fixture));
        int compared = 0;
        for (final String line : cases.subList(1, cases.size())) {
            final String[] sample = line.split("\t");
            for (final ActorLinkType role : List.of(ActorLinkType.Riding, ActorLinkType.Passenger)) {
                final UserConnection user = user();
                final EntityTracker tracker = new EntityTracker(user);
                final Entity vehicle = tracker.addEntity(101, 1101, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
                final Entity passenger = actor(tracker, user, 202, Integer.parseInt(sample[0]) != 0);
                final List<Long> expected = new ArrayList<>();
                for (int i = 0; i < Integer.parseInt(sample[3]); i++) {
                    final long id = 203L + i;
                    expected.add(id);
                    if (Integer.parseInt(sample[2]) != 0) {
                        actor(tracker, user, id, i == 0 && Integer.parseInt(sample[1]) != 0);
                    }
                    vehicle.addPassenger(id);
                }
                expected.add(Integer.parseInt(sample[4]), passenger.uniqueId());

                tracker.applyEntityLink(link(vehicle.uniqueId(), passenger.uniqueId(), role));

                assertEquals(expected, vehicle.passengers());
                assertEquals(vehicle.runtimeId(), passenger.mountEntityRuntimeId());
                assertEquals(List.of(vehicle), tracker.drainPassengerUpdates());
                compared++;
            }
        }
        assertEquals(448, compared);
    }

    private static Entity actor(final EntityTracker tracker, final UserConnection user, final long id, final boolean player) {
        return player ? tracker.addEntity(new PlayerEntity(user, id + 1000, tracker.getNextJavaEntityId(), UUID.randomUUID(),
                new PlayerAbilities(id, (byte) 0, (byte) 0)), false)
                : tracker.addEntity(id, id + 1000, EntityTypes26_3.PIG.identifier(), EntityTypes26_3.PIG);
    }

    private static EntityLink link(final long vehicle, final long passenger, final ActorLinkType type) {
        return new EntityLink(vehicle, passenger, type, false, false, 0F);
    }

    private static UserConnection user() {
        return (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
    }

}
