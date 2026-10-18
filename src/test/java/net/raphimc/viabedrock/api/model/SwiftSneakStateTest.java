/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SwiftSneakStateTest {

    @Test
    void retainsTheNativeComponentLevelUntilItsRemoval() {
        final var state = new SwiftSneakState();
        assertEquals(0, state.level());
        state.update(1);
        state.update(3);
        assertEquals(1, state.level());
        state.update(0);
        assertEquals(0, state.level());
        state.update(3);
        state.update(1);
        assertEquals(3, state.level());
        state.update(-1);
        assertEquals(0, state.level());
        state.update(2);
        assertEquals(2, state.level());
    }

}
