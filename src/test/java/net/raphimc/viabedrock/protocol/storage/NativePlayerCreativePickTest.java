/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.player.HudContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativePlayerCreativePickTest {

    @ParameterizedTest
    @ValueSource(ints = {66, 67})
    void clearsTheOccupiedCursorForEitherCatalogItemAndRestoresItOnRejection(final int heldId) throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = mock(InventoryTracker.class);
        final var requests = new InventoryRequestTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        final var hud = new HudContainer(user);
        when(inventory.getHudContainer()).thenReturn(hud);
        final var held = new BedrockItem(heldId, (short) 0, (byte) 64);
        held.setNetId(23);
        hud.setItem(0, held);
        final var sample = new BedrockItem(66, (short) 0, (byte) 1);
        final var catalog = new CreativeCatalog.Entry(1808, 0, sample, null, false, true);
        final var state = new NativePlayerRecipeState(user);
        final var pick = NativePlayerRecipeState.class.getDeclaredMethod("pickCreative", CreativeCatalog.CollectionEntry.class, boolean.class);
        pick.setAccessible(true);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertEquals(true, pick.invoke(state, new CreativeCatalog.CollectionEntry(sample.copy(), catalog), false));
            final var sent = ArgumentCaptor.forClass(ItemStackRequestInfo[].class);
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), sent.capture()));
            final var request = sent.getValue()[0];
            assertEquals(1, request.actions().size());
            final var destroy = assertInstanceOf(ItemStackRequestAction.DestroyAction.class, request.actions().getFirst());
            assertEquals(64, destroy.count());
            assertEquals(ContainerEnumName.CursorContainer, destroy.item().container().name());
            assertEquals(0, destroy.item().slot());
            assertEquals(23, destroy.item().stackNetworkId());
            assertTrue(hud.getItem(0).isEmpty());
            assertFalse(requests.isPredictingClick());
            final var saved = requests.getRequest(request.requestId());
            saved.capturePrediction(inventory);
            requests.restoreRejectedRequest(saved);
            assertEquals(held, hud.getItem(0));
            assertEquals(64, held.amount());
            assertEquals(1, sample.amount());
        }
    }

    @Test
    void preservesAnUnconfirmedOrLockedCursorWithoutDestroyingIt() throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = mock(InventoryTracker.class);
        final var requests = new InventoryRequestTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        final var hud = new HudContainer(user);
        when(inventory.getHudContainer()).thenReturn(hud);
        final var held = new BedrockItem(67, (short) 0, (byte) 64);
        hud.setItem(0, held);
        final var sample = new BedrockItem(66, (short) 0, (byte) 1);
        final var catalog = new CreativeCatalog.Entry(1808, 0, sample, null, false, true);
        final var state = new NativePlayerRecipeState(user);
        final var pick = NativePlayerRecipeState.class.getDeclaredMethod("pickCreative", CreativeCatalog.CollectionEntry.class, boolean.class);
        pick.setAccessible(true);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertEquals(false, pick.invoke(state, new CreativeCatalog.CollectionEntry(sample.copy(), catalog), false));
            held.setNetId(23);
            final var tag = new CompoundTag();
            tag.putByte("minecraft:item_lock", (byte) 2);
            held.setTag(tag);
            assertEquals(false, pick.invoke(state, new CreativeCatalog.CollectionEntry(sample.copy(), catalog), false));
            assertSame(held, hud.getItem(0));
            assertEquals(64, held.amount());
            assertFalse(requests.hasPending());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any()), never());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 64})
    void takesTheFullCreativeStackWhileKeepingTheCraftResultAtOne(final int maximum) throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = mock(InventoryTracker.class);
        final var requests = mock(InventoryRequestTracker.class);
        final var items = mock(ItemRewriter.class);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(items.maxStackSize(any())).thenReturn(maximum);
        when(requests.nextRequestId()).thenReturn(-1);
        final var hud = new HudContainer(user);
        when(inventory.getHudContainer()).thenReturn(hud);
        final var sample = new BedrockItem(66, (short) 0, (byte) 1);
        final var catalog = new CreativeCatalog.Entry(1808, 0, sample, null, false, true);
        final var state = new NativePlayerRecipeState(user);
        final var pick = NativePlayerRecipeState.class.getDeclaredMethod("pickCreative", CreativeCatalog.CollectionEntry.class, boolean.class);
        pick.setAccessible(true);
        try (var packets = mockStatic(PacketFactory.class)) {
            assertEquals(true, pick.invoke(state, new CreativeCatalog.CollectionEntry(sample.copy(), catalog), false));
            final var saved = ArgumentCaptor.forClass(InventoryRequestStorage.class);
            verify(requests).addRequest(saved.capture());
            final ItemStackRequestInfo request = saved.getValue().requestInfo();
            assertEquals(new ItemStackRequestAction.CraftCreativeAction(1808, 1), request.actions().get(0));
            final var result = assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, request.actions().get(1));
            assertEquals(1, result.timesCrafted());
            assertEquals(1, result.resultItems().getFirst().amount());
            final var take = assertInstanceOf(ItemStackRequestAction.TakeAction.class, request.actions().get(2));
            assertEquals(maximum, take.count());
            assertEquals(ContainerEnumName.CreatedOutputContainer, take.source().container().name());
            assertEquals(50, take.source().slot());
            assertEquals(ContainerEnumName.CursorContainer, take.destination().container().name());
            assertEquals(maximum, hud.getItem(0).amount());
            assertTrue(saved.getValue().prevCursorContainer().getItem(0).isEmpty());
            assertEquals(1, sample.amount());
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any(ItemStackRequestInfo[].class)));
        }
    }

}
