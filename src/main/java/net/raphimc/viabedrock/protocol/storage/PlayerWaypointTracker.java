/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.LocatorBarSnapshot;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.LocatorBarState;
import net.raphimc.viabedrock.protocol.model.LocatorBarUpdate;
import net.raphimc.viabedrock.protocol.model.Position3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PlayerWaypointTracker extends StoredObject {

    private static final int TRACK = 0;
    private static final int UNTRACK = 1;
    private static final int UPDATE = 2;
    private static final int EMPTY = 0;
    private static final int VEC3I = 1;

    private final Output output;
    private final Map<UUID, Location> locations = new HashMap<>();
    private final Map<UUID, BlockPosition> shown = new HashMap<>();
    private final LocatorBarState locator = new LocatorBarState();
    private boolean joined;
    private boolean locatorReceived;

    public PlayerWaypointTracker(final UserConnection user) {
        this(user, new PacketOutput(user));
    }

    PlayerWaypointTracker(final UserConnection user, final Output output) {
        super(user);
        this.output = output;
    }

    public void applyLocatorUpdates(final LocatorBarUpdate[] updates) {
        // Native drops locator packets until the local player exists.
        if (!this.joined) {
            return;
        }
        final boolean first = !this.locatorReceived;
        this.locatorReceived = true;
        if (this.locator.apply(updates, this::sendSnapshot)) {
            for (UUID uuid : this.locations.keySet()) {
                this.refresh(uuid);
            }
        } else if (first) {
            this.sendSnapshot();
        }
    }

    public LocatorBarSnapshot snapshot() {
        return new LocatorBarSnapshot(this.locator.waypoints());
    }

    public void markJoined() {
        this.joined = true;
        this.sendSnapshot();
    }

    public void sendSnapshot() {
        this.sendSnapshot(this.snapshot());
    }

    private void sendSnapshot(final LocatorBarSnapshot snapshot) {
        if (this.joined && this.locatorReceived) {
            this.output.snapshot(snapshot);
        }
    }

    public void update(final UUID uuid, final long uniqueId, final Position3f position) {
        this.locations.put(uuid, new Location(uniqueId, new BlockPosition(
            (int) Math.floor(position.x()),
            (int) Math.floor(position.y()),
            (int) Math.floor(position.z())
        )));
        this.refresh(uuid);
    }

    public void remove(final UUID uuid) {
        this.locations.remove(uuid);
        this.refresh(uuid);
    }

    public void clear() {
        for (UUID uuid : this.locations.keySet().toArray(new UUID[0])) {
            this.remove(uuid);
        }
    }

    // PlayerLocation never creates a native locator group; a player marker needs a visible group bound to that actor.
    private void refresh(final UUID uuid) {
        final Location location = this.locations.get(uuid);
        final BlockPosition position = location != null && this.hasVisibleGroup(location.uniqueId()) ? location.position() : null;
        if (position == null) {
            if (this.shown.remove(uuid) != null) {
                this.output.waypoint(UNTRACK, uuid, null);
            }
            return;
        }
        final BlockPosition previous = this.shown.put(uuid, position);
        if (!position.equals(previous)) {
            this.output.waypoint(previous == null ? TRACK : UPDATE, uuid, position);
        }
    }

    private boolean hasVisibleGroup(final long uniqueId) {
        for (LocatorBarWaypoint waypoint : this.locator.waypoints().values()) {
            if (waypoint.visible() && waypoint.actorUniqueId() != null && waypoint.actorUniqueId() == uniqueId) {
                return true;
            }
        }
        return false;
    }

    static void writeWaypoint(final PacketWrapper wrapper, final int operation, final UUID uuid, final BlockPosition position) {
        wrapper.write(Types.VAR_INT, operation);
        wrapper.write(Types.BOOLEAN, true); // UUID identifier, not a string
        wrapper.write(Types.UUID, uuid);
        wrapper.write(Types.STRING, "minecraft:default"); // icon style
        wrapper.write(Types.BOOLEAN, false); // no icon color
        wrapper.write(Types.VAR_INT, position == null ? EMPTY : VEC3I);
        if (position != null) {
            wrapper.write(Types.VAR_INT, position.x());
            wrapper.write(Types.VAR_INT, position.y());
            wrapper.write(Types.VAR_INT, position.z());
        }
    }

    interface Output {

        void waypoint(int operation, UUID uuid, BlockPosition position);

        void snapshot(LocatorBarSnapshot snapshot);

    }

    private record PacketOutput(UserConnection user) implements Output {

        @Override
        public void waypoint(final int operation, final UUID uuid, final BlockPosition position) {
            final PacketWrapper waypoint = PacketWrapper.create(ClientboundPackets26_3.TRACKED_WAYPOINT, this.user);
            writeWaypoint(waypoint, operation, uuid, position);
            waypoint.send(BedrockProtocol.class);
        }

        @Override
        public void snapshot(final LocatorBarSnapshot snapshot) {
            if (this.user.getProtocolInfo().getServerState() != State.PLAY
                    || !this.user.get(ChannelStorage.class).hasChannel(LocatorBarSnapshot.CHANNEL)) {
                return;
            }
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
            packet.write(Types.STRING, LocatorBarSnapshot.CHANNEL);
            packet.write(LocatorBarSnapshot.TYPE, snapshot);
            packet.send(BedrockProtocol.class);
        }

    }

    private record Location(long uniqueId, BlockPosition position) {
    }

}
