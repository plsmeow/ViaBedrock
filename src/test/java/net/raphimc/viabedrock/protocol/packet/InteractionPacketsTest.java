/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.packet;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InteractionPacketsTest {

    @Test
    void sustainedUseSignalsCoverFoodAndChargeItemsWithoutInstantRockets() {
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:apple", Set.of("minecraft:is_food")));
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:bow", Set.of()));
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:potion", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem("minecraft:firework_rocket", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem("minecraft:shield", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem(null, Set.of()));
    }

}
