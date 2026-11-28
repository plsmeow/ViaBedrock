/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PendingContainerCloseTest {

    @Test
    void dimensionChangeDuringPendingCloseClearsTheContainerWithoutAnotherClose() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = mock(UserConnection.class);
        when(user.get(any())).thenAnswer(call -> storage.computeIfAbsent(call.getArgument(0), key -> mock(key)));
        try (MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class)) {
            final InventoryTracker inventory = new InventoryTracker(user);
            final ChestContainer chest = new ChestContainer(user, (byte) 3, null, new BlockPosition(0, 64, 0), 27);
            inventory.setCurrentContainer(chest);

            // Java closed the chest and the close went to Bedrock. A dimension change arrives before the reply.
            inventory.markPendingClose(chest);
            assertTrue(inventory.isContainerOpen());
            assertDoesNotThrow(() -> inventory.setCurrentContainerClosed(true));

            assertFalse(inventory.isContainerOpen());
            assertNull(inventory.getPendingCloseContainer());
            packets.verify(() -> PacketFactory.sendBedrockContainerClose(any(), anyByte(), any()), never());
        }
    }

}
