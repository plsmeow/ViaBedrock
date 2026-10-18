/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;

import java.util.Objects;

/** Exact Item-definition and auxiliary bucket used before full output-stack matching. */
public record RecipeOutputKey(NativeItemDefinitions.Definition<?> definition, short metadata) {

    public RecipeOutputKey {
        Objects.requireNonNull(definition);
    }

}
