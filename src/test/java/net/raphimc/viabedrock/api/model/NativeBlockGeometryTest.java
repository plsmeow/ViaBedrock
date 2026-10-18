/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class NativeBlockGeometryTest {

    @Test
    void envelopesPlanesBeforeWorldFloatRoundingAndRetainsTheCollapsedPrimary() {
        final var geometry = new NativeBlockGeometry(List.of(new CustomBlockVisual.Box(0, 0, 0, 0, 1, 1),
                new CustomBlockVisual.Box(1, 0, 0, 1, 1, 1)), CustomBlockOffset.NONE);
        assertEquals(new CustomBlockVisual.Box(0, 64, 0, 1, 65, 1), geometry.primaryBoundsAt(0, 64, 0));
        assertEquals(new CustomBlockVisual.Box(16777216, 64, 16777216, 16777216, 65, 16777216),
                geometry.primaryBoundsAt(16777216, 64, 16777216));
        assertTrue(geometry.cameraBoxesAt(16777216, 64, 16777216).isEmpty());
    }

    @Test
    void disabledCollisionDoesNotTranslateTheZeroBoundsOrApplyOffsets() {
        final var offset = new CustomBlockOffset(new CustomBlockOffset.Axis(1, 1, 0), CustomBlockOffset.ZERO, CustomBlockOffset.ZERO);
        assertEquals(new CustomBlockVisual.Box(0, 0, 0, 0, 0, 0),
                new NativeBlockGeometry(List.of(), offset).primaryBoundsAt(-17, -64, 93));
    }

}
