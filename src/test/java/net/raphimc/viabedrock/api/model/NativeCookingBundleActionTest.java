/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeCookingBundleActionTest {

    @Test
    void cookingBundleRoundTripRetainsItsFullSourceCellAndResultSound() {
        final var action = new NativeCookingBundleAction(new NativeCookingControl(5, 7, 11, 12, 13, 14,
                NativeCookingControl.Mode.ACTIVATE), "furnace_ingredient_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 65, 17);
        final var buffer = Unpooled.buffer();
        try {
            NativeCookingBundleAction.TYPE.write(buffer, action);
            assertEquals(action, NativeCookingBundleAction.TYPE.read(buffer));
            buffer.clear();
            final var result = NativeCookingBundleResult.reply(action, true, false);
            NativeCookingBundleResult.TYPE.write(buffer, result);
            assertEquals(result, NativeCookingBundleResult.TYPE.read(buffer));
            assertEquals(NativeBundleResult.Sound.REMOVE_ONE, result.sound());
            buffer.clear();
            NativeCookingBundleAction.TYPE.write(buffer, action);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingBundleAction.TYPE.read(buffer));
            assertThrows(IllegalArgumentException.class, () -> new NativeCookingBundleResult(action, true, false, NativeBundleResult.Sound.INSERT));
            assertThrows(IllegalArgumentException.class, () -> new NativeCookingBundleResult(action, false, true, NativeBundleResult.Sound.REMOVE_ONE));
        } finally {
            buffer.release();
        }
    }

}
