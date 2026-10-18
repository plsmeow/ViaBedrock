/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.types.inventory;

import com.viaversion.viaversion.api.type.Type;

import io.netty.buffer.ByteBuf;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.InventoryTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;

public final class ItemStackActionType extends Type<ItemStackRequestAction> {

    private final Type<BedrockItem[]> results;

    public ItemStackActionType(final Type<BedrockItem> resultItem) {
        super(ItemStackRequestAction.class);
        this.results = new ArrayType<>(resultItem, BedrockTypes.UNSIGNED_VAR_INT);
    }

    @Override
    public ItemStackRequestAction read(final ByteBuf buffer) {
        throw new UnsupportedOperationException("Item stack requests are serverbound only");
    }

    @Override
    public void write(final ByteBuf buffer, final ItemStackRequestAction value) {
        final int actionType = value.getType().getValue();
        final int variant = actionType > 6 ? actionType - 2 : actionType;
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, variant);
        // The stable action byte retains two unused container actions at IDs 7 and 8.
        // The Cereal variant list omits them, so later variant indexes differ.
        buffer.writeByte(actionType);
        if (value instanceof ItemStackRequestAction.TakeAction action) {
            buffer.writeByte(action.count());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.source());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.destination());
        } else if (value instanceof ItemStackRequestAction.PlaceAction action) {
            buffer.writeByte(action.count());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.source());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.destination());
        } else if (value instanceof ItemStackRequestAction.SwapAction action) {
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.source());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.destination());
        } else if (value instanceof ItemStackRequestAction.DropAction action) {
            buffer.writeByte(action.count());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.item());
            buffer.writeBoolean(action.randomly());
        } else if (value instanceof ItemStackRequestAction.DestroyAction action) {
            buffer.writeByte(action.count());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.item());
        } else if (value instanceof ItemStackRequestAction.ConsumeAction action) {
            buffer.writeByte(action.count());
            InventoryTypes.ITEM_STACK_REQUEST_SLOT.write(buffer, action.item());
        } else if (value instanceof ItemStackRequestAction.CreateAction action) {
            buffer.writeByte(action.resultSlot());
        } else if (value instanceof ItemStackRequestAction.BeaconPaymentAction action) {
            BedrockTypes.VAR_INT.write(buffer, action.primaryEvent());
            BedrockTypes.VAR_INT.write(buffer, action.secondaryEvent());
        } else if (value instanceof ItemStackRequestAction.MineBlockAction action) {
            BedrockTypes.VAR_INT.write(buffer, action.hotbarSlot());
            BedrockTypes.VAR_INT.write(buffer, action.predictedDurability());
            BedrockTypes.INT_LE.write(buffer, action.stackNetworkId());
        } else if (value instanceof ItemStackRequestAction.CraftRecipeAction action) {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, action.recipeNetworkId());
            buffer.writeByte(action.numberOfRequestedCrafts());
        } else if (value instanceof ItemStackRequestAction.CraftRecipeAutoAction action) {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, action.recipeNetworkId());
            buffer.writeByte(action.numberOfRequestedCrafts());
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, action.ingredients().size());
            for (final ItemDescriptor ingredient : action.ingredients()) {
                writeIngredient(buffer, ingredient);
            }
        } else if (value instanceof ItemStackRequestAction.CraftCreativeAction action) {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, action.creativeItemNetworkId());
            buffer.writeByte(action.numberOfRequestedCrafts());
        } else if (value instanceof ItemStackRequestAction.CraftRecipeOptionalAction action) {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, action.recipeNetworkId());
            BedrockTypes.INT_LE.write(buffer, action.filteredStringIndex());
        } else if (value instanceof ItemStackRequestAction.CraftLoomAction action) {
            BedrockTypes.STRING.write(buffer, action.pattern());
            buffer.writeByte(action.timesCrafted());
        } else if (value instanceof ItemStackRequestAction.CraftResultsDeprecatedAction action) {
            this.results.write(buffer, action.resultItems().toArray(new BedrockItem[0]));
            buffer.writeByte(action.timesCrafted());
        } else {
            throw new IllegalArgumentException(
                    "Unsupported item stack action: " + value.getClass().getSimpleName());
        }
    }

    private static void writeIngredient(final ByteBuf buffer, final ItemDescriptor ingredient) {
        // StackRequest uses a descriptor union, unlike CraftingData's string map.
        final int type = ingredient.getType().getValue();
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, type);
        buffer.writeByte(type);
        switch (ingredient) {
            case ItemDescriptor.ItemNameDescriptor named -> {
                BedrockTypes.STRING.write(buffer, named.fullName());
                BedrockTypes.VAR_INT.write(buffer, named.auxValue());
            }
            case ItemDescriptor.MolangDescriptor molang -> {
                BedrockTypes.STRING.write(buffer, molang.tagExpression());
                buffer.writeShortLE(molang.molangVersion());
            }
            case ItemDescriptor.ItemTagDescriptor tag -> BedrockTypes.STRING.write(buffer, tag.itemTag());
            case ItemDescriptor.InvalidDescriptor _ -> { }
            default -> throw new IllegalArgumentException("Unsupported automatic craft ingredient");
        }
        buffer.writeShortLE(ingredient.amount());
    }

}
