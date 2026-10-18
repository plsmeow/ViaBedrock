/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container.block;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class BrewingStandContainerTest {

    @Test
    void ingredientFuelAndBottlesRetainTheirNativeRequestCollections() {
        final var brewing = new BrewingStandContainer(null, (byte) 5, null, null);
        final int[] javaSlots = {3, 0, 1, 2, 4};
        final ContainerEnumName[] collections = {ContainerEnumName.BrewingStandInputContainer,
            ContainerEnumName.BrewingStandResultContainer, ContainerEnumName.BrewingStandResultContainer,
            ContainerEnumName.BrewingStandResultContainer, ContainerEnumName.BrewingStandFuelContainer};
        for (int nativeSlot = 0; nativeSlot < javaSlots.length; nativeSlot++) {
            final int javaSlot = javaSlots[nativeSlot];
            assertEquals(javaSlot, brewing.javaSlot(nativeSlot));
            assertEquals(nativeSlot, brewing.bedrockSlot(javaSlot));
            assertEquals(collections[nativeSlot], brewing.getFullContainerName(nativeSlot).name());
        }
    }

}
