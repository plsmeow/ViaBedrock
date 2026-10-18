/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container.block;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FurnaceOutputSlotTest {

    @Test
    void rejectsInsertionIntoCookingResultsButAllowsTakingThem() {
        final List<FurnaceContainer> containers = List.of(
                new FurnaceContainer(null, (byte) 1, null, null),
                new BlastFurnaceContainer(null, (byte) 1, null, null),
                new SmokerContainer(null, (byte) 1, null, null));
        final BedrockItem item = new BedrockItem(1, (short) 0, (byte) 1);
        for (final FurnaceContainer container : containers) {
            assertTrue(container.canPlaceItem(0, item, 1));
            assertTrue(container.canPlaceItem(1, item, 1));
            assertFalse(container.canPlaceItem(2, item, 1));
            container.setItem(2, item);
            assertTrue(container.canTakeItem(2, 1));
            assertTrue(container.canPlaceItem(2, BedrockItem.empty(), 0));
        }
    }

}
