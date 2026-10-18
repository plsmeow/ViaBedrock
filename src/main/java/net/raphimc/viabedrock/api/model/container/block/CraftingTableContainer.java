/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.api.model.container.block;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;

import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.ArrayList;
import java.util.List;

public final class CraftingTableContainer extends Container {

    public CraftingTableContainer(
            final UserConnection user,
            final byte containerId,
            final TextComponent title,
            final BlockPosition position) {
        super(
                user,
                containerId,
                ContainerType.WORKBENCH,
                title,
                position,
                10,
                CustomBlockTags.WORKBENCH);
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        if (slot >= 32 && slot <= 40) {
            return new FullContainerName(ContainerEnumName.CraftingInputContainer, null);
        }
        if (slot == 50) {
            return new FullContainerName(ContainerEnumName.CraftingOutputPreviewContainer, null);
        }
        throw new IllegalArgumentException("Invalid crafting table slot: " + slot);
    }

    @Override
    public int javaSlot(final int slot) {
        return slot == 50 ? 0 : slot >= 32 && slot <= 40 ? slot - 31 : super.javaSlot(slot);
    }

    @Override
    public int bedrockSlot(final int slot) {
        return slot == 0 ? 50 : slot >= 1 && slot <= 9 ? slot + 31 : super.bedrockSlot(slot);
    }

    @Override
    protected int itemIndex(final int slot) {
        return this.javaSlot(slot);
    }

    @Override
    public boolean handleClick(
            final int revision,
            final short javaSlot,
            final byte button,
            final ContainerInput action) {
        if (javaSlot != 0) {
            final boolean handled = super.handleClick(revision, javaSlot, button, action);
            if (handled && javaSlot >= 1 && javaSlot <= 9) {
                this.refreshOutput();
            }
            return handled;
        }
        if (action != ContainerInput.PICKUP && action != ContainerInput.QUICK_MOVE) {
            return false;
        }
        if (action == ContainerInput.PICKUP && button != 0) {
            return false;
        }

        final CraftingDataStorage recipe =
                this.user.get(CraftingDataTracker.class).getRecipeData(this, "crafting_table");
        if (recipe == null) {
            return false;
        }
        final BedrockItem result = result(recipe);
        if (result.isEmpty()) {
            return false;
        }
        final InventoryTracker inventory = this.user.get(InventoryTracker.class);
        final InventoryContainer player = inventory.getInventoryContainer();
        final boolean toInventory = action == ContainerInput.QUICK_MOVE;
        if (!toInventory && !inventory.getHudContainer().getItem(0).isEmpty()) {
            return false;
        }
        final int destination = toInventory ? firstEmptySlot(player) : 0;
        if (destination < 0) {
            return false;
        }

        final InventoryRequestTracker requests = this.user.get(InventoryRequestTracker.class);
        final int requestId = requests.nextRequestId();
        final List<ItemStackRequestAction> actions = new ArrayList<>();
        actions.add(new ItemStackRequestAction.CraftRecipeAction(recipe.networkId(), 1));
        for (int slot = 32; slot <= 40; slot++) {
            final BedrockItem ingredient = this.getItem(slot);
            if (ingredient.isEmpty()) {
                continue;
            }
            if (ingredient.netId() == null) {
                return false;
            }
            actions.add(
                    new ItemStackRequestAction.ConsumeAction(
                            1,
                            new ItemStackRequestSlotInfo(
                                    this.getFullContainerName(slot),
                                    (byte) slot,
                                    ingredient.netId())));
        }
        final FullContainerName targetName =
                toInventory
                        ? player.getFullContainerName(destination)
                        : inventory.getHudContainer().getFullContainerName(0);
        actions.add(
                new ItemStackRequestAction.PlaceAction(
                        result.amount(),
                        new ItemStackRequestSlotInfo(
                                new FullContainerName(
                                        ContainerEnumName.CreatedOutputContainer, null),
                                (byte) 50,
                                requestId),
                        new ItemStackRequestSlotInfo(targetName, (byte) destination, 0)));
        final ItemStackRequestInfo request =
                new ItemStackRequestInfo(
                        requestId, actions, List.of(), TextProcessingEventOrigin.unknown);
        final List<Container> snapshots =
                toInventory ? List.of(this.copy(), player.copy()) : List.of(this.copy());
        requests.addRequest(
                new InventoryRequestStorage(
                        request, revision, inventory.getHudContainer().copy(), snapshots));
        for (int slot = 32; slot <= 40; slot++) {
            final BedrockItem ingredient = this.getItem(slot);
            if (!ingredient.isEmpty()) {
                this.setItem(slot, this.itemAfterRemovingAmount(ingredient, 1));
            }
        }
        if (toInventory) {
            player.setItem(destination, result.copy());
        } else {
            inventory.getHudContainer().setItem(0, result.copy());
        }
        this.refreshOutput();
        PacketFactory.sendBedrockInventoryRequest(this.user, new ItemStackRequestInfo[] {request});
        return true;
    }

    public void refreshOutput() {
        final CraftingDataStorage recipe =
                this.user.get(CraftingDataTracker.class).getRecipeData(this, "crafting_table");
        this.setItem(50, recipe == null ? BedrockItem.empty() : result(recipe).copy());
        PacketFactory.sendJavaContainerSetContent(this.user, this);
    }

    private static BedrockItem result(final CraftingDataStorage data) {
        if (data.recipe() instanceof ShapedRecipe recipe) {
            return recipe.getResults().get(0);
        }
        if (data.recipe() instanceof ShapelessRecipe recipe) {
            return recipe.getResults().get(0);
        }
        return BedrockItem.empty();
    }

    private static int firstEmptySlot(final InventoryContainer inventory) {
        for (int slot = 9; slot < inventory.size(); slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

}
