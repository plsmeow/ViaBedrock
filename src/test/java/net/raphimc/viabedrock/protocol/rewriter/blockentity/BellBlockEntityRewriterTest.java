/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class BellBlockEntityRewriterTest {

    @Test
    void aNewRingSwingsTowardTheNativeHorizontalDirection() {
        final Direction south = BellBlockEntityRewriter.ringDirection(bell(false, 0, 0), bell(true, 0, 0));
        assertEquals(Direction.SOUTH, south);
        assertEquals(3, south.verticalId()); // Java Direction.SOUTH data value
        assertEquals(Direction.EAST, BellBlockEntityRewriter.ringDirection(null, bell(true, 1, 3)));
    }

    @Test
    void laterDataForTheSameRingDoesNotRestartTheSwing() {
        assertNull(BellBlockEntityRewriter.ringDirection(bell(true, 4, 1), bell(true, 9, 1)));
        assertEquals(Direction.WEST, BellBlockEntityRewriter.ringDirection(bell(true, 30, 1), bell(true, 0, 1)));
    }

    @Test
    void silentBellsAndUnknownDirectionsDoNotSwing() {
        assertNull(BellBlockEntityRewriter.ringDirection(bell(true, 10, 2), bell(false, 0, 2)));
        assertNull(BellBlockEntityRewriter.ringDirection(null, bell(true, 0, 4)));
    }

    private static CompoundTag bell(final boolean ringing, final int ticks, final int direction) {
        final CompoundTag tag = new CompoundTag();
        tag.putString("id", "Bell");
        tag.putBoolean("Ringing", ringing);
        tag.putInt("Ticks", ticks);
        tag.putInt("Direction", direction);
        return tag;
    }

}
