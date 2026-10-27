/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model.recipe;

import java.util.UUID;

/** A server-enabled dynamic recipe whose inputs and result depend on item data. */
public final class MultiRecipe extends Recipe {

    public MultiRecipe(final UUID recipeId) {
        super(recipeId.toString(), recipeId, "", 0);
    }

}
