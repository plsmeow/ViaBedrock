/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ContainerTitleTest {

    @Test
    void workstationsUseTheTitlesTheNativeScreensShow() {
        // Paired 1.26.60.5 captures: "Repair & Name", "Repair & Disenchant" and "Enchanting Table".
        assertEquals("container.repair", InventoryPackets.defaultContainerTitle(ContainerType.ANVIL, null, 0));
        assertEquals("container.repairAndDisenchant", InventoryPackets.defaultContainerTitle(ContainerType.GRINDSTONE, null, 0));
        assertEquals("tile.enchanting_table.name", InventoryPackets.defaultContainerTitle(ContainerType.ENCHANTMENT, null, 0));
        assertEquals("container.brewing", InventoryPackets.defaultContainerTitle(ContainerType.BREWING_STAND, null, 0));
    }

}
