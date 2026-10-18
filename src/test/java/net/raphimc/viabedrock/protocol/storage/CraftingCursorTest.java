/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.api.model.container.Container;

import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CraftingCursorTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void repeatedPickupMergesResultsUsingConfirmedCursorIdentityAndRollsBack(final boolean table) {
        final Fixture fixture = new Fixture(table);
        final List<ItemStackRequestInfo> sent = new ArrayList<>();
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        final var request = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                        sent.add(request);
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.PICKUP));
            assertEquals(4, fixture.cursor().amount());
            assertEquals(1, fixture.ingredient().amount());
            fixture.confirm(sent.getFirst(), 4, 23, 1, 18);
            assertFalse(fixture.requests.hasPending());

            assertTrue(fixture.output.handleClick(1, (short) 0, (byte) 0, ContainerInput.PICKUP));
            assertEquals(8, fixture.cursor().amount());
            assertTrue(fixture.ingredient().isEmpty());
            final var request = sent.getLast();
            final var craft = assertInstanceOf(ItemStackRequestAction.CraftRecipeAction.class, request.actions().get(0));
            final var consume = assertInstanceOf(ItemStackRequestAction.ConsumeAction.class, request.actions().get(2));
            final var place = assertInstanceOf(ItemStackRequestAction.TakeAction.class, request.actions().get(3));
            assertEquals(1, craft.numberOfRequestedCrafts());
            assertEquals(1, consume.count());
            assertEquals(18, consume.item().stackNetworkId());
            assertEquals(4, place.count());
            assertEquals(23, place.destination().stackNetworkId());

            fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
            assertEquals(4, fixture.cursor().amount());
            assertEquals(23, fixture.cursor().netId());
            assertEquals(1, fixture.ingredient().amount());
            assertEquals(18, fixture.ingredient().netId());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void refusesIncompatibleFullOrUnconfirmedCursorWithoutConsumingInputs(final boolean table) {
        final Fixture fixture = new Fixture(table);
        try (var packets = mockStatic(PacketFactory.class)) {
            for (final BedrockItem cursor : List.of(item(3, 4, 23), item(2, 61, 23), item(2, 4, null))) {
                fixture.inventory.getHudContainer().setItem(0, cursor);
                assertFalse(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.PICKUP));
                assertEquals(cursor, fixture.cursor());
                assertEquals(2, fixture.ingredient().amount());
            }
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()), never());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shiftPickupStillCraftsBothLogsInOneRequest(final boolean table) {
        final Fixture fixture = new Fixture(table);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertEquals(8, fixture.inventory.getInventoryContainer().getItem(0).amount());
            assertTrue(fixture.cursor().isEmpty());
            assertTrue(fixture.ingredient().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rightPickupSelectsPrimaryBeforeReturningBottlesAndRestoresEveryCollection(final boolean table) {
        final var fixture = Fixture.honey(table);
        try (var packets = mockStatic(PacketFactory.class)) {
            final var sent = new ArrayList<ItemStackRequestInfo>();
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent.addAll(Arrays.asList((ItemStackRequestInfo[]) call.getArgument(1)));
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 1, ContainerInput.PICKUP));
            final var request = sent.getFirst();
            final var tail = request.actions().subList(request.actions().size() - 4, request.actions().size());
            assertEquals(new ItemStackRequestAction.CreateAction(0), tail.get(0));
            final var take = assertInstanceOf(ItemStackRequestAction.TakeAction.class, tail.get(1));
            assertEquals(1, take.count());
            assertEquals(ContainerEnumName.CreatedOutputContainer, take.source().container().name());
            assertEquals(fixture.inventory.getHudContainer().requestSlotInfo(0, 0), take.destination());
            assertEquals(new ItemStackRequestAction.CreateAction(1), tail.get(2));
            final var bottles = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, tail.get(3));
            assertEquals(4, bottles.count());
            assertEquals(fixture.inventory.getInventoryContainer().requestSlotInfo(0, 0), bottles.destination());
            assertEquals(1, fixture.cursor().amount());
            assertEquals(4, fixture.inventory.getInventoryContainer().getItem(0).amount());
            assertEquals(3, fixture.ingredient().amount());
            fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
            assertTrue(fixture.cursor().isEmpty());
            assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
            assertEquals(4, fixture.ingredient().amount());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shiftCraftsAllInputsInOnePacketWithLinkedStackSizedRequests(final boolean table) {
        final var fixture = new Fixture(table);
        fixture.grid.setItem(fixture.gridSlot, item(1, 31, 19));
        fixture.inventory.getInventoryContainer().setItem(0, item(2, 4, 23));
        try (var packets = mockStatic(PacketFactory.class)) {
            final var sent = new ArrayList<ItemStackRequestInfo>();
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent.addAll(Arrays.asList((ItemStackRequestInfo[]) call.getArgument(1)));
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertEquals(2, sent.size());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()), times(1));
            packets.verify(() -> PacketFactory.sendJavaContainerSetContent(fixture.user, fixture.output), times(1));
            assertEquals(16, assertInstanceOf(ItemStackRequestAction.CraftRecipeAction.class, sent.getFirst().actions().getFirst()).numberOfRequestedCrafts());
            assertEquals(15, assertInstanceOf(ItemStackRequestAction.CraftRecipeAction.class, sent.getLast().actions().getFirst()).numberOfRequestedCrafts());
            for (final var request : sent) {
                assertEquals(1, assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, request.actions().get(1)).timesCrafted());
            }
            final var first = sent.getFirst();
            assertEquals(60, assertInstanceOf(ItemStackRequestAction.PlaceAction.class, first.actions().get(3)).count());
            assertEquals(4, assertInstanceOf(ItemStackRequestAction.PlaceAction.class, first.actions().get(4)).count());
            final var last = sent.getLast();
            assertEquals(first.requestId(), assertInstanceOf(ItemStackRequestAction.ConsumeAction.class, last.actions().get(2)).item().stackNetworkId());
            assertEquals(first.requestId(), assertInstanceOf(ItemStackRequestAction.PlaceAction.class, last.actions().get(3)).destination().stackNetworkId());
            assertTrue(fixture.ingredient().isEmpty());
            assertEquals(64, fixture.inventory.getInventoryContainer().getItem(0).amount());
            assertEquals(64, fixture.inventory.getInventoryContainer().getItem(1).amount());
            assertTrue(fixture.cursor().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shiftCraftReturnsEveryBottleFromTheWholeGrid(final boolean table) {
        final var fixture = Fixture.honey(table);
        try (var packets = mockStatic(PacketFactory.class)) {
            final var sent = new ArrayList<ItemStackRequestInfo>();
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent.addAll(Arrays.asList((ItemStackRequestInfo[]) call.getArgument(1)));
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertEquals(1, sent.size());
            final var actions = sent.getFirst().actions();
            assertEquals(4, assertInstanceOf(ItemStackRequestAction.CraftRecipeAction.class, actions.getFirst()).numberOfRequestedCrafts());
            assertEquals(1, assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, actions.get(1)).timesCrafted());
            assertEquals(16, assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.getLast()).count());
            assertEquals(item(2, 4, sent.getFirst().requestId()), fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(item(4, 16, sent.getFirst().requestId()), fixture.inventory.getInventoryContainer().getItem(1));
            assertTrue(fixture.cursor().isEmpty());
            assertTrue(fixture.ingredient().isEmpty());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shiftCraftUsesCombinedPartialStackCapacityAndPreservesUnrelatedCursor(final boolean table) {
        final var fixture = Fixture.honey(table);
        fixture.fillInventory();
        final var player = fixture.inventory.getInventoryContainer();
        player.setItem(0, item(2, 63, 80));
        player.setItem(1, item(2, 63, 81));
        final var held = item(3, 7, 90);
        fixture.inventory.getHudContainer().setItem(0, held);
        try (var packets = mockStatic(PacketFactory.class)) {
            final var sent = new ArrayList<ItemStackRequestInfo>();
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent.addAll(Arrays.asList((ItemStackRequestInfo[]) call.getArgument(1)));
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertEquals(1, sent.size());
            final var actions = sent.getFirst().actions();
            assertEquals(2, assertInstanceOf(ItemStackRequestAction.CraftRecipeAction.class, actions.getFirst()).numberOfRequestedCrafts());
            final var first = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(actions.size() - 4));
            final var second = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(actions.size() - 3));
            assertEquals(player.requestSlotInfo(0, 80), first.destination());
            assertEquals(player.requestSlotInfo(1, 81), second.destination());
            assertEquals(1, first.count());
            assertEquals(1, second.count());
            final var drop = assertInstanceOf(ItemStackRequestAction.DropAction.class, actions.getLast());
            assertEquals(8, drop.count());
            assertEquals(ContainerEnumName.CreatedOutputContainer, drop.item().container().name());
            assertFalse(drop.randomly());
            assertEquals(2, fixture.ingredient().amount());
            assertSame(held, fixture.cursor());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pickupFillsPartialReturnedBottleStackBeforeDroppingTheRemainder(final boolean table) {
        final var fixture = Fixture.honey(table);
        fixture.fillInventory();
        fixture.inventory.getInventoryContainer().setItem(0, item(4, 63, 80));
        try (var packets = mockStatic(PacketFactory.class)) {
            final var sent = new ArrayList<ItemStackRequestInfo>();
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent.addAll(Arrays.asList((ItemStackRequestInfo[]) call.getArgument(1)));
                        return null;
                    });
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.PICKUP));
            final var actions = sent.getFirst().actions();
            assertEquals(1, assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(actions.size() - 2)).count());
            assertEquals(3, assertInstanceOf(ItemStackRequestAction.DropAction.class, actions.getLast()).count());
            assertEquals(64, fixture.inventory.getInventoryContainer().getItem(0).amount());
            assertEquals(1, fixture.cursor().amount());
        }
    }

    @Test
    void shiftCraftKeepsStacksRejectedByNativeItemCompatibility() {
        final var fixture = new Fixture(false);
        final var restricted = item(2, 60, 80);
        restricted.setCanPlace(new String[] {"minecraft:stone"});
        fixture.inventory.getInventoryContainer().setItem(0, restricted);
        doReturn(false).when(fixture.items).canMerge(any(), same(restricted));
        try (var packets = mockStatic(PacketFactory.class)) {
            assertTrue(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertSame(restricted, fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(8, fixture.inventory.getInventoryContainer().getItem(1).amount());
        }
    }

    @Test
    void shiftCraftRefusesRecipesWithoutConsumedInputs() {
        final var fixture = new Fixture(false, List.of(item(2, 1, null)), new int[4], new int[4]);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertFalse(fixture.output.handleClick(0, (short) 0, (byte) 0, ContainerInput.QUICK_MOVE));
            assertFalse(fixture.requests.hasPending());
            packets.verifyNoInteractions();
        }
    }

    private static BedrockItem item(final int id, final int count, final Integer netId) {
        final BedrockItem item = new BedrockItem(id);
        item.setAmount(count);
        item.setNetId(netId);
        return item;
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final ItemRewriter items = mock(ItemRewriter.class);
        private final Container output;
        private final Container grid;
        private final int gridSlot;

        private Fixture(final boolean table) {
            this(table, List.of(item(2, 4, null)), new int[] {1, 0, 0, 0}, new int[] {2, 0, 0, 0});
        }

        private Fixture(final boolean table, final List<BedrockItem> results, final int[] amounts, final int[] counts) {
            this.output = table ? new CraftingTableContainer(this.user, (byte) 5, null, null)
                    : this.inventory.getInventoryContainer();
            this.grid = table ? this.output : this.inventory.getHudContainer();
            this.gridSlot = table ? 32 : 28;
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.requests.setPredictingClick(true);
            this.inventory.setCurrentContainer(this.output);
            when(this.items.maxStackSize(any())).thenReturn(64);
            when(this.items.canMerge(any(), any())).thenAnswer(call ->
                    !((BedrockItem) call.getArgument(0)).isDifferent(call.getArgument(1)));
            this.storage.put(ItemRewriter.class, this.items);
            final CraftingDataTracker recipes = mock(CraftingDataTracker.class);
            this.storage.put(CraftingDataTracker.class, recipes);
            final var recipe = new ShapelessRecipe("test", UUID.randomUUID(), "crafting_table", 0, List.of(), results);
            final var match = new CraftingDataTracker.RecipeMatch(
                    new CraftingDataStorage(RecipeType.SHAPELESS, 37, recipe, true), amounts);
            when(recipes.getRecipeMatch(any())).thenReturn(match);
            for (int index = 0; index < counts.length; index++) {
                if (counts[index] > 0) {
                    this.grid.setItem(this.gridSlot + index, item(1, counts[index], 19 + index));
                }
            }
        }

        private static Fixture honey(final boolean table) {
            final int[] amounts = table ? new int[] {1, 1, 0, 1, 1, 0, 0, 0, 0} : new int[] {1, 1, 1, 1};
            final int[] counts = Arrays.stream(amounts).map(amount -> amount * 4).toArray();
            return new Fixture(table, List.of(item(2, 1, null), item(4, 4, null)), amounts, counts);
        }

        private void fillInventory() {
            for (int index = 0; index < 36; index++) {
                this.inventory.getInventoryContainer().setItem(index, item(3, 64, 100 + index));
            }
        }

        private void confirm(final ItemStackRequestInfo request, final int cursorCount, final int cursorId,
                             final int ingredientCount, final int ingredientId) {
            this.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, request.requestId(), List.of(
                    new ItemStackResponseContainerInfo(this.inventory.getHudContainer().getFullContainerName(0), List.of(
                            new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) cursorCount, cursorId, "", null, 0))),
                    new ItemStackResponseContainerInfo(this.grid.getFullContainerName(this.gridSlot), List.of(
                            new ItemStackResponseSlotInfo((byte) this.gridSlot, (byte) this.gridSlot,
                                    (byte) ingredientCount, ingredientId, "", null, 0))))));
        }

        private BedrockItem cursor() {
            return this.inventory.getHudContainer().getItem(0);
        }

        private BedrockItem ingredient() {
            return this.grid.getItem(this.gridSlot);
        }

    }

}
