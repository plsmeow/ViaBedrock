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
    void refreshesWhenTheSecondarySamplerChanges() {
        final var first = new CustomEntity.EvaluatedModel("default", "body", List.of("base", "mask"),
                java.util.Map.of(), false, 1F, null);
        final var changed = new CustomEntity.EvaluatedModel("default", "body", List.of("base", "other"),
                java.util.Map.of(), false, 1F, null);
        final List<CustomEntity.EvaluatedModel> current = new ArrayList<>(List.of(first));
        assertTrue(CustomEntity.replaceModels(current, List.of(changed)));
        assertEquals(1, current.size());
        assertEquals(changed, current.getFirst());
        assertFalse(CustomEntity.replaceModels(current, List.of(changed)));
    }

    @Test
    void removesPreviouslySelectedModelWhenNoControllerMatches() {
        final CustomEntity.EvaluatedModel model = new CustomEntity.EvaluatedModel("default", "body", List.of("skin"), java.util.Map.of(), false, 1F, org.cube.converter.data.bedrock.controller.BedrockRenderController.UvAnimation.IDENTITY);
        final List<CustomEntity.EvaluatedModel> current = new ArrayList<>(List.of(model));

        assertTrue(CustomEntity.replaceModels(current, List.of()));
        assertTrue(current.isEmpty());
        assertFalse(CustomEntity.replaceModels(current, List.of()));

        assertTrue(CustomEntity.replaceModels(current, List.of(model)));
        assertEquals(List.of(model), current);
        assertFalse(CustomEntity.replaceModels(current, List.of(model)));
    }

}
