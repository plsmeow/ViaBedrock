/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import java.util.List;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCrafting;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.BaseGameVersion;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeCraftingTest {

    @Test
    void skipsAllEmptyIngredientRecipesAndStillPlansTheNextValidRecipe() {
        final var f = new Fixture();
        f.set(0, item(1, 32, 10));
        assertNull(assertDoesNotThrow(() -> f.plan(recipe(0, 0, 0, 0), item(2, 4, null))));
        assertNotNull(f.plan(recipe(1), item(2, 4, null)));
        assertEquals(32, f.player().getItem(0).amount());
    }

    @Test
    void registeredRecipeDescriptorsKeepNamedWildcardsAndResolveTagIngredientsFromSource() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[] {
            new ItemEntry("minecraft:oak_log", 30001, false, ItemVersion.Legacy, null),
            new ItemEntry("minecraft:oak_planks", 30002, false, ItemVersion.Legacy, null),
            new ItemEntry("minecraft:stick", 30003, false, ItemVersion.Legacy, null),
            new ItemEntry("minecraft:wooden_sword", 30004, false, ItemVersion.Legacy, null)
        }, BaseGameVersion.parse("1.26.60"));
        final var context = NativeRecipeOutputIndexTest.context(registry);
        final var inventory = new InventoryTracker(context.user());
        final var requests = new InventoryRequestTracker(context.user());
        when(context.user().get(InventoryTracker.class)).thenReturn(inventory);
        when(context.user().get(InventoryRequestTracker.class)).thenReturn(requests);
        requests.setPredictingClick(true);
        final var table = new CraftingTableContainer(context.user(), (byte) 5, null, null);
        inventory.setCurrentContainer(table);
        final var log = registry.createDefinitionItem(registry.definition("minecraft:oak_log"), 0, 32, (definition, metadata) -> null);
        log.setNetId(10);
        final var planks = registry.createDefinitionItem(registry.definition("minecraft:oak_planks"), 0, 4, (definition, metadata) -> null);
        final var stick = registry.createDefinitionItem(registry.definition("minecraft:stick"), 0, 32, (definition, metadata) -> null);
        stick.setNetId(11);
        final var sword = registry.createDefinitionItem(registry.definition("minecraft:wooden_sword"), 0, 1, (definition, metadata) -> null);
        doAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == sword.identifier() ? 1 : 64)
                .when(context.items()).maxStackSize(any());
        final var plankRecipe = new CraftingDataStorage(RecipeType.SHAPELESS, 3587,
                new ShapelessRecipe("minecraft:oak_planks", new UUID(0, 1), "crafting_table", 0,
                        List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:oak_log", 32767)), List.of(planks)), true);
        final var swordRecipe = new CraftingDataStorage(RecipeType.SHAPED, 4603,
                new ShapedRecipe("minecraft:wooden_sword", new UUID(0, 2), "crafting_table", 0, 1, 3,
                        List.of(new ItemDescriptor.ItemTagDescriptor("minecraft:planks"),
                                new ItemDescriptor.ItemTagDescriptor("minecraft:planks"),
                                new ItemDescriptor.ItemNameDescriptor("minecraft:stick", 32767)), List.of(sword), false), true);
        context.tracker().updateCraftingDataList(List.of(plankRecipe, swordRecipe), true);
        inventory.getInventoryContainer().setItem(0, log);
        assertEquals(0, context.items().recipeDescriptor(log).metadata());
        final var plankPlan = NativeRecipeCrafting.plan(3587, context.tracker().playerRecipeCandidate(plankRecipe).recipe(),
                inventory.craftingSources(table, false), table, inventory, List.of(planks), context.items(),
                (index, source) -> context.tracker().craftDescriptor(plankRecipe, index, source));
        assertEquals(new ItemStackRequestAction.CraftRecipeAutoAction(3587, 16,
                List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:oak_log", 32767))), plankPlan.actions(-3).getFirst());
        final var sourcePlanks = planks.copy();
        sourcePlanks.setAmount(64);
        sourcePlanks.setNetId(12);
        inventory.getInventoryContainer().setItem(0, sourcePlanks);
        inventory.getInventoryContainer().setItem(1, stick);
        final var swordPlan = NativeRecipeCrafting.plan(4603, context.tracker().playerRecipeCandidate(swordRecipe).recipe(),
                inventory.craftingSources(table, false), table, inventory, List.of(sword), context.items(),
                (index, source) -> context.tracker().craftDescriptor(swordRecipe, index, source));
        assertNotNull(swordPlan, () -> "Source descriptor " + context.items().recipeDescriptor(sourcePlanks)
                + ", tags " + registry.tags(sourcePlanks));
        assertEquals(new ItemStackRequestAction.CraftRecipeAutoAction(4603, 1, List.of(
                new ItemDescriptor.ItemNameDescriptor("minecraft:oak_planks", 0),
                new ItemDescriptor.ItemNameDescriptor("minecraft:oak_planks", 0),
                new ItemDescriptor.ItemNameDescriptor("minecraft:stick", 32767))), swordPlan.actions(-3).getFirst());
    }

    @Test
    void craftsOneOutputStackAndPreservesAnUnrelatedCursorWhenInventoryHasRoom() {
        final var f = new Fixture();
        f.set(0, item(1, 32, 10));
        final var held = item(3, 7, 90);
        f.inventory.getHudContainer().setItem(0, held);
        final var plan = f.plan(recipe(1), item(2, 4, null));
        final var actions = plan.actions(-3);
        assertEquals(new ItemStackRequestAction.CraftRecipeAutoAction(3587, 16,
                List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:oak_log", 32767, 1))), actions.get(0));
        assertEquals(16, assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, actions.get(1)).timesCrafted());
        assertEquals(new ItemStackRequestAction.ConsumeAction(16, f.player().requestSlotInfo(0, 10)), actions.get(2));
        final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(3));
        assertEquals(64, place.count());
        assertEquals(f.player().requestSlotInfo(1, 0), place.destination());
        f.apply(plan);
        assertEquals(16, f.player().getItem(0).amount());
        assertEquals(64, f.player().getItem(1).amount());
        assertSame(held, f.inventory.getHudContainer().getItem(0));
        f.reject();
        assertEquals(32, f.player().getItem(0).amount());
        assertTrue(f.player().getItem(1).isEmpty());
        assertEquals(held, f.inventory.getHudContainer().getItem(0));
    }

    @Test
    void mergesBeforeUsingConsumedSourceSlotAndRestoresAllChangesOnRejection() {
        final var f = new Fixture();
        f.set(0, item(1, 2, 10));
        f.set(1, item(2, 63, 11));
        final var plan = f.plan(recipe(1), item(2, 4, null));
        final var actions = plan.actions(-3);
        final var merge = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(3));
        final var freed = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(4));
        assertEquals(1, merge.count());
        assertEquals(f.player().requestSlotInfo(1, 11), merge.destination());
        assertEquals(7, freed.count());
        assertEquals(f.player().requestSlotInfo(0, -3), freed.destination());
        f.apply(plan);
        assertEquals(7, f.player().getItem(0).amount());
        assertEquals(2, f.player().getItem(0).identifier());
        assertEquals(64, f.player().getItem(1).amount());
        f.reject();
        assertEquals(1, f.player().getItem(0).identifier());
        assertEquals(2, f.player().getItem(0).amount());
        assertEquals(63, f.player().getItem(1).amount());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2, 3})
    void partialInventoryAdmitsFullBatchAndReplacesAnyHeldStackWithOverflow(final int cursorId) {
        final var f = new Fixture();
        f.fill();
        f.set(0, item(1, 32, 10));
        f.set(1, item(2, 63, 11));
        final var cursor = cursorId == 0 ? BedrockItem.empty() : item(cursorId, 64, 90);
        f.inventory.getHudContainer().setItem(0, cursor);
        final var plan = f.plan(recipe(1), item(2, 4, null));
        final var actions = plan.actions(-3);
        assertEquals(16, assertInstanceOf(ItemStackRequestAction.CraftRecipeAutoAction.class, actions.getFirst()).numberOfRequestedCrafts());
        assertEquals(1, assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(3)).count());
        if (cursorId != 0) {
            assertEquals(new ItemStackRequestAction.DropAction(64, f.inventory.getHudContainer().requestSlotInfo(0, 90), false), actions.get(4));
        }
        final var take = assertInstanceOf(ItemStackRequestAction.TakeAction.class, actions.getLast());
        assertEquals(63, take.count());
        assertEquals(f.inventory.getHudContainer().requestSlotInfo(0, cursorId == 0 ? 0 : -3), take.destination());
        f.apply(plan);
        assertEquals(16, f.player().getItem(0).amount());
        assertEquals(64, f.player().getItem(1).amount());
        assertEquals(63, f.inventory.getHudContainer().getItem(0).amount());
        assertEquals(2, f.inventory.getHudContainer().getItem(0).identifier());
        f.reject();
        assertEquals(cursor, f.inventory.getHudContainer().getItem(0));
        assertEquals(32, f.player().getItem(0).amount());
    }

    @Test
    void checksCapacityBeforeConsumptionButUsesFreedSlotsAfterAnEmptyCursorAdmitsTheCraft() {
        final var f = new Fixture();
        f.fill();
        f.set(0, item(1, 16, 10));
        f.inventory.getHudContainer().setItem(0, item(3, 64, 90));
        assertNull(f.plan(recipe(1), item(2, 4, null)));
        f.inventory.getHudContainer().setItem(0, BedrockItem.empty());
        final var plan = f.plan(recipe(1), item(2, 4, null));
        final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, plan.actions(-3).getLast());
        assertEquals(64, place.count());
        assertEquals(f.player().requestSlotInfo(0, -3), place.destination());
        f.apply(plan);
        assertEquals(2, f.player().getItem(0).identifier());
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void capsNonstackableOutputAndUsesRequestIdForRepeatedConsumptionOfTheSameSource() {
        final var f = new Fixture();
        when(f.items.maxStackSize(any())).thenReturn(1);
        f.set(0, item(2, 64, 10));
        f.set(1, item(4, 32, 11));
        final var actions = f.plan(recipe(2, 2, 4), item(5, 1, null)).actions(-3);
        assertEquals(1, assertInstanceOf(ItemStackRequestAction.CraftRecipeAutoAction.class, actions.getFirst()).numberOfRequestedCrafts());
        assertEquals(new ItemStackRequestAction.ConsumeAction(1, f.player().requestSlotInfo(0, 10)), actions.get(2));
        assertEquals(new ItemStackRequestAction.ConsumeAction(1, f.player().requestSlotInfo(0, -3)), actions.get(3));
        assertEquals(new ItemStackRequestAction.ConsumeAction(1, f.player().requestSlotInfo(1, 11)), actions.get(4));
    }

    @Test
    void consumesTheGridBeforeInventoryAndNeverConsumesHeldIngredients() {
        final var f = new Fixture();
        f.inventory.getHudContainer().setItem(28, item(1, 2, 9));
        f.set(0, item(1, 2, 10));
        f.inventory.getHudContainer().setItem(0, item(1, 32, 90));
        final var plan = f.plan(recipe(1), item(2, 4, null));
        final var actions = plan.actions(-3);
        assertEquals(4, assertInstanceOf(ItemStackRequestAction.CraftRecipeAutoAction.class, actions.getFirst()).numberOfRequestedCrafts());
        assertEquals(new ItemStackRequestAction.ConsumeAction(2, f.inventory.getHudContainer().requestSlotInfo(28, 9)), actions.get(2));
        assertEquals(new ItemStackRequestAction.ConsumeAction(2, f.player().requestSlotInfo(0, 10)), actions.get(3));
        f.apply(plan);
        assertTrue(f.inventory.getHudContainer().getItem(28).isEmpty());
        assertEquals(32, f.inventory.getHudContainer().getItem(0).amount());
    }

    @Test
    void usesTheFirstDescriptorAllocationRoundInsteadOfTheCombinedDisplayedQuantity() {
        final var f = new Fixture();
        f.set(0, item(2, 30, 10));
        f.set(1, item(6, 2, 11));
        final var recipe = new NativeRecipeCounter.Recipe() {
            public int ingredientCount() {
                return 9;
            }

            public boolean emptyIngredient(final int index) {
                return index == 4;
            }

            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return index != 4 && (item.identifier() == 2 || item.identifier() == 6);
            }
        };
        final var sources = f.inventory.craftingSources(f.player(), false);
        assertEquals(4, NativeRecipeCounter.count(recipe, sources, item -> item.identifier()).count());
        final var plan = f.plan(recipe, item(7, 1, null));
        assertEquals(3, assertInstanceOf(ItemStackRequestAction.CraftRecipeAutoAction.class, plan.actions(-3).getFirst()).numberOfRequestedCrafts());
        f.apply(plan);
        assertEquals(6, f.player().getItem(0).amount());
        assertEquals(2, f.player().getItem(1).amount());
    }

    @Test
    void mapsWorkbenchInputsToTheirRealSlotsAndRollsBackBothGridAndInventory() {
        final var f = new Fixture();
        f.inventory.setCurrentContainerClosed(false);
        final var table = new CraftingTableContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(table);
        table.setItem(40, item(1, 2, 9));
        f.set(0, item(1, 2, 10));
        final var plan = NativeRecipeCrafting.plan(3587, recipe(1), f.inventory.craftingSources(table, false),
                table, f.inventory, List.of(item(2, 4, null)), f.items, (index, source) -> source);
        final var actions = plan.actions(-3);
        assertEquals(new ItemStackRequestAction.ConsumeAction(2, table.requestSlotInfo(40, 9)), actions.get(2));
        final var request = new ItemStackRequestInfo(-3, actions, List.of(), TextProcessingEventOrigin.unknown);
        f.requests.addRequest(new InventoryRequestStorage(request, 0, f.inventory.getHudContainer().copy(), List.of(table.copy(), f.player().copy())));
        plan.apply();
        f.requests.getRequest(-3).capturePrediction(f.inventory);
        assertTrue(table.getItem(40).isEmpty());
        assertEquals(16, f.player().getItem(0).amount());
        f.reject();
        assertEquals(2, table.getItem(40).amount());
        assertEquals(9, table.getItem(40).netId());
        assertEquals(2, f.player().getItem(0).amount());
        assertEquals(1, f.player().getItem(0).identifier());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void refusesToConsumeUnconfirmedOrLockedIngredients(final int lock) {
        final var f = new Fixture();
        final var source = item(1, 32, lock == 0 ? null : 10);
        if (lock != 0) {
            final var tag = new CompoundTag();
            tag.putByte("minecraft:item_lock", (byte) lock);
            source.setTag(tag);
        }
        f.set(0, source);
        assertNull(f.plan(recipe(1), item(2, 4, null)));
        assertSame(source, f.player().getItem(0));
    }

    @Test
    void returnsSixCakesWorthOfBucketsInChunksAndMergesAgainBeforeUsingAnotherFreedSlot() {
        final var f = new Fixture();
        when(f.items.maxStackSize(any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 13 ? 16 : 64);
        for (int slot = 0; slot < 18; slot++) {
            f.set(slot, item(8, 1, slot + 100));
        }
        f.set(18, item(9, 12, 118));
        f.set(19, item(10, 6, 119));
        f.set(20, item(11, 18, 120));
        f.set(21, item(13, 15, 121));
        final var results = List.of(item(12, 1, null), item(13, 3, null));
        final var plan = NativeRecipeCrafting.plan(3415, recipe(8, 8, 8, 9, 10, 9, 11, 11, 11),
                f.inventory.craftingSources(f.player(), false), f.player(), f.inventory, results, f.items, (index, source) -> source);
        final var actions = plan.actions(-3);
        assertEquals(6, assertInstanceOf(ItemStackRequestAction.CraftRecipeAutoAction.class, actions.getFirst()).numberOfRequestedCrafts());
        assertEquals(new ItemStackRequestAction.CraftResultsDeprecatedAction(results, 6), actions.get(1));
        final var created = createdOutput(-3);
        assertEquals(List.of(
                new ItemStackRequestAction.CreateAction(1),
                new ItemStackRequestAction.PlaceAction(1, created, f.player().requestSlotInfo(21, 121)),
                new ItemStackRequestAction.PlaceAction(15, created, f.player().requestSlotInfo(0, -3)),
                new ItemStackRequestAction.CreateAction(1),
                new ItemStackRequestAction.PlaceAction(1, created, f.player().requestSlotInfo(0, -3)),
                new ItemStackRequestAction.PlaceAction(1, created, f.player().requestSlotInfo(1, -3)),
                new ItemStackRequestAction.CreateAction(0),
                new ItemStackRequestAction.PlaceAction(6, created, f.player().requestSlotInfo(2, -3))),
                actions.subList(actions.size() - 8, actions.size()));
        f.apply(plan);
        assertEquals(item(13, 16, null), f.player().getItem(0));
        assertEquals(item(13, 1, null), f.player().getItem(1));
        assertEquals(item(12, 6, null), f.player().getItem(2));
        assertEquals(16, f.player().getItem(21).amount());
        f.reject();
        for (int slot = 0; slot < 18; slot++) {
            assertEquals(item(8, 1, slot + 100), f.player().getItem(slot));
        }
        assertEquals(12, f.player().getItem(18).amount());
        assertEquals(6, f.player().getItem(19).amount());
        assertEquals(18, f.player().getItem(20).amount());
        assertEquals(item(13, 15, 121), f.player().getItem(21));
    }

    @Test
    void dropsReturnedBottlesFromCreatedOutputWhenInventoryIsFullAndTakesOnlyHoneyBlocksOnCursor() {
        final var f = new Fixture();
        f.fill();
        f.inventory.setCurrentContainerClosed(false);
        final var table = new CraftingTableContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(table);
        for (final int slot : new int[] {32, 33, 35, 36}) {
            table.setItem(slot, item(14, 4, slot + 100));
        }
        final var plan = NativeRecipeCrafting.plan(4239, recipe(14, 14, 14, 14),
                f.inventory.craftingSources(table, false), table, f.inventory,
                List.of(item(15, 1, null), item(16, 4, null)), f.items, (index, source) -> source);
        final var actions = plan.actions(-3);
        final var created = createdOutput(-3);
        assertEquals(List.of(
                new ItemStackRequestAction.CreateAction(1),
                new ItemStackRequestAction.DropAction(16, created, false),
                new ItemStackRequestAction.CreateAction(0),
                new ItemStackRequestAction.TakeAction(4, created, f.inventory.getHudContainer().requestSlotInfo(0, 0))),
                actions.subList(actions.size() - 4, actions.size()));
        f.apply(plan, table);
        for (final int slot : new int[] {32, 33, 35, 36}) {
            assertTrue(table.getItem(slot).isEmpty());
        }
        for (int slot = 0; slot < 36; slot++) {
            assertEquals(item(3, 64, slot + 100), f.player().getItem(slot));
        }
        assertEquals(item(15, 4, null), f.inventory.getHudContainer().getItem(0));
        f.reject();
        for (final int slot : new int[] {32, 33, 35, 36}) {
            assertEquals(item(14, 4, slot + 100), table.getItem(slot));
        }
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void returnedBottlesUseTheConsumedInventorySlotBeforeHoneyBlocksOverflowOntoCursor() {
        final var f = new Fixture();
        f.fill();
        f.set(0, item(14, 16, 10));
        final var plan = NativeRecipeCrafting.plan(4239, recipe(14, 14, 14, 14),
                f.inventory.craftingSources(f.player(), false), f.player(), f.inventory,
                List.of(item(15, 1, null), item(16, 4, null)), f.items, (index, source) -> source);
        final var actions = plan.actions(-3);
        final var created = createdOutput(-3);
        assertEquals(List.of(
                new ItemStackRequestAction.CreateAction(1),
                new ItemStackRequestAction.PlaceAction(16, created, f.player().requestSlotInfo(0, -3)),
                new ItemStackRequestAction.CreateAction(0),
                new ItemStackRequestAction.TakeAction(4, created, f.inventory.getHudContainer().requestSlotInfo(0, 0))),
                actions.subList(actions.size() - 4, actions.size()));
        f.apply(plan);
        assertEquals(item(16, 16, null), f.player().getItem(0));
        assertEquals(item(15, 4, null), f.inventory.getHudContainer().getItem(0));
        f.reject();
        assertEquals(item(14, 16, 10), f.player().getItem(0));
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
    }

    private static ItemStackRequestSlotInfo createdOutput(final int id) {
        return new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, id);
    }

    private static NativeRecipeCounter.Recipe recipe(final int... ingredients) {
        return new NativeRecipeCounter.Recipe() {
            public int ingredientCount() {
                return ingredients.length;
            }

            public boolean emptyIngredient(final int index) {
                return ingredients[index] == 0;
            }

            public boolean matchesIngredient(final int index, final BedrockItem item) {
                return item.identifier() == ingredients[index];
            }
        };
    }

    private static BedrockItem item(final int id, final int count, final Integer networkId) {
        final var item = new BedrockItem(id);
        item.setAmount(count);
        item.setNetId(networkId);
        return item;
    }

    private static final class Fixture {

        final UserConnection user = mock(UserConnection.class);
        final InventoryTracker inventory = new InventoryTracker(this.user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        final ItemRewriter items = mock(ItemRewriter.class);

        Fixture() {
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            when(this.user.get(InventoryRequestTracker.class)).thenReturn(this.requests);
            when(this.user.get(ItemRewriter.class)).thenReturn(this.items);
            this.requests.setPredictingClick(true);
            this.inventory.setCurrentContainer(this.player());
            when(this.items.maxStackSize(any())).thenReturn(64);
            when(this.items.canMerge(any(), any())).thenAnswer(call ->
                    ((BedrockItem) call.getArgument(0)).identifier() == ((BedrockItem) call.getArgument(1)).identifier());
            when(this.items.recipeKey(any())).thenAnswer(call -> new ItemRecipeKey(((BedrockItem) call.getArgument(0)).identifier(), (short) 0));
            when(this.items.recipeDescriptor(any())).thenAnswer(call -> {
                final int id = ((BedrockItem) call.getArgument(0)).identifier();
                final var definition = mock(NativeItemDefinitions.Definition.class);
                when(definition.identifier()).thenReturn(switch (id) {
                    case 1 -> "minecraft:oak_log";
                    case 2 -> "minecraft:oak_planks";
                    case 4 -> "minecraft:stick";
                    case 8 -> "minecraft:milk_bucket";
                    case 9 -> "minecraft:sugar";
                    case 10 -> "minecraft:egg";
                    case 11 -> "minecraft:wheat";
                    case 14 -> "minecraft:honey_bottle";
                    default -> "minecraft:stone";
                });
                return new ItemRecipeDescriptor(definition, (short) (id == 2 ? 0 : 32767));
            });
        }

        Container player() {
            return this.inventory.getInventoryContainer();
        }

        void set(final int slot, final BedrockItem item) {
            this.player().setItem(slot, item);
        }

        void fill() {
            for (int slot = 0; slot < 36; slot++) {
                this.set(slot, item(3, 64, slot + 100));
            }
        }

        NativeRecipeCrafting.Plan plan(final NativeRecipeCounter.Recipe recipe, final BedrockItem output) {
            return NativeRecipeCrafting.plan(3587, recipe, this.inventory.craftingSources(this.player(), false),
                    this.player(), this.inventory, List.of(output), this.items, (index, source) -> source);
        }

        void apply(final NativeRecipeCrafting.Plan plan) {
            this.apply(plan, this.player());
        }

        void apply(final NativeRecipeCrafting.Plan plan, final Container owner) {
            final var request = new ItemStackRequestInfo(-3, plan.actions(-3), List.of(), TextProcessingEventOrigin.unknown);
            this.requests.addRequest(new InventoryRequestStorage(request, 0, this.inventory.getHudContainer().copy(),
                    owner == this.player() ? List.of(this.player().copy()) : List.of(owner.copy(), this.player().copy())));
            plan.apply();
            this.requests.getRequest(-3).capturePrediction(this.inventory);
        }

        void reject() {
            this.requests.restoreRejectedRequest(this.requests.getRequest(-3));
        }
    }

}
