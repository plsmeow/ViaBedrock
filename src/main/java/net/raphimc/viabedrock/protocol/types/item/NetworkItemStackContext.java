/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.item;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;

/** Connection-owned construction from raw headers and descriptor conversion from constructed native Items. */
public interface NetworkItemStackContext {

    BedrockItem createNetworkItem(int identifier, short metadata, byte amount, int runtimeId);

    ItemRecipeKey recipeKey(BedrockItem item);

}
