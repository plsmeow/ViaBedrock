/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.NativeItemStacking;
import net.raphimc.viabedrock.api.model.container.NativeItemStackMatcher;
import net.raphimc.viabedrock.api.model.container.block.BlastFurnaceContainer;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.block.SmokerContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.ComponentItemStackingProperties;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemCookingProperties;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import io.netty.buffer.ByteBufUtil;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestType;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FurnaceRecipeRequestTest {

    @Test
    void focusedPlanningRejectsReplacedCursorSnapshots() {
        for (final boolean revisionOnly : new boolean[]{false, true}) {
            final var f = fixture();
            final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
            f.inventory.setCurrentContainer(station);
            f.inventory.getInventoryContainer().setItem(9, item(2, 5, 41));
            f.inventory.getHudContainer().setItem(0, item(2, 3, 42));
            final var recipe = recipe();
            f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
            f.requests.setPredictingClick(false);
            when(f.user.get(ItemRewriter.class).maxStackSize(any())).thenAnswer(_ -> {
                if (revisionOnly) {
                    f.inventory.getHudContainer().markServerUpdate();
                } else {
                    f.inventory.getHudContainer().getItem(0).setAmount(4);
                }
                return 64;
            });
            try (var packets = mockStatic(PacketFactory.class)) {
                assertFalse(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, true));
                assertTrue(station.getItem(0).isEmpty());
                assertEquals(5, f.inventory.getInventoryContainer().getItem(9).amount());
                assertEquals(revisionOnly ? 3 : 4, f.inventory.getHudContainer().getItem(0).amount());
                packets.verifyNoInteractions();
                when(f.user.get(ItemRewriter.class).maxStackSize(any())).thenReturn(64);
                assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, true));
                assertEquals(5, station.getItem(0).amount());
                assertEquals(revisionOnly ? 3 : 4, f.inventory.getHudContainer().getItem(0).amount());
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_COOKING_FOCUS_TRANSFER", matches = ".+")
    void focusedCarriedSelectionMatchesNativeRequestsAndRetainsEveryCursorSnapshot() throws Exception {
        final var cases = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_COOKING_FOCUS_TRANSFER")))).getAsJsonObject().getAsJsonArray("cases");
        int compared = 0;
        for (final var value : cases) {
            final var reference = value.getAsJsonObject();
            if (reference.get("controllerMode").getAsInt() != 2) {
                continue;
            }
            final int count = reference.get("heldCount").getAsInt();
            final var press = reference.getAsJsonArray("steps").get(1).getAsJsonObject();
            final var f = fixture();
            final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
            f.inventory.setCurrentContainer(station);
            f.inventory.getInventoryContainer().setItem(0, item(2, 7, 1000));
            f.inventory.getInventoryContainer().setItem(9, item(2, 5, 1009));
            final var carried = count == 0 ? BedrockItem.empty() : item(2, count, 2000);
            f.inventory.getHudContainer().setItem(0, carried.copy());
            final var recipe = recipe();
            f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
            final int nativeId = press.getAsJsonArray("requests").get(0).getAsJsonObject().get("requestId").getAsInt();
            for (int index = 0; index < (-nativeId - 3) / 2; index++) {
                f.requests.nextRequestId();
            }
            f.requests.setPredictingClick(false);
            final var sent = new ArrayList<ItemStackRequestInfo[]>();
            try (var packets = mockStatic(PacketFactory.class)) {
                packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()))
                        .thenAnswer(call -> {
                            sent.add(call.getArgument(1));
                            return null;
                        });
                assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, true));
                assertEquals(1, sent.size());
                final var codec = new ArrayType<>(new ItemStackRequestType(
                        new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT)), BedrockTypes.UNSIGNED_VAR_INT);
                final var wire = Unpooled.buffer();
                try {
                    codec.write(wire, sent.getFirst());
                    assertArrayEquals(HexFormat.of().parseHex(press.get("wire").getAsString()), ByteBufUtil.getBytes(wire));
                } finally {
                    wire.release();
                }
                assertEquals(carried, f.inventory.getHudContainer().getItem(0));
                for (final var request : sent.getFirst()) {
                    assertEquals(carried, f.requests.getRequest(request.requestId()).predictedItem(f.inventory.getHudContainer(), 0));
                }
                assertEquals(12, station.getItem(0).amount());
            }
            compared++;
        }
        assertEquals(3, compared);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_AUTOSCOPED_REQUEST_WIRE", matches = ".+")
    void authoredSelectionSubmitsTheOriginalNativeAutoscopedCookingBytes() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_AUTOSCOPED_REQUEST_WIRE")))).getAsJsonObject();
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        f.inventory.getInventoryContainer().setItem(0, item(2, 7, 1000));
        f.inventory.getInventoryContainer().setItem(9, item(2, 5, 1009));
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.nextRequestId();
        f.requests.nextRequestId();
        f.requests.setPredictingClick(false);
        final var sent = new ArrayList<ItemStackRequestInfo[]>();
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()))
                    .thenAnswer(call -> {
                        sent.add(call.getArgument(1));
                        return null;
                    });
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(1, sent.size());
            final var codec = new ArrayType<>(new ItemStackRequestType(
                    new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT)), BedrockTypes.UNSIGNED_VAR_INT);
            final var buffer = Unpooled.buffer();
            try {
                codec.write(buffer, sent.getFirst());
                assertArrayEquals(HexFormat.of().parseHex(reference.get("wire").getAsString()), ByteBufUtil.getBytes(buffer));
            } finally {
                buffer.release();
            }
            assertEquals(7, f.requests.getRequest(sent.getFirst()[0].requestId()).predictedItem(station, 0).amount());
            assertEquals(12, f.requests.getRequest(sent.getFirst()[1].requestId()).predictedItem(station, 0).amount());
        }
    }

    @Test
    void authoredSelectionUsesFuelThenPlayerSourcesAndReturnsTheOutputThroughPhysicalAliases() {
        for (int family = 0; family < 3; family++) {
            final var f = fixture();
            final FurnaceContainer station = switch (family) {
                case 0 -> new FurnaceContainer(f.user, (byte) 5, null, null);
                case 1 -> new BlastFurnaceContainer(f.user, (byte) 5, null, null);
                default -> new SmokerContainer(f.user, (byte) 5, null, null);
            };
            final var player = f.inventory.getInventoryContainer();
            f.inventory.setCurrentContainer(station);
            station.setItem(1, item(2, 5, 40));
            station.setItem(2, item(4, 3, 41));
            player.setItem(0, item(2, 7, 42));
            player.setItem(9, item(2, 5, 43));
            final var recipe = recipe(List.of("furnace", "blast_furnace", "smoker").get(family), new BedrockItem(4));
            f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
            f.requests.setPredictingClick(false);
            final var sent = new ArrayList<ItemStackRequestInfo[]>();
            try (var packets = mockStatic(PacketFactory.class)) {
                packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()))
                        .thenAnswer(call -> {
                            sent.add(call.getArgument(1));
                            return null;
                        });
                assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
                assertEquals(17, station.getItem(0).amount());
                assertTrue(station.getItem(1).isEmpty());
                assertTrue(station.getItem(2).isEmpty());
                assertEquals(4, player.getItem(0).identifier());
                assertEquals(3, player.getItem(0).amount());
                final var requests = sent.getFirst();
                assertEquals(4, requests.length);
                final var actions = Arrays.stream(requests).map(request ->
                        (ItemStackRequestAction.PlaceAction) request.actions().getFirst()).toList();
                assertEquals(station.getFullContainerName(1), actions.getFirst().source().container());
                assertEquals(1, actions.getFirst().source().slot());
                assertEquals(requests[0].requestId(), actions.get(1).destination().stackNetworkId());
                assertEquals(requests[1].requestId(), actions.get(2).destination().stackNetworkId());
                assertEquals(requests[1].requestId(), actions.getLast().destination().stackNetworkId());
                assertEquals(station.getFullContainerName(2), actions.getLast().source().container());
                assertFalse(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
                acknowledge(f, requests);
                assertFalse(f.requests.hasPending());
            }
        }
    }

    @Test
    void repeatedNativeSelectionRestoresPostPlacementInventoryDeficitsBeforeGenericReturn() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        final var player = f.inventory.getInventoryContainer();
        f.inventory.setCurrentContainer(station);
        player.setItem(0, item(2, 64, 40));
        player.setItem(9, item(2, 64, 41));
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        final var sent = new ArrayList<ItemStackRequestInfo[]>();
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()))
                    .thenAnswer(call -> {
                        sent.add(call.getArgument(1));
                        return null;
                    });
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            acknowledge(f, sent.getLast());
            player.getItem(9).setAmount(60);
            player.markServerUpdate();
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertTrue(station.getItem(0).isEmpty());
            assertEquals(64, player.getItem(9).amount());
            assertEquals(60, player.getItem(0).amount());
            final var returns = sent.getLast();
            assertEquals(2, returns.length);
            final var first = (ItemStackRequestAction.PlaceAction) returns[0].actions().getFirst();
            final var second = (ItemStackRequestAction.PlaceAction) returns[1].actions().getFirst();
            assertEquals(4, first.count());
            assertEquals(9, first.destination().slot());
            assertEquals(60, second.count());
            assertEquals(returns[0].requestId(), second.source().stackNetworkId());
            acknowledge(f, returns);
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(64, station.getItem(0).amount());
        }
    }

    @Test
    void matchingIngredientSelectsWithoutAddingItemsAndRepeatingReturnsIt() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        station.setItem(0, item(2, 5, 40));
        f.inventory.getInventoryContainer().setItem(9, item(2, 8, 41));
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        final var sent = new ArrayList<ItemStackRequestInfo[]>();
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(call -> {
                sent.add(call.getArgument(1));
                return null;
            });
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(5, station.getItem(0).amount());
            assertFalse(f.requests.hasPending());
            packets.verifyNoInteractions();
            f.inventory.getInventoryContainer().getItem(9).setAmount(7);
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertTrue(station.getItem(0).isEmpty());
            assertEquals(12, f.inventory.getInventoryContainer().getItem(9).amount());
            assertEquals(1, sent.getFirst().length);
            assertEquals(5, ((ItemStackRequestAction.PlaceAction) sent.getFirst()[0].actions().getFirst()).count());
        }
    }

    @Test
    void failedNativeSubmissionRestoresSelectionAsWellAsPhysicalItems() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        f.inventory.getInventoryContainer().setItem(9, item(2, 5, 41));
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()))
                    .thenThrow(new IllegalStateException());
            assertThrows(IllegalStateException.class, () -> station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertFalse(f.requests.hasPending());
            assertTrue(station.getItem(0).isEmpty());
            assertEquals(item(2, 5, 41), f.inventory.getInventoryContainer().getItem(9));
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(_ -> null);
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(5, station.getItem(0).amount());
        }
    }

    private static void acknowledge(final Fixture fixture, final ItemStackRequestInfo[] batch) {
        int nextId = 3000;
        for (final var request : batch) {
            final var pending = fixture.requests.getRequest(request.requestId());
            final var action = (ItemStackRequestAction.PlaceAction) request.actions().getFirst();
            final Map<FullContainerName, List<ItemStackResponseSlotInfo>> containers = new LinkedHashMap<>();
            for (final var slot : List.of(action.source(), action.destination())) {
                final int index = Byte.toUnsignedInt(slot.slot());
                final var owner = fixture.inventory.getContainerFromName(slot.container(), index);
                final var item = pending.predictedItem(owner, owner.slotFromRequest(index));
                containers.computeIfAbsent(slot.container(), _ -> new ArrayList<>()).add(new ItemStackResponseSlotInfo(
                        slot.slot(), slot.slot(), (byte) item.amount(), item.isEmpty() ? 0 : nextId++, "", null, 0));
            }
            fixture.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, request.requestId(),
                    containers.entrySet().stream().map(entry -> new ItemStackResponseContainerInfo(entry.getKey(), entry.getValue())).toList()));
        }
    }

    @Test
    void nativeSelectionRequiresServerAuthorityConfirmedIdentitiesAndAnEmptyCursor() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        final var source = item(2, 5, 0);
        f.inventory.getInventoryContainer().setItem(9, source);
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        final var catalog = station.recipeCatalog();
        f.requests.setPredictingClick(false);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertFalse(station.handleNativeRecipeSelection(catalog, recipe, false));
            source.setNetId(41);
            f.inventory.getHudContainer().setItem(0, item(3, 1, 42));
            assertFalse(station.handleNativeRecipeSelection(catalog, recipe, false));
            f.inventory.getHudContainer().setItem(0, BedrockItem.empty());
            when(f.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()).thenReturn(false);
            assertFalse(station.handleNativeRecipeSelection(catalog, recipe, false));
            when(f.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()).thenReturn(true);
            f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(), true);
            assertFalse(station.handleNativeRecipeSelection(catalog, recipe, false));
            assertTrue(station.getItem(0).isEmpty());
            assertEquals(5, source.amount());
            assertFalse(f.requests.hasPending());
            packets.verifyNoInteractions();
        }
    }

    @Test
    void nativeCollectionUsesDescriptorsButStopsBeforeDifferentUserdata() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        final var first = item(2, 5, 40);
        final var other = item(2, 3, 41);
        final var later = item(2, 4, 42);
        final var firstTag = new CompoundTag();
        firstTag.putInt("custom", 1);
        first.setTag(firstTag);
        later.setTag(firstTag.copy());
        final var otherTag = new CompoundTag();
        otherTag.putInt("custom", 2);
        other.setTag(otherTag);
        f.inventory.getInventoryContainer().setItem(0, first);
        f.inventory.getInventoryContainer().setItem(9, other);
        f.inventory.getInventoryContainer().setItem(10, later);
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(5, station.getItem(0).amount());
            assertEquals(firstTag, station.getItem(0).tag());
            assertEquals(other, f.inventory.getInventoryContainer().getItem(9));
            assertEquals(later, f.inventory.getInventoryContainer().getItem(10));
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()), times(1));
        }
    }

    @Test
    void emptyIngredientReturnCapturesHistoryBeforeOutputReusesAnEmptiedSourceSlot() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        station.setItem(2, item(4, 3, 51));
        f.inventory.getInventoryContainer().setItem(9, item(4, 5, 52));
        final var recipe = alternative("self", 7, "furnace", "test:output", new BedrockItem(4), true);
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        final var sent = new ArrayList<ItemStackRequestInfo[]>();
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(call -> {
                sent.add(call.getArgument(1));
                return null;
            });
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(5, station.getItem(0).amount());
            assertTrue(station.getItem(2).isEmpty());
            assertTrue(f.inventory.getInventoryContainer().getItem(0).isEmpty());
            assertEquals(3, f.inventory.getInventoryContainer().getItem(9).amount());
            assertEquals(2, sent.getFirst().length);
            final var returned = (ItemStackRequestAction.PlaceAction) sent.getFirst()[1].actions().getFirst();
            assertEquals(9, returned.destination().slot());
            assertEquals(sent.getFirst()[0].requestId(), returned.destination().stackNetworkId());
        }
    }

    @Test
    void nativeOutputSelectionChoosesTheLargestUnlockedAlternative() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        f.inventory.getInventoryContainer().setItem(0, item(2, 4, 40));
        f.inventory.getInventoryContainer().setItem(9, item(3, 7, 41));
        final var main = recipe();
        final var alternate = alternative("a-alternate", 8, "furnace", "test:previous", new BedrockItem(4), true);
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(main, alternate), true);
        f.requests.setPredictingClick(false);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), main, false));
            assertEquals(3, station.getItem(0).identifier());
            assertEquals(7, station.getItem(0).amount());
            assertEquals(4, f.inventory.getInventoryContainer().getItem(0).amount());
            assertTrue(f.inventory.getInventoryContainer().getItem(9).isEmpty());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()), times(1));
        }
    }

    @Test
    void unavailableSelectionStillTogglesBeforeNewlyAvailableItemsCanBePlaced() {
        final var f = fixture();
        final var station = new FurnaceContainer(f.user, (byte) 5, null, null);
        f.inventory.setCurrentContainer(station);
        final var recipe = recipe();
        f.user.get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        f.requests.setPredictingClick(false);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertFalse(f.requests.hasPending());
            f.inventory.getInventoryContainer().setItem(9, item(2, 5, 41));
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertTrue(station.getItem(0).isEmpty());
            assertFalse(f.requests.hasPending());
            packets.verifyNoInteractions();
            assertTrue(station.handleNativeRecipeSelection(station.recipeCatalog(), recipe, false));
            assertEquals(5, station.getItem(0).amount());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()), times(1));
        }
    }

    @Test
    void displayedOutputCollectsOnlyMatchingUnlockedAlternativesAndInvalidatesSnapshots() {
        final var fixture = fixture();
        final var user = fixture.user();
        final var tracker = user.get(CraftingDataTracker.class);
        final var station = new FurnaceContainer(user, (byte) 5, null, null);
        final var main = alternative("z-main", 7, "furnace", "test:input", new BedrockItem(4), true);
        final var otherOutput = new BedrockItem(4);
        final var tag = new CompoundTag();
        tag.putInt("custom", 1);
        otherOutput.setTag(tag);
        final var alternate = alternative("a-alternate", 8, "furnace", "test:previous", new BedrockItem(4, (short) 0, (byte) 64), false);
        tracker.updateCraftingDataList(List.of(main, alternate,
                alternative("b-data", 9, "furnace", "test:previous", otherOutput, true),
                alternative("c-foreign", 10, "smoker", "test:previous", new BedrockItem(4), true)), true);
        fixture.inventory().getInventoryContainer().setItem(0, item(3, 1, 40));
        assertEquals(2, station.recipeAvailability(main, false, false));
        final var beforeUnlock = station.recipeCatalog();
        tracker.updateUnlockedRecipes(2, List.of("a-alternate"));
        assertNull(beforeUnlock.inputs(main));
        assertFalse(beforeUnlock.current(tracker));
        assertNull(beforeUnlock.recipe(beforeUnlock.entries().getFirst().id()));
        assertEquals(1, station.recipeAvailability(main, false, false));
        assertEquals(0, station.recipeAvailability(main, true, false));
        final var catalog = station.recipeCatalog();
        assertEquals(List.of(3, 2), catalog.inputs(main).stream().map(BedrockItem::identifier).toList());
        assertEquals(3, catalog.entries().size());
        catalog.inputs(main).getFirst().setAmount(0);
        assertEquals(1, catalog.inputs(main).getFirst().amount());
        assertFalse(catalog.current(new CraftingDataTracker(user)));
        tracker.updateCraftingDataList(List.of(main), true);
        assertNull(catalog.inputs(main));
        assertEquals(2, station.recipeAvailability(main, false, false));
        final var beforeReplacement = station.recipeCatalog();
        final int id = beforeReplacement.entries().getFirst().id();
        assertSame(main, beforeReplacement.recipe(id));
        user.put(new CraftingDataTracker(user));
        assertNull(beforeReplacement.inputs(main));
        assertNull(beforeReplacement.recipe(id));
    }

    private static CraftingDataStorage alternative(final String name, final int networkId, final String station,
                                                   final String ingredient, final BedrockItem output, final boolean unlocked) {
        return new CraftingDataStorage(RecipeType.SHAPELESS, networkId,
                new ShapelessRecipe(name, UUID.randomUUID(), station, 0,
                        List.of(new ItemDescriptor.ItemNameDescriptor(ingredient, 0)), List.of(output)), unlocked);
    }

    @Test
    void placementWaitsForAcknowledgmentAndRejectionRestoresBothInventories() {
        final var fixture = fixture();
        final var user = fixture.user();
        final var inventory = fixture.inventory();
        final var requests = fixture.requests();
        final FurnaceContainer furnace = new FurnaceContainer(user, (byte) 5, null, null);
        inventory.setCurrentContainer(furnace);
        furnace.setItem(0, item(3, 2, 17));
        furnace.setItem(1, item(5, 4, 18));
        furnace.setItem(2, item(6, 1, 19));
        final InventoryContainer player = inventory.getInventoryContainer();
        player.setItem(0, item(2, 8, 20));
        final CraftingDataStorage recipe = recipe();
        final ItemStackRequestInfo[] sent = new ItemStackRequestInfo[1];
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any())).thenAnswer(call -> {
                sent[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                requests.getRequest(sent[0].requestId()).capturePrediction(inventory);
                return null;
            });
            assertTrue(requests.beginInventoryOpen());
            assertFalse(furnace.handleRecipePlacement(recipe, true));
            requests.handleInventoryOpen(player);
            assertTrue(furnace.handleRecipePlacement(recipe, true));
            assertEquals(8, furnace.getItem(0).amount());
            assertTrue(player.getItem(0).isEmpty());
            assertEquals(2, player.getItem(1).amount());
            assertFalse(furnace.handleRecipePlacement(recipe, false));
            final InventoryRequestStorage pending = requests.getRequest(sent[0].requestId());
            assertEquals(2, pending.prevContainers().size());
            assertEquals(3, pending.prevContainers().get(0).getItem(0).identifier());
            assertEquals(2, pending.predictedItem(furnace, 0).identifier());
            requests.restoreRejectedRequest(pending);
            requests.removeRequest(sent[0].requestId());
            assertEquals(item(3, 2, 17), furnace.getItem(0));
            assertEquals(item(2, 8, 20), player.getItem(0));
            assertTrue(player.getItem(1).isEmpty());
            assertEquals(item(5, 4, 18), furnace.getItem(1));
            assertEquals(item(6, 1, 19), furnace.getItem(2));
            inventory.getHudContainer().setItem(0, item(3, 1, 23));
            assertFalse(furnace.handleRecipePlacement(recipe, false));
            inventory.getHudContainer().setItem(0, BedrockItem.empty());
            assertTrue(furnace.handleRecipePlacement(recipe, false));
            final InventoryRequestStorage accepted = requests.getRequest(sent[0].requestId());
            requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success,
                    sent[0].requestId(), List.of(
                        new ItemStackResponseContainerInfo(furnace.getFullContainerName(0),
                                List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 1,
                                        90, "", null, 0))),
                        new ItemStackResponseContainerInfo(player.getFullContainerName(0),
                                List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 7,
                                        91, "", null, 0))))), accepted);
            requests.removeRequest(sent[0].requestId());
            assertEquals(90, furnace.getItem(0).netId());
            assertEquals(91, player.getItem(0).netId());
            assertTrue(furnace.handleRecipePlacement(recipe, false));
            final var transfer = (ItemStackRequestAction.PlaceAction) sent[0].actions().get(0);
            assertEquals(91, transfer.source().stackNetworkId());
            assertEquals(90, transfer.destination().stackNetworkId());
            assertEquals(1, transfer.count());
            inventory.setCurrentContainerClosed(false);
            assertFalse(furnace.handleRecipePlacement(recipe, false));
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any()), times(3));
        }
    }

    @Test
    void availabilityUsesOrderedStationFuelHotbarInventoryAndOptionalCursorProviders() {
        final var fixture = fixture();
        final var inventory = fixture.inventory();
        final var player = inventory.getInventoryContainer();
        final FurnaceContainer[] stations = {
            new FurnaceContainer(fixture.user(), (byte) 5, null, null),
            new BlastFurnaceContainer(fixture.user(), (byte) 6, null, null),
            new SmokerContainer(fixture.user(), (byte) 7, null, null)
        };
        final var tags = List.of("furnace", "blast_furnace", "smoker");
        for (int index = 0; index < stations.length; index++) {
            final var station = stations[index];
            final var recipe = recipe(tags.get(index), item(4, 1, 0));
            fixture.user().get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
            for (int provider = 0; provider < 6; provider++) {
                for (int slot = 0; slot < station.size(); slot++) {
                    station.setItem(slot, BedrockItem.empty());
                }
                for (int slot = 0; slot < player.size(); slot++) {
                    player.setItem(slot, BedrockItem.empty());
                }
                inventory.getHudContainer().setItem(0, BedrockItem.empty());
                final var source = item(2, 1, 30);
                switch (provider) {
                    case 0, 1 -> station.setItem(provider, source);
                    case 2 -> player.setItem(0, source);
                    case 3 -> player.setItem(9, source);
                    case 4 -> inventory.getHudContainer().setItem(0, source);
                    case 5 -> station.setItem(2, source);
                    default -> throw new AssertionError();
                }
                assertEquals(provider < 4 ? 1 : 2, station.recipeAvailability(recipe, false, false));
                assertEquals(provider < 4 ? 0 : 3, station.recipeAvailability(recipe, true, false));
                assertEquals(provider < 5 ? 1 : 2, station.recipeAvailability(recipe, false, true));
            }
            station.setItem(2, BedrockItem.empty());
            final var blocked = item(2, 1, 31);
            final var tag = new CompoundTag();
            tag.put("ench", new ListTag<>(CompoundTag.class));
            blocked.setTag(tag);
            player.setItem(0, blocked);
            player.setItem(9, item(2, 64, 32));
            assertEquals(2, station.recipeAvailability(recipe, false, true));
            station.setItem(0, item(2, 1, 33));
            assertEquals(1, station.recipeAvailability(recipe, false, true));
            player.setItem(0, BedrockItem.empty());
            player.setItem(9, BedrockItem.empty());
        }
    }

    @Test
    void returnUsesNativeMergeRulesAndRejectionRestoresTheOriginalVariants() {
        final var fixture = fixture();
        final var user = fixture.user();
        final var inventory = fixture.inventory();
        final var furnace = new FurnaceContainer(user, (byte) 5, null, null);
        inventory.setCurrentContainer(furnace);
        final var previous = item(3, 2, 17);
        previous.setData(1);
        furnace.setItem(0, previous);
        final var player = inventory.getInventoryContainer();
        for (int slot = 0; slot < player.size(); slot++) {
            player.setItem(slot, item(3, 64, 100 + slot));
        }
        player.setItem(0, item(2, 8, 20));
        player.setItem(9, item(3, 62, 29));
        final ItemStackRequestInfo[] sent = new ItemStackRequestInfo[1];
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any())).thenAnswer(call -> {
                sent[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                fixture.requests().getRequest(sent[0].requestId()).capturePrediction(inventory);
                return null;
            });
            assertTrue(furnace.handleRecipePlacement(recipe(), false));
            final var returned = (ItemStackRequestAction.PlaceAction) sent[0].actions().getFirst();
            assertEquals(17, returned.source().stackNetworkId());
            assertEquals(29, returned.destination().stackNetworkId());
            assertEquals(2, returned.count());
            final var placed = (ItemStackRequestAction.PlaceAction) sent[0].actions().get(1);
            assertEquals(sent[0].requestId(), placed.destination().stackNetworkId());
            assertEquals(64, player.getItem(9).amount());
            assertEquals(0, player.getItem(9).data());
            assertEquals(1, furnace.getItem(0).amount());
            final var pending = fixture.requests().getRequest(sent[0].requestId());
            fixture.requests().restoreRejectedRequest(pending);
            fixture.requests().removeRequest(sent[0].requestId());
            assertEquals(previous, furnace.getItem(0));
            assertEquals(item(3, 62, 29), player.getItem(9));
            assertEquals(item(2, 8, 20), player.getItem(0));
        }
    }

    @Test
    void declaredIngredientMetadataDoesNotReplaceTheNativeDefaultInputQuery() {
        final var fixture = fixture();
        final var station = new FurnaceContainer(fixture.user(), (byte) 5, null, null);
        final var player = fixture.inventory().getInventoryContainer();
        fixture.inventory().setCurrentContainer(station);
        final var variant = item(2, 64, 30);
        variant.setData((short) 3);
        player.setItem(0, variant);
        player.setItem(9, item(2, 2, 31));
        final var recipe = new CraftingDataStorage(RecipeType.SHAPELESS, 7,
                new ShapelessRecipe("cooking", UUID.randomUUID(), "furnace", 0,
                        List.of(new ItemDescriptor.ItemNameDescriptor("test:input", 3)), List.of(new BedrockItem(4))), true);
        fixture.user().get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertEquals(1, station.recipeAvailability(recipe, false, false));
            assertTrue(station.handleRecipePlacement(recipe, false));
            assertEquals(0, station.getItem(0).data());
            assertEquals(1, station.getItem(0).amount());
            assertEquals(64, player.getItem(0).amount());
            assertEquals(3, player.getItem(0).data());
            assertEquals(1, player.getItem(9).amount());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user()), any()), times(1));
        }
    }

    @Test
    void invalidOutputOwnershipAndAirCannotAuthorizeCookingPlacement() {
        final var fixture = fixture();
        final var inventory = fixture.inventory();
        final var station = new FurnaceContainer(fixture.user(), (byte) 5, null, null);
        inventory.setCurrentContainer(station);
        inventory.getInventoryContainer().setItem(0, item(2, 8, 20));
        try (var packets = mockStatic(PacketFactory.class)) {
            for (final var output : List.of(BedrockItem.empty(), item(30099, 1, 0), item(30007, 1, 0))) {
                final var recipe = recipe("furnace", output);
                fixture.user().get(CraftingDataTracker.class).updateCraftingDataList(List.of(recipe), true);
                assertTrue(station.recipeCatalog().entries().isEmpty());
                assertEquals(3, station.recipeAvailability(recipe, true, true));
                assertFalse(station.handleRecipePlacement(recipe, true));
                assertTrue(station.getItem(0).isEmpty());
                assertEquals(8, inventory.getInventoryContainer().getItem(0).amount());
            }
            packets.verifyNoInteractions();
        }
    }

    private static Fixture fixture() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("get")) {
                        return storage.get(args[0]);
                    } else if (method.getName().equals("put")) {
                        storage.put(args[0].getClass(), args[0]);
                    }
                    return null;
                });
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        final ItemRewriter items = mock(ItemRewriter.class);
        final var registry = new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:input", 2, false, ItemVersion.Legacy, null),
            new ItemEntry("test:previous", 3, false, ItemVersion.Legacy, null),
            new ItemEntry("test:output", 4, false, ItemVersion.Legacy, null),
            new ItemEntry("minecraft:air", 30007, false, ItemVersion.Legacy, null)});
        when(items.getItemRegistry()).thenReturn(registry);
        when(items.cookingProperties(any())).thenReturn(ItemCookingProperties.NONE);
        when(items.createDefinitionItem(any(), anyInt(), anyInt())).thenAnswer(call -> registry.createDefinitionItem(
                call.getArgument(0), call.getArgument(1), call.getArgument(2), (definition, auxiliary) -> null));
        when(items.recipeKey(any())).thenAnswer(call -> registry.recipeKey(call.getArgument(0), null));
        when(items.maxStackSize(any())).thenReturn(64);
        when(items.canMerge(any(), any())).thenAnswer(call -> NativeItemStacking.canMerge(
                call.getArgument(0), call.getArgument(1), new ComponentItemStackingProperties(64, null, false, false),
                BedrockItem::data, ignored -> Set.of()));
        when(items.matchesRecipeStack(any(), any())).thenAnswer(call -> registry.recipeKey(call.getArgument(0), null)
                .matches(registry.recipeKey(call.getArgument(1), null), ignored -> null));
        when(items.matchesStackQuery(any(), any())).thenAnswer(call -> NativeItemStackMatcher.matches(
                call.getArgument(0), call.getArgument(1), ignored -> null, ignored -> Set.of()));
        storage.put(CraftingDataTracker.class, new CraftingDataTracker(user));
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        storage.put(ItemRewriter.class, items);
        final var session = mock(GameSessionStorage.class);
        when(session.isInventoryServerAuthoritative()).thenReturn(true);
        storage.put(GameSessionStorage.class, session);
        requests.setPredictingClick(true);
        return new Fixture(user, inventory, requests);
    }

    private static CraftingDataStorage recipe() {
        return recipe("furnace", new BedrockItem(4));
    }

    private static CraftingDataStorage recipe(final String station, final BedrockItem output) {
        return new CraftingDataStorage(RecipeType.SHAPELESS, 7,
                new ShapelessRecipe("cooking", UUID.randomUUID(), station, 0,
                        List.of(new ItemDescriptor.ItemNameDescriptor("test:input", 0)),
                        List.of(output)), true);
    }

    private static BedrockItem item(final int id, final int amount, final int netId) {
        final BedrockItem item = new BedrockItem(id, (short) 0, (byte) amount);
        item.setNetId(netId);
        return item;
    }

    private record Fixture(UserConnection user, InventoryTracker inventory, InventoryRequestTracker requests) { }

}
