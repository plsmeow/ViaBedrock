/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.api.model.container.player.HudContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeRetentionTest {

    @Test
    void registeredGridKeepsTagAdmissionAndFirstNameResolutionAcrossRegistryReplacement() throws Exception {
        for (final ItemDescriptor descriptor : List.of(new ItemDescriptor.ItemNameDescriptor("test:input", 0),
                new ItemDescriptor.ItemTagDescriptor("test:ingredient"))) {
            final var initial = NativeRecipeOutputIndexTest.context(new ItemRegistry(new ItemEntry[]{
                new ItemEntry("test:other", 30000, false, ItemVersion.Legacy, null)
            }));
            final var grid = BedrockItem.emptyArray(4);
            grid[0] = new BedrockItem(30000);
            final var inventory = mock(InventoryTracker.class);
            final var hud = mock(HudContainer.class);
            when(initial.user().get(InventoryTracker.class)).thenReturn(inventory);
            when(inventory.getHudContainer()).thenReturn(hud);
            when(hud.getItem(anyInt())).thenAnswer(call -> grid[(int) call.getArgument(0) - 28]);
            when(initial.user().get(BlockStateRewriter.class).registeredBlockItemId(anyString())).thenReturn(null);
            final var owner = mock(InventoryContainer.class);
            final var tracker = initial.tracker();
            final var original = recipe(1, List.of(descriptor));
            tracker.updateCraftingDataList(List.of(original), true);
            final var retained = tracker.recipeIngredients(original);
            assertNull(tracker.getRecipeMatch(owner));

            final var replacement = NativeRecipeOutputIndexTest.context(taggedRegistry());
            when(initial.user().get(ItemRewriter.class)).thenReturn(replacement.items());
            grid[0] = new BedrockItem(30001);
            assertNull(tracker.getRecipeMatch(owner));
            tracker.updateUnlockedRecipes(2, List.of(original.recipe().getUniqueId()));
            tracker.updateCraftingDataList(List.of(original), false);
            assertSame(retained, tracker.recipeIngredients(original));
            assertNull(tracker.getRecipeMatch(owner));

            final var fresh = recipe(2, List.of(descriptor));
            tracker.updateCraftingDataList(List.of(fresh), false);
            assertSame(fresh, tracker.getRecipeMatch(owner).data());
            tracker.updateCraftingDataList(List.of(fresh), true);
            assertThrows(IllegalArgumentException.class, () -> tracker.recipeIngredients(original));
            assertNotSame(retained, tracker.recipeIngredients(fresh));
        }
    }

    @Test
    void eachAcceptedPositionOwnsItsDeferredResolutionAndClearCreatesNewOwners() {
        final var tracker = new CraftingDataTracker(mock(UserConnection.class));
        final var descriptor = new ItemDescriptor.ItemNameDescriptor("test:input", 0);
        final var data = recipe(1, List.of(descriptor, descriptor));
        tracker.updateCraftingDataList(List.of(data), true);
        final var first = tracker.recipeIngredients(data);
        assertInstanceOf(NativeRecipeDescriptor.Deferred.class, first.getFirst());
        assertNotSame(first.getFirst(), first.getLast());
        assertThrows(UnsupportedOperationException.class, first::clear);
        tracker.updateCraftingDataList(List.of(data), false);
        final var rejected = new CraftingDataStorage(RecipeType.SHAPED, 2,
                new ShapedRecipe(data.recipe().getUniqueId(), new UUID(0, 2), "crafting_table", 0, 1, 1,
                        List.of(new ItemDescriptor.ItemTagDescriptor("test:ingredient")), List.of(new BedrockItem(30000)), false), true);
        // Rejection precedes descriptor admission, so this context does not need an ItemRegistry.
        tracker.updateCraftingDataList(List.of(rejected), false);
        assertSame(first, tracker.recipeIngredients(data));
        assertThrows(IllegalArgumentException.class, () -> tracker.recipeIngredients(rejected));
        tracker.updateCraftingDataList(List.of(data), true);
        assertNotSame(first, tracker.recipeIngredients(data));
        assertNotSame(first.getFirst(), tracker.recipeIngredients(data).getFirst());
    }

    @Test
    void registeredGridUsesNativeSourceEligibilityBeforeRetainedMatching() throws Exception {
        final var context = NativeRecipeOutputIndexTest.context(taggedRegistry());
        final var tracker = context.tracker();
        final var data = recipe(1, List.of(new ItemDescriptor.ItemNameDescriptor("test:input", 0)));
        tracker.updateCraftingDataList(List.of(data), true);
        final var inventory = mock(InventoryTracker.class);
        final var hud = mock(HudContainer.class);
        when(context.user().get(InventoryTracker.class)).thenReturn(inventory);
        when(inventory.getHudContainer()).thenReturn(hud);
        final var source = new BedrockItem(30001);
        when(hud.getItem(anyInt())).thenAnswer(call -> (int) call.getArgument(0) == 28 ? source : BedrockItem.empty());
        final var owner = mock(InventoryContainer.class);
        assertSame(data, tracker.getRecipeMatch(owner).data());
        final var tag = new CompoundTag();
        tag.put("ench", new ListTag<>(CompoundTag.class));
        source.setTag(tag);
        assertNull(tracker.getRecipeMatch(owner));
        source.setTag(null);
        assertSame(data, tracker.getRecipeMatch(owner).data());
    }

    private static CraftingDataStorage recipe(final int id, final List<ItemDescriptor> ingredients) {
        return new CraftingDataStorage(RecipeType.SHAPED, id,
                new ShapedRecipe("test:" + id, new UUID(0, id), "crafting_table", 0, ingredients.size(), 1,
                        ingredients, List.of(new BedrockItem(30000)), false), true);
    }

    private static ItemRegistry taggedRegistry() {
        final var components = new CompoundTag();
        components.put("item_tags", new ListTag<>(List.of(new StringTag("test:ingredient"))));
        final var data = new CompoundTag();
        data.put("components", components);
        return new ItemRegistry(new ItemEntry[]{new ItemEntry("test:input", 30001, true, ItemVersion.DataDriven, data)});
    }

}
