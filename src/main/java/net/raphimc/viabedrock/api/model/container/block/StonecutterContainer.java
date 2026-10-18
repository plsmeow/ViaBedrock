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
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;

import java.util.ArrayList;
import java.util.List;

public final class StonecutterContainer extends Container {

    private List<CraftingDataStorage> availableRecipes = List.of();
    private int selectedRecipe;

    public StonecutterContainer(
            final UserConnection user,
            final byte containerId,
            final TextComponent title,
            final BlockPosition position) {
        super(
                user,
                containerId,
                ContainerType.STONECUTTER,
                title,
                position,
                2,
                "stonecutter_block",
                "stonecutter");
    }

    @Override
    public FullContainerName getFullContainerName(final int slot) {
        return switch (slot) {
            case 3 -> new FullContainerName(ContainerEnumName.StonecutterInputContainer, null);
            case 50 ->
                new FullContainerName(
                            ContainerEnumName.StonecutterResultPreviewContainer, null);
            default -> throw new IllegalArgumentException("Invalid stonecutter slot: " + slot);
        };
    }

    @Override
    public int javaSlot(final int slot) {
        return slot == 3 ? 0 : slot == 50 ? 1 : super.javaSlot(slot);
    }

    @Override
    public int bedrockSlot(final int slot) {
        return slot == 0 ? 3 : slot == 1 ? 50 : super.bedrockSlot(slot);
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
        if (javaSlot != 1) {
            final boolean handled = super.handleClick(revision, javaSlot, button, action);
            if (handled && javaSlot == 0) {
                this.refreshInput();
            }
            return handled;
        }
        if (action != ContainerInput.PICKUP && action != ContainerInput.QUICK_MOVE) {
            return false;
        }
        if (action == ContainerInput.PICKUP && button != 0) {
            return false;
        }
        this.updateRecipes();
        if (this.selectedRecipe < 0 || this.selectedRecipe >= this.availableRecipes.size()) {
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
        final CraftingDataStorage recipe = this.availableRecipes.get(this.selectedRecipe);
        final ShapelessRecipe shapeless = (ShapelessRecipe) recipe.recipe();
        final BedrockItem input = this.getItem(3);
        final BedrockItem result = shapeless.getResults().get(0);
        final int amount = shapeless.getIngredients().get(0).amount();
        if (input.netId() == null || input.amount() < amount || result.isEmpty()) {
            return false;
        }

        final InventoryRequestTracker requests = this.user.get(InventoryRequestTracker.class);
        final int requestId = requests.nextRequestId();
        final FullContainerName targetName =
                toInventory
                        ? player.getFullContainerName(destination)
                        : inventory.getHudContainer().getFullContainerName(0);
        final List<ItemStackRequestAction> actions =
                List.of(
                        new ItemStackRequestAction.CraftRecipeAction(recipe.networkId(), 1),
                        new ItemStackRequestAction.ConsumeAction(
                                amount,
                                new ItemStackRequestSlotInfo(
                                        this.getFullContainerName(3), (byte) 3, input.netId())),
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
        this.setItem(3, this.itemAfterRemovingAmount(input, amount));
        if (toInventory) {
            player.setItem(destination, result.copy());
        } else {
            inventory.getHudContainer().setItem(0, result.copy());
        }
        this.refreshInput();
        PacketFactory.sendBedrockInventoryRequest(this.user, new ItemStackRequestInfo[] {request});
        return true;
    }

    @Override
    public boolean handleButtonClick(final int button) {
        this.updateRecipes();
        if (button < 0 || button >= this.availableRecipes.size()) {
            return false;
        }
        this.selectedRecipe = button;
        this.refreshOutput();
        PacketFactory.sendBedrockStonecutterSelection(this.user, this.containerId(), button);
        return true;
    }

    public boolean applyServerSelection(final int recipeIndex) {
        this.updateRecipes();
        if (recipeIndex < -1 || recipeIndex >= this.availableRecipes.size()) {
            return false;
        }
        this.selectedRecipe = recipeIndex;
        this.refreshOutput();
        return true;
    }

    public void refreshInput() {
        this.updateRecipes();
        this.refreshOutput();
    }

    private void updateRecipes() {
        final BedrockItem input = this.getItem(3);
        final List<CraftingDataStorage> matches = new ArrayList<>();
        for (final CraftingDataStorage data : this.user.get(CraftingDataTracker.class).getCraftingDataList()) {
            if (!(data.recipe() instanceof ShapelessRecipe recipe)
                    || !"stonecutter".equals(recipe.getRecipeTag())
                    || recipe.getIngredients().size() != 1
                    || recipe.getResults().isEmpty()) {
                continue;
            }
            if (recipe.getIngredients().get(0).matchesItem(this.user, input)) {
                matches.add(data);
            }
        }
        this.availableRecipes = List.copyOf(matches);
        if (this.selectedRecipe >= this.availableRecipes.size()) {
            this.selectedRecipe = 0;
        }
    }

    private void refreshOutput() {
        final BedrockItem input = this.getItem(3);
        final ShapelessRecipe recipe = this.selectedRecipe < 0 || this.selectedRecipe >= this.availableRecipes.size() ? null
                : (ShapelessRecipe) this.availableRecipes.get(this.selectedRecipe).recipe();
        final BedrockItem result = recipe == null || input.amount() < recipe.getIngredients().get(0).amount()
                ? BedrockItem.empty() : recipe.getResults().get(0).copy();
        this.setItem(50, result);
        PacketFactory.sendJavaContainerSetContent(this.user, this);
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
