/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.data;

import com.viaversion.nbt.io.NBTIO;
import com.viaversion.nbt.limiter.TagLimiter;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.nbt.tag.IntArrayTag;
import com.viaversion.nbt.tag.ListTag;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class CollisionShapeDataTest {

    @Test
    void collisionShapeTableHasConsistentStateAndBoxIndices() throws Exception {
        final CompoundTag root = load();
        final int[] stateIds = ((IntArrayTag) root.get("state_ids")).getValue();
        final int[] boxStarts = ((IntArrayTag) root.get("box_starts")).getValue();
        final ListTag<?> boxes = (ListTag<?>) root.get("boxes");

        assertEquals(stateIds.length + 1, boxStarts.length);
        assertEquals(0, boxStarts[0]);
        assertEquals(boxes.size(), boxStarts[boxStarts.length - 1] * 6);
        assertEquals(0, boxes.size() % 6);
        for (int i = 1; i < stateIds.length; i++) {
            assertTrue(stateIds[i] > stateIds[i - 1], "state ids must be ascending");
        }
        for (int i = 1; i < boxStarts.length; i++) {
            assertTrue(boxStarts[i] >= boxStarts[i - 1], "box starts must be ascending");
        }
    }

    @Test
    void collisionShapeTableMatchesRepresentativeJavaStates() throws Exception {
        final CompoundTag root = load();
        // The state ids are the Java 26.3 registry ids used by via_mappings.json.
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F, 1F, 1F}, boxes(root, 1), 0F);
        assertArrayEquals(new float[]{0F, 0.5F, 0F, 1F, 1F, 1F}, boxes(root, 15178), 0F);
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F, 0.5F, 1F}, boxes(root, 15180), 0F);
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F, 0.125F, 1F}, boxes(root, 8590), 0F);
        // A fence without connections has a post and one arm.
        assertEquals(12, boxes(root, 8638).length);
    }

    private static CompoundTag load() throws Exception {
        try (var input = CollisionShapeDataTest.class.getResourceAsStream("/assets/viabedrock/data/java/collision_shapes.nbt")) {
            assertNotNull(input, "collision_shapes.nbt");
            try (var data = new DataInputStream(new GZIPInputStream(input))) {
                return NBTIO.readTag(data, TagLimiter.noop(), true, CompoundTag.class);
            }
        }
    }

    private static float[] boxes(final CompoundTag root, final int stateId) {
        final int[] stateIds = ((IntArrayTag) root.get("state_ids")).getValue();
        final int[] boxStarts = ((IntArrayTag) root.get("box_starts")).getValue();
        final ListTag<?> boxes = (ListTag<?>) root.get("boxes");
        final int index = Arrays.binarySearch(stateIds, stateId);
        assertTrue(index >= 0, "state " + stateId);
        final int start = boxStarts[index];
        final int end = boxStarts[index + 1];
        final float[] result = new float[(end - start) * 6];
        for (int i = 0; i < result.length; i++) {
            result[i] = ((FloatTag) boxes.get(start * 6 + i)).asFloat();
        }
        return result;
    }

}
