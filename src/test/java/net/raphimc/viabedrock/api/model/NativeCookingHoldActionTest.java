/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NativeCookingHoldActionTest {

    @Test
    void completionRetainsItsStartingFrameAndRejectsTrailingOrInvalidWireData() {
        final var source = new NativeCookingControl(5, 7, 8, 9, 10, 11, NativeCookingControl.Mode.ACTIVATE);
        final var start = new NativeCookingHoldAction(source, 30, NativeCookingHoldAction.Phase.START, 0, 12);
        final var complete = new NativeCookingHoldAction(source, 30, NativeCookingHoldAction.Phase.COMPLETE, 3, 13);
        final var buffer = Unpooled.buffer();
        try {
            NativeCookingHoldAction.TYPE.write(buffer, complete);
            assertEquals(complete, NativeCookingHoldAction.TYPE.read(buffer));
            assertTrue(complete.continues(start));
            buffer.clear();
            NativeCookingHoldResult.TYPE.write(buffer, new NativeCookingHoldResult(complete, true));
            assertEquals(new NativeCookingHoldResult(complete, true), NativeCookingHoldResult.TYPE.read(buffer));
            buffer.clear();
            NativeCookingHoldAction.TYPE.write(buffer, complete);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingHoldAction.TYPE.read(buffer));
            assertThrows(IllegalArgumentException.class, () -> new NativeCookingHoldAction(source, 39,
                    NativeCookingHoldAction.Phase.START, 0, 1));
            assertThrows(IllegalArgumentException.class, () -> new NativeCookingHoldAction(source, 0,
                    NativeCookingHoldAction.Phase.COMPLETE, 0, 1));
            assertFalse(new NativeCookingHoldAction(source, 29, NativeCookingHoldAction.Phase.COMPLETE, 3, 13).continues(start));
        } finally {
            buffer.release();
        }
    }

}
