/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.api.model.container.player;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OffhandRequestSlotsTest {

    @Test
    void requestEquipmentSlotDiffersFromInventoryContentIndex() {
        final OffhandContainer offhand = new OffhandContainer(null);
        final FullContainerName name = new FullContainerName(ContainerEnumName.OffhandContainer, null);
        assertEquals(0, offhand.bedrockSlot(45));
        assertEquals(45, offhand.javaSlot(0));
        assertEquals(1, offhand.requestSlotInfo(0, 37).slot());
        assertEquals(37, offhand.requestSlotInfo(0, 37).stackNetworkId());
        assertEquals(0, offhand.slotFromRequest(1));
        assertTrue(offhand.ownsBedrockSlot(name, 1));
        assertFalse(offhand.ownsBedrockSlot(name, 0));
        assertThrows(IllegalArgumentException.class, () -> offhand.slotFromRequest(0));
    }

}
