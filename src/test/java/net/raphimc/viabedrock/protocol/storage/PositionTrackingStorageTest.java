/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.ByteTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.minecraft.GlobalBlockPosition;
import com.viaversion.viaversion.api.minecraft.item.data.LodestoneTracker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class PositionTrackingStorageTest {

    private static final int UPDATE = 0;
    private static final int DESTROY = 1;
    private static final int NOT_FOUND = 2;

    private final List<Integer> requests = new ArrayList<>();
    private final PositionTrackingStorage storage = new PositionTrackingStorage(null, this.requests::add);

    @Test
    void unknownHandleIsQueriedOnceAndSpinsUntilResolved() {
        assertEquals(new LodestoneTracker(null, true), this.storage.tracker(7));
        assertEquals(new LodestoneTracker(null, true), this.storage.tracker(7));
        assertEquals(List.of(7), this.requests);
    }

    @Test
    void updatePointsTheCompassAtTheRecordedLodestone() {
        this.storage.tracker(7);
        assertTrue(this.storage.handleBroadcast(UPDATE, 7, record(1, 0, 12, -60, 300, 2)));
        assertEquals(new LodestoneTracker(new GlobalBlockPosition("minecraft:the_end", 12, -60, 300), true), this.storage.tracker(7));
        assertEquals(List.of(7), this.requests);
    }

    @Test
    void destroyedOrMissingLodestoneMakesTheCompassSpin() {
        this.storage.tracker(7);
        this.storage.tracker(8);
        this.storage.handleBroadcast(UPDATE, 7, record(1, 0, 1, 2, 3, 0));
        this.storage.handleBroadcast(UPDATE, 8, record(1, 0, 4, 5, 6, 1));

        assertTrue(this.storage.handleBroadcast(DESTROY, 7, new CompoundTag()));
        assertTrue(this.storage.handleBroadcast(NOT_FOUND, 8, new CompoundTag()));
        assertNull(this.storage.tracker(7).position());
        assertNull(this.storage.tracker(8).position());
    }

    @Test
    void nonzeroStatusLeavesTheCompassWithoutTarget() {
        this.storage.tracker(7);
        assertFalse(this.storage.handleBroadcast(UPDATE, 7, record(1, 2, 1, 2, 3, 0)));
        assertNull(this.storage.tracker(7).position());
    }

    @Test
    void broadcastsForUnrequestedHandlesAreIgnored() {
        assertFalse(this.storage.handleBroadcast(UPDATE, 9, record(1, 0, 1, 2, 3, 0)));
        assertNull(this.storage.tracker(9).position());
        assertEquals(List.of(9), this.requests);
    }

    @Test
    void updateWithAnotherRecordVersionKeepsTheCurrentTarget() {
        this.storage.tracker(7);
        this.storage.handleBroadcast(UPDATE, 7, record(1, 0, 1, 2, 3, 0));
        assertFalse(this.storage.handleBroadcast(UPDATE, 7, record(2, 0, 9, 9, 9, 0)));
        assertEquals(new GlobalBlockPosition("minecraft:overworld", 1, 2, 3), this.storage.tracker(7).position());
    }

    @Test
    void handleIsReadFromTheIntegerItemTag() {
        final CompoundTag tag = new CompoundTag();
        tag.putInt(PositionTrackingStorage.TRACKING_HANDLE_TAG, 42);
        assertEquals(42, PositionTrackingStorage.trackingHandle(tag));
        tag.putString(PositionTrackingStorage.TRACKING_HANDLE_TAG, "42");
        assertNull(PositionTrackingStorage.trackingHandle(tag));
        assertNull(PositionTrackingStorage.trackingHandle(null));
    }

    private static CompoundTag record(final int version, final int status, final int x, final int y, final int z, final int dimension) {
        final CompoundTag tag = new CompoundTag();
        tag.put("version", new ByteTag((byte) version));
        tag.put("id", new StringTag("0x00000007"));
        final ListTag<IntTag> position = new ListTag<>(IntTag.class);
        position.add(new IntTag(x));
        position.add(new IntTag(y));
        position.add(new IntTag(z));
        tag.put("pos", position);
        tag.put("dim", new IntTag(dimension));
        tag.put("status", new ByteTag((byte) status));
        return tag;
    }

}
