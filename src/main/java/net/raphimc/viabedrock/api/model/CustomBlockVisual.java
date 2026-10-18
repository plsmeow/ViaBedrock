/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import java.util.List;
import java.util.Map;

/** Immutable render and shape information for one reserved Java block state. */
public record CustomBlockVisual(String bedrockState, int javaState, String terrainTexture, String modelJson, String renderMethod,
                                List<Box> collisionBoxes, List<Box> selectionBoxes, boolean occluding, int lightEmission, int lightDampening, Map<String, String> textures, Map<String, String> textureRenderMethods, CustomBlockOffset randomOffset) {

    public CustomBlockVisual {
        java.util.Objects.requireNonNull(randomOffset, "randomOffset");
        collisionBoxes = List.copyOf(collisionBoxes);
        selectionBoxes = List.copyOf(selectionBoxes);
        textures = Map.copyOf(textures);
        textureRenderMethods = Map.copyOf(textureRenderMethods);
    }

    /** Block-local bounds in Java block units, after the Bedrock component transformation. */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    }

}
