/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.entity;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CustomEntityModelSelectionTest {

    @Test
    void removesPreviouslySelectedModelWhenNoControllerMatches() {
        final CustomEntity.EvaluatedModel model = new CustomEntity.EvaluatedModel("default", "body", "skin");
        final List<CustomEntity.EvaluatedModel> current = new ArrayList<>(List.of(model));

        assertTrue(CustomEntity.replaceModels(current, List.of()));
        assertTrue(current.isEmpty());
        assertFalse(CustomEntity.replaceModels(current, List.of()));

        assertTrue(CustomEntity.replaceModels(current, List.of(model)));
        assertEquals(List.of(model), current);
        assertFalse(CustomEntity.replaceModels(current, List.of(model)));
    }

}
