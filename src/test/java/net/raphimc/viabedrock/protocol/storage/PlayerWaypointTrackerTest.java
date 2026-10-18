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

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.LocatorBarSnapshot;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.IconSize;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.WorldPosition;
import net.raphimc.viabedrock.protocol.model.LocatorBarUpdate;
import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerWaypointTrackerTest {

    private static final UUID GROUP = UUID.randomUUID();
    private static final UUID PLAYER = UUID.randomUUID();
    private static final long ACTOR = -287762808818L;

    @Test
    void dropsLocatorPacketsBeforeTheLocalPlayerExists() {
        final Recorder output = new Recorder();
        final PlayerWaypointTracker tracker = new PlayerWaypointTracker(null, output);
        tracker.applyLocatorUpdates(new LocatorBarUpdate[]{group(LocatorBarUpdate.ADD, true)});
        tracker.markJoined();

        assertTrue(tracker.snapshot().waypoints().isEmpty());
        assertTrue(output.snapshots.isEmpty());
        tracker.applyLocatorUpdates(new LocatorBarUpdate[]{group(LocatorBarUpdate.ADD, true)});
        assertEquals(1, output.snapshots.size());
        assertTrue(output.snapshots.getFirst().waypoints().containsKey(GROUP));
    }

    @Test
    void showsPlayerLocationOnlyWhileItsActorHasVisibleGroup() {
        final Recorder output = new Recorder();
        final PlayerWaypointTracker tracker = new PlayerWaypointTracker(null, output);
        tracker.markJoined();
        tracker.update(PLAYER, ACTOR, new Position3f(-8.5F, 64F, 200.25F));
        assertTrue(output.waypoints.isEmpty());

        tracker.applyLocatorUpdates(new LocatorBarUpdate[]{group(LocatorBarUpdate.ADD, true)});
        tracker.update(PLAYER, ACTOR, new Position3f(1F, 65F, 2F));
        tracker.applyLocatorUpdates(new LocatorBarUpdate[]{group(LocatorBarUpdate.UPDATE, false)});
        tracker.applyLocatorUpdates(new LocatorBarUpdate[]{group(LocatorBarUpdate.UPDATE, true)});
        tracker.remove(PLAYER);
        assertEquals(List.of(
            new Waypoint(0, new BlockPosition(-9, 64, 200)),
            new Waypoint(2, new BlockPosition(1, 65, 2)),
            new Waypoint(1, null),
            new Waypoint(0, new BlockPosition(1, 65, 2)),
            new Waypoint(1, null)
        ), output.waypoints);
    }

    @Test
    void encodesPlayerPositionAndHideAsJavaWaypoints() throws Exception {
        final UUID uuid = UUID.randomUUID();
        final BlockPosition position = new BlockPosition(-8, 64, 200);

        assertWaypoint(uuid, position, 0, 1);
        assertWaypoint(uuid, position, 2, 1);
        assertWaypoint(uuid, null, 1, 0);
    }

    private static void assertWaypoint(final UUID uuid, final BlockPosition position, final int operation, final int type) throws Exception {
        final PacketWrapper wrapper = new PacketWrapperImpl(ClientboundPackets26_3.TRACKED_WAYPOINT, null, null);
        PlayerWaypointTracker.writeWaypoint(wrapper, operation, uuid, position);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ClientboundPackets26_3.TRACKED_WAYPOINT.getId(), Types.VAR_INT.read(buffer));
            assertEquals(operation, Types.VAR_INT.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer));
            assertEquals(uuid, Types.UUID.read(buffer));
            Types.STRING.read(buffer);
            assertFalse(Types.BOOLEAN.read(buffer));
            assertEquals(type, Types.VAR_INT.read(buffer));
            if (position != null) {
                assertEquals(position.x(), Types.VAR_INT.read(buffer));
                assertEquals(position.y(), Types.VAR_INT.read(buffer));
                assertEquals(position.z(), Types.VAR_INT.read(buffer));
            }
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private static LocatorBarUpdate group(final int action, final boolean visible) {
        return new LocatorBarUpdate(GROUP, LocatorBarUpdate.ALL_FIELDS, visible, new WorldPosition(new Position3f(0F, 64F, 0F), 0),
            "textures/ui/locator_bar_dot_0", new IconSize(1F, 1F), -1, false, ACTOR, action);
    }

    private record Waypoint(int operation, BlockPosition position) {
    }

    private static final class Recorder implements PlayerWaypointTracker.Output {

        private final List<Waypoint> waypoints = new ArrayList<>();
        private final List<LocatorBarSnapshot> snapshots = new ArrayList<>();

        @Override
        public void waypoint(final int operation, final UUID uuid, final BlockPosition position) {
            assertEquals(PLAYER, uuid);
            this.waypoints.add(new Waypoint(operation, position));
        }

        @Override
        public void snapshot(final LocatorBarSnapshot snapshot) {
            this.snapshots.add(snapshot);
        }

    }

}
