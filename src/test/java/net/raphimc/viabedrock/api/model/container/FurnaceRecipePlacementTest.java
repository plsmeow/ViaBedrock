/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.NativeItemStacking;
import net.raphimc.viabedrock.api.model.container.block.BlastFurnaceContainer;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.block.SmokerContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ComponentItemStackingProperties;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptorType;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import org.junit.jupiter.api.Test;

import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestType;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FurnaceRecipePlacementTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_FINALIZED_REQUEST_WIRE", matches = ".+")
    void bulkPlacementEncodesTheFinalizedNativeCookingPayload() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_FINALIZED_REQUEST_WIRE")))).getAsJsonObject().getAsJsonObject("cooking");
        final var user = user();
        final var furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final var inventory = inventory(user);
        inventory.setItem(0, item(2, 7, 1000));
        inventory.setItem(9, item(2, 5, 1009));
        final var plan = plan(recipe("furnace", 2, 1), furnace, inventory, true, 64);
        assertNotNull(plan);
        final int requestId = reference.get("requestId").getAsInt();
        final var request = new ItemStackRequestInfo(requestId, plan.actions(requestId), List.of(), TextProcessingEventOrigin.unknown);
        final var codec = new ArrayType<>(new ItemStackRequestType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT)), BedrockTypes.UNSIGNED_VAR_INT);
        final var buffer = Unpooled.buffer();
        try {
            codec.write(buffer, new ItemStackRequestInfo[]{request});
            assertArrayEquals(HexFormat.of().parseHex(reference.get("wire").getAsString()), ByteBufUtil.getBytes(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void placementUsesEachStationsInputProviderAndLeavesCookingSlotsUntouched() {
        final UserConnection user = user();
        final FurnaceContainer[] furnaces = {
            new FurnaceContainer(user, (byte) 5, null, null),
            new BlastFurnaceContainer(user, (byte) 6, null, null),
            new SmokerContainer(user, (byte) 7, null, null)
        };
        final String[] tags = {"furnace", "blast_furnace", "smoker"};
        final ContainerEnumName[] providers = {
            ContainerEnumName.FurnaceIngredientContainer,
            ContainerEnumName.BlastFurnaceIngredientContainer, ContainerEnumName.SmokerIngredientContainer
        };
        for (int variant = 0; variant < furnaces.length; variant++) {
            final FurnaceContainer furnace = furnaces[variant];
            final InventoryContainer inventory = inventory(user);
            inventory.setItem(0, item(2, 4, 21));
            furnace.setItem(1, item(3, 20, 22));
            furnace.setItem(2, item(4, 6, 23));
            final FurnaceRecipePlacement.Plan plan = plan(recipe(tags[variant], 2, 1), furnace, inventory, false, 64);
            assertNotNull(plan);
            assertTrue(furnace.getItem(0).isEmpty());
            assertEquals(4, inventory.getItem(0).amount());
            final var action = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, plan.actions(-3).get(0));
            assertEquals(1, action.count());
            assertEquals(21, action.source().stackNetworkId());
            assertEquals(0, action.destination().stackNetworkId());
            assertEquals(providers[variant], action.destination().container().name());
            plan.apply(furnace, inventory);
            assertEquals(1, furnace.getItem(0).amount());
            assertEquals(3, inventory.getItem(0).amount());
            assertEquals(item(3, 20, 22), furnace.getItem(1));
            assertEquals(item(4, 6, 23), furnace.getItem(2));
            assertNull(plan(recipe(tags[(variant + 1) % tags.length], 2, 1), furnace, inventory, false, 64));
        }
    }

    @Test
    void bulkPlacementCombinesStacksAndUsesRequestReferencesAfterMutation() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        inventory.setItem(0, item(2, 3, 11));
        inventory.setItem(9, item(2, 20, 12));
        inventory.setItem(10, item(2, 60, 13));
        final var plan = plan(recipe("furnace", 2, 1), furnace, inventory, true, 64);
        assertNotNull(plan);
        final var actions = plan.actions(-3);
        assertEquals(3, actions.size());
        assertEquals(List.of(3, 20, 41), actions.stream()
                .map(action -> ((ItemStackRequestAction.PlaceAction) action).count()).toList());
        assertEquals(0, ((ItemStackRequestAction.PlaceAction) actions.get(0)).destination().stackNetworkId());
        assertEquals(-3, ((ItemStackRequestAction.PlaceAction) actions.get(1)).destination().stackNetworkId());
        assertEquals(-3, ((ItemStackRequestAction.PlaceAction) actions.get(2)).destination().stackNetworkId());
        plan.apply(furnace, inventory);
        assertEquals(64, furnace.getItem(0).amount());
        assertTrue(inventory.getItem(0).isEmpty());
        assertTrue(inventory.getItem(9).isEmpty());
        assertEquals(19, inventory.getItem(10).amount());
        assertEquals(13, inventory.getItem(10).netId());
    }

    @Test
    void existingInputIncrementsByRecipeCountAndBulkHonorsTheStackLimit() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        furnace.setItem(0, item(2, 5, 11));
        inventory.setItem(0, item(2, 64, 12));
        final var recipe = recipe("furnace", 2, 2);
        final var single = plan(recipe, furnace, inventory, false, 16);
        assertNotNull(single);
        single.apply(furnace, inventory);
        assertEquals(6, furnace.getItem(0).amount());
        assertEquals(63, inventory.getItem(0).amount());
        final var bulk = plan(recipe, furnace, inventory, true, 16);
        assertNotNull(bulk);
        bulk.apply(furnace, inventory);
        assertEquals(16, furnace.getItem(0).amount());
        assertEquals(53, inventory.getItem(0).amount());
        assertFalse(plan(recipe, furnace, inventory, true, 16).hasTransfers());
    }

    @Test
    void mismatchedInputCanMergeIntoFullInventoryBeforePlacement() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setItem(slot, item(9, 64, 100 + slot));
        }
        inventory.setItem(9, item(9, 60, 109));
        inventory.setItem(0, item(2, 3, 100));
        furnace.setItem(0, item(9, 4, 17));
        final var plan = plan(recipe("furnace", 2, 1), furnace, inventory, false, 64);
        assertNotNull(plan);
        assertEquals(4, furnace.getItem(0).amount());
        final var actions = plan.actions(-3);
        final var clear = (ItemStackRequestAction.PlaceAction) actions.get(0);
        assertEquals(109, clear.destination().stackNetworkId());
        assertEquals(4, clear.count());
        final var fill = (ItemStackRequestAction.PlaceAction) actions.get(1);
        assertEquals(-3, fill.destination().stackNetworkId());
        plan.apply(furnace, inventory);
        assertEquals(64, inventory.getItem(9).amount());
        assertEquals(2, inventory.getItem(0).amount());
        assertEquals(item(2, 1, 100), furnace.getItem(0));
    }

    @Test
    void clearingAcrossMultipleSlotsReferencesTheChangedSourceAndEmptyInput() {
        final var user = user();
        final var furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final var inventory = inventory(user);
        furnace.setItem(0, item(9, 64, 17));
        inventory.setItem(0, item(9, 60, 20));
        inventory.setItem(9, item(2, 3, 29));
        final var plan = plan(recipe("furnace", 2, 1), furnace, inventory, false, 64);
        assertNotNull(plan);
        final var actions = plan.actions(-7);
        assertEquals(3, actions.size());
        final var firstReturn = (ItemStackRequestAction.PlaceAction) actions.get(0);
        final var secondReturn = (ItemStackRequestAction.PlaceAction) actions.get(1);
        final var refill = (ItemStackRequestAction.PlaceAction) actions.get(2);
        assertEquals(4, firstReturn.count());
        assertEquals(17, firstReturn.source().stackNetworkId());
        assertEquals(20, firstReturn.destination().stackNetworkId());
        assertEquals(60, secondReturn.count());
        assertEquals(-7, secondReturn.source().stackNetworkId());
        assertEquals(0, secondReturn.destination().stackNetworkId());
        assertEquals(29, refill.source().stackNetworkId());
        assertEquals(-7, refill.destination().stackNetworkId());
        plan.apply(furnace, inventory);
        assertEquals(1, furnace.getItem(0).amount());
        assertEquals(64, inventory.getItem(0).amount());
        assertEquals(60, inventory.getItem(1).amount());
        assertEquals(2, inventory.getItem(9).amount());
    }

    @Test
    void failedClearOrMissingIngredientsNeverMutatesEitherInventory() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setItem(slot, item(9, 64, 100 + slot));
        }
        furnace.setItem(0, item(3, 4, 17));
        final BedrockItem[] previous = Arrays.stream(inventory.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
        assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64));
        assertArrayEquals(previous, inventory.getItems());
        assertEquals(item(3, 4, 17), furnace.getItem(0));
        inventory.setItem(0, BedrockItem.empty());
        assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64));
        assertTrue(inventory.getItem(0).isEmpty());
        assertEquals(item(3, 4, 17), furnace.getItem(0));
    }

    @Test
    void returnRejectsDamagedOccupiedStacksWithoutMutatingEitherInventory() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setItem(slot, item(9, 64, 100 + slot));
        }
        inventory.setItem(0, item(2, 3, 100));
        final var tag = new CompoundTag();
        tag.putInt("Damage", 1);
        final var destination = item(9, 60, 109);
        destination.setTag(tag.copy());
        inventory.setItem(9, destination);
        final var previous = item(9, 4, 17);
        previous.setTag(tag);
        furnace.setItem(0, previous);
        final BedrockItem[] before = Arrays.stream(inventory.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);

        assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64,
                new ComponentItemStackingProperties(64, null, false, true)));
        assertEquals(previous, furnace.getItem(0));
        assertArrayEquals(before, inventory.getItems());
    }

    @Test
    void broadIngredientSelectsUsableVariantAndBulkChoosesTheLargerStack() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        inventory.setItem(0, item(1, 1, 11));
        inventory.setItem(1, item(2, 64, 12));
        final var single = plan(recipe("furnace", 0, 2), furnace, inventory, false, 64);
        assertNotNull(single);
        single.apply(furnace, inventory);
        assertEquals(2, furnace.getItem(0).identifier());
        assertEquals(2, furnace.getItem(0).amount());
        furnace.setItem(0, BedrockItem.empty());
        final var bulk = plan(recipe("furnace", 0, 1), furnace, inventory, true, 64);
        bulk.apply(furnace, inventory);
        assertEquals(2, furnace.getItem(0).identifier());
        assertEquals(62, furnace.getItem(0).amount());
        assertEquals(1, inventory.getItem(0).amount());
    }

    @Test
    void variantsWithDifferentDataOrNbtCannotBeCombined() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        inventory.setItem(0, item(2, 1, 11));
        final BedrockItem different = item(2, 1, 12);
        different.setData((short) 1);
        inventory.setItem(1, different);
        assertNull(plan(recipe("furnace", 2, 2), furnace, inventory, false, 64));
        different.setData((short) 0);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("Damage", 1);
        different.setTag(tag);
        assertNull(plan(recipe("furnace", 2, 2), furnace, inventory, false, 64));
        inventory.getItem(0).setTag(tag.copy());
        final var plan = plan(recipe("furnace", 2, 2), furnace, inventory, false, 64);
        assertNotNull(plan);
        plan.apply(furnace, inventory);
        tag.putInt("Damage", 2);
        assertEquals(1, furnace.getItem(0).tag().getInt("Damage"));
    }

    @Test
    void placementUsesLargestDescriptorGroupBeforeEarlierSmallVariants() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        inventory.setItem(0, item(1, 4, 11));
        inventory.setItem(1, item(2, 2, 12));
        inventory.setItem(9, item(2, 3, 13));
        final var plan = plan(recipe("furnace", 0, 1), furnace, inventory, false, 64);
        assertNotNull(plan);
        final var action = (ItemStackRequestAction.PlaceAction) plan.actions(-3).getFirst();
        assertEquals(12, action.source().stackNetworkId());
        plan.apply(furnace, inventory);
        assertEquals(2, furnace.getItem(0).identifier());
        assertEquals(4, inventory.getItem(0).amount());
        assertEquals(1, inventory.getItem(1).amount());
    }

    @Test
    void placementExcludesGroupsSeededByEnchantmentListsOrLocks() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        for (final boolean enchanted : new boolean[]{true, false}) {
            final var blocked = item(2, 1, 11);
            final var tag = new CompoundTag();
            if (enchanted) {
                tag.put("ench", new ListTag<>(CompoundTag.class));
            } else {
                tag.putByte("minecraft:item_lock", (byte) 1);
            }
            blocked.setTag(tag);
            inventory.setItem(0, blocked);
            inventory.setItem(1, item(2, 64, 12));
            assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64));
            assertTrue(furnace.getItem(0).isEmpty());
            assertEquals(64, inventory.getItem(1).amount());
        }
    }

    @Test
    void nonemptyStacksRequireKnownPositiveServerIds() {
        final UserConnection user = user();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        final InventoryContainer inventory = inventory(user);
        for (final Integer id : Arrays.asList(null, 0, -3)) {
            final BedrockItem unknown = item(2, 8, 11);
            unknown.setNetId(id);
            inventory.setItem(0, unknown);
            assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64));
            furnace.setItem(0, unknown);
            inventory.setItem(0, item(2, 8, 12));
            assertNull(plan(recipe("furnace", 2, 1), furnace, inventory, false, 64));
            furnace.setItem(0, BedrockItem.empty());
        }
    }

    private static FurnaceRecipePlacement.Plan plan(final CraftingDataStorage recipe,
            final FurnaceContainer furnace, final InventoryContainer inventory, final boolean max, final int limit) {
        return plan(recipe, furnace, inventory, max, limit, new ComponentItemStackingProperties(limit, null, true, false));
    }

    private static FurnaceRecipePlacement.Plan plan(final CraftingDataStorage recipe,
            final FurnaceContainer furnace, final InventoryContainer inventory, final boolean max, final int limit,
            final ComponentItemStackingProperties properties) {
        return FurnaceRecipePlacement.plan(recipe, furnace, inventory, max, item -> limit,
                item -> new ItemRecipeKey(item.identifier(), item.data()),
                (source, destination) -> NativeItemStacking.canMerge(source, destination, properties, BedrockItem::data, values -> Set.of()),
                item -> ((ShapelessRecipe) recipe.recipe()).getIngredients().getFirst().matchesItem(null, item));
    }

    private static CraftingDataStorage recipe(final String tag, final int input, final int amount) {
        return new CraftingDataStorage(RecipeType.SHAPELESS, 7,
                new ShapelessRecipe("cooking", UUID.randomUUID(), tag, 0,
                        List.of(new TestDescriptor(input, amount)), List.of(new BedrockItem(4))), true);
    }

    private static BedrockItem item(final int id, final int amount, final int netId) {
        final BedrockItem item = new BedrockItem(id, (short) 0, (byte) amount);
        item.setNetId(netId);
        return item;
    }

    private static InventoryContainer inventory(final UserConnection user) {
        return new InventoryContainer(user) {
            @Override
            protected void onSlotChanged(final int slot, final BedrockItem previous, final BedrockItem current) {
            }
        };
    }

    private static UserConnection user() {
        return (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
    }

    private record TestDescriptor(int id, int amount) implements ItemDescriptor {
        @Override
        public ItemDescriptorType getType() {
            return ItemDescriptorType.ITEM_NAME;
        }

        @Override
        public boolean matchesItem(final UserConnection user, final BedrockItem item) {
            return !item.isEmpty() && (this.id == 0 || this.id == item.identifier());
        }

        @Override
        public ItemDescriptor withAmount(final int amount) {
            return new TestDescriptor(this.id, amount);
        }
    }

}
