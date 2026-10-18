/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import net.raphimc.viabedrock.api.model.LocatorBarSnapshot;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.IconSize;
import net.raphimc.viabedrock.api.model.LocatorBarWaypoint.WorldPosition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LocatorBarStateTest {

    private static final UUID GROUP = UUID.randomUUID();
    private static final WorldPosition POSITION = new WorldPosition(new Position3f(-90F, 121.62F, 74F), 0);
    private static final IconSize SIZE = new IconSize(1F, 1F);

    @Test
    void followsNativeMaskAndOmittedFieldRules() {
        final LocatorBarState state = new LocatorBarState();
        state.apply(full(LocatorBarUpdate.ADD));
        assertTrue(state.apply(update(16, null, null, null, null, 0xFF00FF00, null, null)));
        assertEquals(0xFF00FF00, state.waypoints().get(GROUP).color());
        assertEquals(POSITION, state.waypoints().get(GROUP).position());
        assertFalse(state.apply(update(0, null, null, null, null, 0xFF0000FF, null, null)));
        assertFalse(state.apply(update(9, null, null, null, null, null, null, null)));
        assertTrue(state.apply(update(32, null, null, null, null, null, true, null)));
        assertEquals(SIZE, state.waypoints().get(GROUP).size());
        assertTrue(state.apply(update(52, null, null, null, null, null, null, null)));
        final var reset = state.waypoints().get(GROUP);
        assertTrue(reset.visible());
        assertTrue(reset.texture().isEmpty());
        assertEquals(-1, reset.color());
        assertTrue(reset.clientPositionAuthority());
        assertEquals(POSITION, reset.position());
        assertEquals(SIZE, reset.size());
    }

    @Test
    void updateStopsAtTheFirstMissingRequiredValueInNativeOrder() {
        final LocatorBarState state = new LocatorBarState();
        state.apply(full(LocatorBarUpdate.ADD));
        final WorldPosition moved = new WorldPosition(new Position3f(5F, 70F, -3F), 1);
        // Native order is position, color, visibility, texture, size, authority.
        assertTrue(state.apply(update(63, null, moved, "textures/ui/other", new IconSize(2F, 2F), 0xFF00FF00, true, null)));
        final var stopped = state.waypoints().get(GROUP);
        assertEquals(moved, stopped.position());
        assertEquals(0xFF00FF00, stopped.color());
        assertTrue(stopped.visible());
        assertEquals("textures/ui/locator_bar_dot_0", stopped.texture());
        assertEquals(SIZE, stopped.size());
        assertFalse(stopped.clientPositionAuthority());

        assertFalse(state.apply(update(17, false, null, null, null, 0xFF0000FF, null, null)));
        assertTrue(state.apply(update(46, false, null, "", null, null, true, null)));
        final var sized = state.waypoints().get(GROUP);
        assertFalse(sized.visible());
        assertTrue(sized.texture().isEmpty());
        assertEquals(SIZE, sized.size());
        assertFalse(sized.clientPositionAuthority());
    }

    @Test
    void handlesDuplicateAddUnknownUpdateAndRemoveWithoutRebindingActors() {
        final LocatorBarState state = new LocatorBarState();
        assertFalse(state.apply(full(LocatorBarUpdate.UPDATE)));
        assertTrue(state.apply(full(LocatorBarUpdate.ADD)));
        final var initial = state.waypoints().get(GROUP);
        assertFalse(state.apply(full(LocatorBarUpdate.ADD)));
        assertFalse(state.apply(update(0, null, null, null, null, null, null, 42L)));
        assertEquals(initial, state.waypoints().get(GROUP));
        assertEquals(-287762808818L, initial.actorUniqueId());
        assertFalse(state.apply(full(LocatorBarUpdate.NONE)));
        assertTrue(state.apply(full(LocatorBarUpdate.REMOVE)));
        assertFalse(state.apply(full(LocatorBarUpdate.REMOVE)));
        assertFalse(state.apply(full(LocatorBarUpdate.UPDATE)));
        assertTrue(state.waypoints().isEmpty());
    }

    @Test
    void addCreatesGroupsOnlyWhenEveryFieldIsDirty() {
        final LocatorBarState state = new LocatorBarState();
        assertFalse(state.apply(new LocatorBarUpdate(GROUP, 31, true, POSITION, "ignored", SIZE, 0xFF00FF00, true, 42L, LocatorBarUpdate.ADD)));
        assertFalse(state.apply(new LocatorBarUpdate(GROUP, 0, true, POSITION, "ignored", SIZE, 0xFF00FF00, true, 42L, LocatorBarUpdate.ADD)));
        assertTrue(state.waypoints().isEmpty());

        assertTrue(state.apply(new LocatorBarUpdate(GROUP, 63, true, null, "ignored", SIZE, 0xFF00FF00, true, 42L, LocatorBarUpdate.ADD)));
        final var value = state.waypoints().get(GROUP);
        assertFalse(value.visible());
        assertNull(value.position());
        assertTrue(value.texture().isEmpty());
        assertEquals(IconSize.ZERO, value.size());
        assertEquals(-1, value.color());
        assertFalse(value.clientPositionAuthority());
        assertEquals(42L, value.actorUniqueId());
        state.clear();
        assertTrue(state.waypoints().isEmpty());
    }

    @Test
    void publishesRemovalBeforeReusingTheGroupWithinOnePacket() {
        final LocatorBarState state = new LocatorBarState();
        state.apply(full(LocatorBarUpdate.ADD));
        final UUID other = UUID.randomUUID();
        final LocatorBarUpdate otherAdd = new LocatorBarUpdate(other, 63, true, POSITION, "", SIZE, -1, false, 7L, LocatorBarUpdate.ADD);
        state.apply(otherAdd);
        final var snapshots = new ArrayList<LocatorBarSnapshot>();
        assertTrue(state.apply(new LocatorBarUpdate[]{
            full(LocatorBarUpdate.REMOVE), full(LocatorBarUpdate.ADD),
            update(16, null, null, null, null, 0xFF00FF00, null, null)
        }, snapshots::add));
        assertEquals(2, snapshots.size());
        assertFalse(snapshots.getFirst().waypoints().containsKey(GROUP));
        assertEquals(state.waypoints().get(other), snapshots.getFirst().waypoints().get(other));
        assertEquals(state.waypoints(), snapshots.getLast().waypoints());
        assertEquals(0xFF00FF00, snapshots.getLast().waypoints().get(GROUP).color());
    }

    @Test
    void coalescesRemovalsUntilTheNextReplacementAndIgnoresNoOps() {
        final LocatorBarState state = new LocatorBarState();
        final UUID other = UUID.randomUUID();
        final LocatorBarUpdate otherAdd = new LocatorBarUpdate(other, 63, true, POSITION, "", SIZE, -1, false, 7L, LocatorBarUpdate.ADD);
        final LocatorBarUpdate otherRemove = new LocatorBarUpdate(other, 0, null, null, null, null, null, null, null, LocatorBarUpdate.REMOVE);
        state.apply(full(LocatorBarUpdate.ADD));
        state.apply(otherAdd);
        final var snapshots = new ArrayList<LocatorBarSnapshot>();
        assertTrue(state.apply(new LocatorBarUpdate[]{
            full(LocatorBarUpdate.REMOVE), otherRemove,
            full(LocatorBarUpdate.ADD), otherAdd
        }, snapshots::add));
        assertEquals(2, snapshots.size());
        assertTrue(snapshots.getFirst().waypoints().isEmpty());
        assertEquals(state.waypoints(), snapshots.getLast().waypoints());
        snapshots.clear();
        assertFalse(state.apply(new LocatorBarUpdate[]{full(LocatorBarUpdate.ADD), full(LocatorBarUpdate.NONE)}, snapshots::add));
        assertTrue(snapshots.isEmpty());
    }

    private static LocatorBarUpdate full(final int action) {
        return new LocatorBarUpdate(GROUP, 63, true, POSITION, "textures/ui/locator_bar_dot_0", SIZE, 0xFFFF0000, false, -287762808818L, action);
    }

    private static LocatorBarUpdate update(final int flags, final Boolean visible, final WorldPosition position, final String texture,
                                           final IconSize size, final Integer color, final Boolean authority, final Long actorId) {
        return new LocatorBarUpdate(GROUP, flags, visible, position, texture, size, color, authority, actorId, LocatorBarUpdate.UPDATE);
    }

}
