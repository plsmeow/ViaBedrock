/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class MapTrackerTest {

    @Test
    void partialUpdatesRetainScaleAndServerMapFamily() {
        final MapTracker tracker = new MapTracker(null);
        final long id = -73014444008L;
        final List<Long> family = new ArrayList<>(List.of(id, id + 1, id + 2, id + 3, id + 4));
        tracker.updateData(id, (byte) 0, false, new BlockPosition(-128, 0, 0), (byte) 0, family);
        family.clear();
        final MapTracker.MapData result = tracker.updateData(id, (byte) 2, true, new BlockPosition(-192, 0, 64), null, null);
        assertEquals((byte) 0, result.scale());
        assertEquals((byte) 2, result.dimension());
        assertTrue(result.locked());
        assertEquals(new BlockPosition(-192, 0, 64), result.origin());
        assertEquals(List.of(id, id + 1, id + 2, id + 3, id + 4), result.creationMapIds());
        assertThrows(UnsupportedOperationException.class, () -> result.creationMapIds().clear());
        assertSame(result, tracker.mapData(id));
    }

    @Test
    void absentScalePreservesZoomWhileExplicitZeroAndEmptyFamilyReplaceState() {
        final MapTracker tracker = new MapTracker(null);
        final BlockPosition origin = new BlockPosition(0, 0, 0);
        tracker.updateData(42L, (byte) 0, false, origin, (byte) 3, List.of(42L, 900L));
        assertEquals((byte) 3, tracker.updateData(42L, (byte) 0, false, origin, null, null).javaScale());
        final MapTracker.MapData reset = tracker.updateData(42L, (byte) 0, false, origin, (byte) 0, List.of());
        assertEquals((byte) 0, reset.javaScale());
        assertTrue(reset.creationMapIds().isEmpty());
    }

    @Test
    void aPartialFirstUpdateKeepsScaleUnknownAndOtherMapStateIndependent() {
        final MapTracker tracker = new MapTracker(null);
        final BlockPosition origin = new BlockPosition(0, 0, 0);
        tracker.updateData(1L, (byte) 0, true, origin, (byte) 4, List.of(1L));
        final MapTracker.MapData partial = tracker.updateData(-1L, (byte) 1, false, origin, null, null);
        assertNull(partial.scale());
        assertEquals((byte) 0, partial.javaScale());
        assertTrue(partial.creationMapIds().isEmpty());
        assertEquals((byte) 4, tracker.mapData(1L).scale());
        assertNull(tracker.mapData(2L));
    }

    @Test
    void mapFamilyCanBeResolvedFromAnotherMemberWithoutInventingMetadata() {
        final MapTracker tracker = new MapTracker(null);
        final BlockPosition origin = new BlockPosition(0, 0, 0);
        final List<Long> family = List.of(300L, 17L, -44L, 8L, 700L);
        tracker.updateData(300L, (byte) 0, false, origin, (byte) 0, family);
        tracker.updateData(-44L, (byte) 0, false, origin, (byte) 2, null);
        assertEquals(family, tracker.creationMapIds(-44L));
        assertEquals(family, tracker.creationMapIds(8L));
        assertTrue(tracker.creationMapIds(999L).isEmpty());
        assertNull(tracker.mapData(8L));
        assertThrows(UnsupportedOperationException.class, () -> tracker.creationMapIds(8L).clear());
        tracker.updateData(300L, (byte) 0, false, origin, null, List.of());
        assertTrue(tracker.creationMapIds(-44L).isEmpty());
    }

}
