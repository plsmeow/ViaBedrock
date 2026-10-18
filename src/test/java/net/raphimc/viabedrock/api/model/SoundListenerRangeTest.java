/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import net.raphimc.viabedrock.protocol.model.Position3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundListenerRangeTest {

    @Test
    void retainsFloatCoordinatesAtTheLocalEmitterBoundary() {
        final Position3f listener = new Position3f(0.0005F, 2, -3);
        final float boundary = listener.x() + 16;
        assertTrue(SoundListenerRange.passes(new Position3f(Math.nextDown(boundary), 2, -3), listener, 1));
        assertFalse(SoundListenerRange.passes(new Position3f(boundary, 2, -3), listener, 1));
        assertFalse(SoundListenerRange.passes(new Position3f(Math.nextUp(boundary), 2, -3), listener, 1));
        assertTrue(SoundListenerRange.passes(new Position3f(boundary, 2, -3), listener, 2));
        assertFalse(SoundListenerRange.passes(new Position3f(Float.NaN, 2, -3), listener, Float.POSITIVE_INFINITY));
    }

}
