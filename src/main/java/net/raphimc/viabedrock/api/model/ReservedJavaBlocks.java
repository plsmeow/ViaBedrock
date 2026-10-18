/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.model;

import java.util.Map;

/**
 * Java blocks that a platform registered after the vanilla blocks to carry custom Bedrock blocks.
 *
 * @param blocks     the Java block registry ids of the reserved blocks
 * @param states     the Java block state ids of every state of those blocks
 * @param emptyModel the model for reserved states that no custom block uses
 */
public record ReservedJavaBlocks(Map<String, Integer> blocks, Map<BlockState, Integer> states, String emptyModel) {

    public boolean contains(final BlockState state) {
        return this.blocks.containsKey(state.namespacedIdentifier());
    }

}
