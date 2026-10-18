/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.block.EnchantmentContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CraftingRecipeSourcesTest {

    @Test
    void countsThePlayerGridAndInventoryWithoutArmorOffhandOrImplicitCursor() throws Exception {
        final var context = context();
        final var tracker = context.inventory;
        final var owner = tracker.getInventoryContainer();
        tracker.setCurrentContainer(owner);
        tracker.getHudContainer().setItem(28, item(2));
        owner.setItem(0, item(3));
        owner.setItem(9, item(5));
        tracker.getHudContainer().setItem(0, item(7));
        tracker.getArmorContainer().setItem(0, item(50));
        tracker.getOffhandContainer().setItem(0, item(50));
        assertEquals(10, context.items.countRecipeInputs(recipe(), owner, false).count());
        final var result = context.items.countRecipeInputs(recipe(), owner, true);
        assertEquals(17, result.count());
        assertEquals(List.of(
                new NativeRecipeCounter.Location(ContainerEnumName.CraftingInputContainer, 0),
                new NativeRecipeCounter.Location(ContainerEnumName.HotbarContainer, 0),
                new NativeRecipeCounter.Location(ContainerEnumName.InventoryContainer, 0),
                new NativeRecipeCounter.Location(ContainerEnumName.CursorContainer, 0)), result.rounds().getFirst().getFirst().sources());
        final var captured = tracker.craftingSources(owner, true);
        owner.getItem(0).setAmount(0);
        tracker.getHudContainer().getItem(28).setAmount(0);
        assertEquals(17, NativeRecipeCounter.count(recipe(), captured, ignored -> 1).count());
    }

    @Test
    void usesTheNineTableInputsAndRetainsCollectionRelativeSlots() throws Exception {
        final var context = context();
        final var tracker = context.inventory;
        final var table = new CraftingTableContainer(context.user, (byte) 5, null, null);
        tracker.setCurrentContainer(table);
        table.setItem(40, item(2));
        table.setItem(50, item(100));
        tracker.getHudContainer().setItem(28, item(100));
        tracker.getInventoryContainer().setItem(8, item(3));
        tracker.getInventoryContainer().setItem(35, item(5));
        final var result = context.items.countRecipeInputs(recipe(), table, false);
        assertEquals(10, result.count());
        assertEquals(List.of(
                new NativeRecipeCounter.Location(ContainerEnumName.CraftingInputContainer, 8),
                new NativeRecipeCounter.Location(ContainerEnumName.HotbarContainer, 8),
                new NativeRecipeCounter.Location(ContainerEnumName.InventoryContainer, 26)), result.rounds().getFirst().getFirst().sources());
    }

    @Test
    void refusesStaleOwnersAndContainersWithoutCraftingInputs() throws Exception {
        final var context = context();
        final var tracker = context.inventory;
        final var table = new CraftingTableContainer(context.user, (byte) 5, null, null);
        assertThrows(IllegalStateException.class, () -> tracker.craftingSources(table, false));
        tracker.setCurrentContainer(table);
        assertThrows(IllegalStateException.class, () -> tracker.craftingSources(table.copy(), false));
        assertThrows(IllegalStateException.class, () -> tracker.craftingSources(null, false));
        final var other = context();
        final var enchantment = new EnchantmentContainer(other.user, (byte) 5, null, null);
        other.inventory.setCurrentContainer(enchantment);
        assertThrows(IllegalArgumentException.class, () -> other.inventory.craftingSources(enchantment, false));
    }

    private static Context context() throws Exception {
        final var user = Mockito.mock(UserConnection.class);
        final var tracker = new InventoryTracker(user);
        final var requests = Mockito.mock(InventoryRequestTracker.class);
        Mockito.when(requests.isPredictingClick()).thenReturn(true);
        Mockito.when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        Mockito.when(user.get(InventoryTracker.class)).thenReturn(tracker);
        final var items = Mockito.mock(ItemRewriter.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(user).when(items).user();
        final var registry = ItemRewriter.class.getDeclaredField("registry");
        registry.setAccessible(true);
        registry.set(items, new ItemRegistry(new ItemEntry[]{new ItemEntry("test:ordinary", 1, false, ItemVersion.Legacy, null)}));
        return new Context(user, tracker, items);
    }

    private static BedrockItem item(final int amount) {
        return new BedrockItem(1, (short) 0, (byte) amount);
    }

    private static NativeRecipeCounter.Recipe recipe() {
        return new NativeRecipeCounter.Recipe() {
            @Override
            public int ingredientCount() {
                return 1;
            }

            @Override
            public boolean emptyIngredient(final int index) {
                return false;
            }

            @Override
            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return true;
            }
        };
    }

    private record Context(UserConnection user, InventoryTracker inventory, ItemRewriter items) { }

}
