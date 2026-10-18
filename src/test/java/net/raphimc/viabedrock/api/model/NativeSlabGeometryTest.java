/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NativeSlabGeometryTest {

    @Test
    void retainsHalfBoundsUntilWorldFloatRoundingCollapsesTheCameraVolume() {
        final var upper = NativeSlabGeometry.forState(new BlockState("oak_slab", Map.of("minecraft:vertical_half", "top")));
        assertNotNull(upper);
        assertEquals(new CustomBlockVisual.Box(-17, -63.5, 93, -16, -63, 94), upper.primaryBoundsAt(-17, -64, 93));
        assertTrue(upper.cameraBoxesAt(16777216, 64, 16777216).isEmpty());
        final var doubled = NativeSlabGeometry.forState(new BlockState("oak_double_slab", Map.of("minecraft:vertical_half", "top")));
        assertNotNull(doubled);
        assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63, 94), doubled.primaryBoundsAt(-17, -64, 93));
    }

    @Test
    void retainsInheritedCopperSlabBoundsAcrossWaxingOxidationAndHalfChanges() {
        final var lower = NativeSlabGeometry.forState(new BlockState("cut_copper_slab", Map.of("minecraft:vertical_half", "bottom")));
        final var upper = NativeSlabGeometry.forState(new BlockState("waxed_oxidized_cut_copper_slab", Map.of("minecraft:vertical_half", "top")));
        final var doubled = NativeSlabGeometry.forState(new BlockState("waxed_weathered_double_cut_copper_slab", Map.of("minecraft:vertical_half", "bottom")));
        assertNotNull(lower);
        assertNotNull(upper);
        assertNotNull(doubled);
        assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63.5, 94), lower.primaryBoundsAt(-17, -64, 93));
        assertEquals(new CustomBlockVisual.Box(-17, -63.5, 93, -16, -63, 94), upper.primaryBoundsAt(-17, -64, 93));
        assertEquals(new CustomBlockVisual.Box(-17, -64, 93, -16, -63, 94), doubled.primaryBoundsAt(-17, -64, 93));
    }

    @Test
    void leavesOtherClassesAndInvalidHalfValuesToTheirExistingProvider() {
        assertNull(NativeSlabGeometry.forState(new BlockState("probe", "oak_slab", Map.of("minecraft:vertical_half", "top"))));
        assertNull(NativeSlabGeometry.forState(new BlockState("future_slab", Map.of("minecraft:vertical_half", "top"))));
        assertNull(NativeSlabGeometry.forState(new BlockState("oak_slab", Map.of("minecraft:vertical_half", "Top"))));
        assertNull(NativeSlabGeometry.forState(new BlockState("oak_slab", Map.of())));
    }

}
