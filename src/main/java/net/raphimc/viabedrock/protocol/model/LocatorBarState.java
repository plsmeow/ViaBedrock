/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.model.LocatorBarSnapshot;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.IconSize;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.WorldPosition;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public final class LocatorBarState {

    private final Map<UUID, LocatorBarWaypoint> waypoints = new LinkedHashMap<>();

    public Map<UUID, LocatorBarWaypoint> waypoints() {
        return Collections.unmodifiableMap(this.waypoints);
    }

    public boolean apply(final LocatorBarUpdate[] updates, final Consumer<LocatorBarSnapshot> observer) {
        final var removed = new HashSet<UUID>();
        boolean changed = false;
        boolean pending = false;
        for (final LocatorBarUpdate update : updates) {
            if (update.action() == LocatorBarUpdate.ADD && update.flags() == LocatorBarUpdate.ALL_FIELDS && removed.contains(update.group())) {
                // Native removal destroys the group's visual interpolation state, even within one packet.
                observer.accept(new LocatorBarSnapshot(this.waypoints));
                removed.clear();
                pending = false;
            }
            if (this.apply(update)) {
                changed = true;
                pending = true;
                if (update.action() == LocatorBarUpdate.REMOVE) {
                    removed.add(update.group());
                }
            }
        }
        if (pending) {
            observer.accept(new LocatorBarSnapshot(this.waypoints));
        }
        return changed;
    }

    public boolean apply(final LocatorBarUpdate update) {
        final LocatorBarWaypoint previous = this.waypoints.get(update.group());
        switch (update.action()) {
            case LocatorBarUpdate.ADD -> {
                // Native creates a group only from a complete Add; partial or duplicate Adds change nothing.
                if (previous != null || update.flags() != LocatorBarUpdate.ALL_FIELDS) {
                    return false;
                }
                this.waypoints.put(update.group(), merge(LocatorBarWaypoint.EMPTY, update, update.actorUniqueId()));
                return true;
            }
            case LocatorBarUpdate.REMOVE -> {
                return this.waypoints.remove(update.group()) != null;
            }
            case LocatorBarUpdate.UPDATE -> {
                if (previous == null) {
                    return false;
                }
                final LocatorBarWaypoint next = merge(previous, update, previous.actorUniqueId());
                if (next.equals(previous)) {
                    return false;
                }
                this.waypoints.put(update.group(), next);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    public void clear() {
        this.waypoints.clear();
    }

    private static LocatorBarWaypoint merge(final LocatorBarWaypoint previous, final LocatorBarUpdate update, final Long actorId) {
        final int flags = update.flags();
        WorldPosition position = previous.position();
        int color = previous.color();
        boolean visible = previous.visible();
        String texture = previous.texture();
        IconSize size = previous.size();
        boolean authority = previous.clientPositionAuthority();
        // Native applies dirty fields in this order and stops at the first missing position, visibility or size value.
        // Absent dirty texture and color values reset those fields; an absent authority value is skipped.
        fields:
        {
            if ((flags & LocatorBarUpdate.POSITION) != 0) {
                if (update.position() == null) {
                    break fields;
                }
                position = update.position();
            }
            if ((flags & LocatorBarUpdate.COLOR) != 0) {
                color = update.color() == null ? -1 : update.color();
            }
            if ((flags & LocatorBarUpdate.VISIBILITY) != 0) {
                if (update.visible() == null) {
                    break fields;
                }
                visible = update.visible();
            }
            if ((flags & LocatorBarUpdate.TEXTURE) != 0) {
                texture = update.texture() == null ? "" : update.texture();
            }
            if ((flags & LocatorBarUpdate.ICON_SIZE) != 0) {
                if (update.size() == null) {
                    break fields;
                }
                size = update.size();
            }
            if ((flags & LocatorBarUpdate.CLIENT_POSITION_AUTHORITY) != 0 && update.clientPositionAuthority() != null) {
                authority = update.clientPositionAuthority();
            }
        }
        return new LocatorBarWaypoint(visible, position, texture, size, color, authority, actorId);
    }

}
