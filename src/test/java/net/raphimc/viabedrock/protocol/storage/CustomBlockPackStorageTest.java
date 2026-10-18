/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockPackStorageTest {

    @Test
    void ignoresOtherPackAcknowledgmentsAndCompletesOnce() {
        final List<Boolean> completed = new ArrayList<>();
        final CustomBlockPackStorage storage = new CustomBlockPackStorage(completed::add);
        final UUID id = UUID.randomUUID();
        assertFalse(storage.complete(id, true));
        storage.expect(id);
        assertFalse(storage.complete(UUID.randomUUID(), true));
        assertTrue(storage.complete(id, false));
        assertFalse(storage.complete(id, true));
        assertEquals(List.of(false), completed);
    }

}
