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
package net.raphimc.viabedrock.api.model.container.player;

import com.viaversion.viaversion.api.connection.UserConnection;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;

public class HudContainer extends InventoryRedirectContainer {

    public HudContainer(final UserConnection user) {
        super(
                user,
                (byte) ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(),
                ContainerType.HUD,
                57);
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        final ContainerEnumName name =
            switch (slot) {
                case 0 -> ContainerEnumName.CursorContainer;
                case 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40 ->
                    ContainerEnumName.CraftingInputContainer;
                case 50 -> ContainerEnumName.CreatedOutputContainer;
                default ->
                            throw new IllegalArgumentException(
                                    "Unsupported player UI slot: " + slot);
            };
        return new FullContainerName(name, null);
    }

    @Override
    public boolean ownsBedrockSlot(final FullContainerName name, final int slot) {
        // Responses still reconcile grid slots that have no Java slot while no table is open.
        try {
            return name.equals(this.getFullContainerName(slot));
        } catch (final IllegalArgumentException exception) {
            return false;
        }
    }

    @Override
    public int bedrockSlot(final int javaSlot) {
        return javaSlot == 0 ? 50 : javaSlot + 27;
    }

    @Override
    public boolean setItem(final int slot, final BedrockItem item) {
        if (super.setItem(slot, item)) {
            return slot == 0 || (slot >= 28 && slot <= 40) || slot == 50;
        } else {
            return false;
        }
    }

    @Override
    public int javaSlot(final int slot) {
        if (slot == 50) {
            return 0;
        }
        if (slot >= 28 && slot <= 31) {
            return slot - 27;
        } else if (slot >= 32 && slot <= 40) {
            return -1; // The workbench grid has no player menu slot; the open table owns it.
        } else {
            return super.javaSlot(slot);
        }
    }

}
