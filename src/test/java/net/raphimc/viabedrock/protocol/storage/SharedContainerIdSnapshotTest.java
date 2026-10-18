/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SharedContainerIdSnapshotTest {

    @Test
    void aMenuOpenedWithThePlayerUiIdKeepsItsOwnSnapshotOwner() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final var user = mock(UserConnection.class);
        when(user.get(any())).thenAnswer(call -> storage.computeIfAbsent(call.getArgument(0), key -> mock(key)));
        final var inventory = new InventoryTracker(user);
        storage.put(InventoryTracker.class, inventory);
        final byte uiId = (byte) ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue();
        final var table = new CraftingTableContainer(user, uiId, null, null);
        inventory.setCurrentContainer(table);

        assertSame(table, InventoryRequestStorage.resolveSnapshotContainer(inventory, table.copy()));
        assertSame(inventory.getHudContainer(),
                InventoryRequestStorage.resolveSnapshotContainer(inventory, inventory.getHudContainer().copy()));
    }

}
