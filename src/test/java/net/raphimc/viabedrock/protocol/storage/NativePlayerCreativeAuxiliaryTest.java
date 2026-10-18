/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.util.GsonUtil;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryAction;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.PlayerInventoryUi;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativePlayerCreativeAuxiliaryTest {

    @ParameterizedTest
    @ValueSource(ints = {1, 64})
    void secondaryPicksOneItemRegardlessOfStackMaximum(final int maximum) throws Exception {
        try (var f = new Fixture()) {
            when(f.items.maxStackSize(any())).thenReturn(maximum);
            assertTrue(f.pick());
            assertEquals(1, f.inventory.getHudContainer().getItem(0).amount());
            final var result = assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, f.sent.getFirst().actions().get(1));
            assertEquals(1, result.resultItems().getFirst().amount());
            assertEquals(1, assertInstanceOf(ItemStackRequestAction.TakeAction.class, f.sent.getFirst().actions().get(2)).count());
        }
    }

    @ParameterizedTest
    @CsvSource({"66,1", "66,64", "67,1", "67,64"})
    void secondaryDiscardsOnlyOneHeldItemAndRejectionRestoresIt(final int heldId, final int count) throws Exception {
        try (var f = new Fixture()) {
            final var held = item(heldId, count, 23);
            f.inventory.getHudContainer().setItem(0, held);
            assertTrue(f.pick());
            assertEquals(1, f.sent.getFirst().actions().size());
            final var destroy = assertInstanceOf(ItemStackRequestAction.DestroyAction.class, f.sent.getFirst().actions().getFirst());
            assertEquals(1, destroy.count());
            assertEquals(23, destroy.item().stackNetworkId());
            assertEquals(count - 1, f.inventory.getHudContainer().getItem(0).amount());
            f.reject();
            assertEquals(held, f.inventory.getHudContainer().getItem(0));
            assertEquals(count, held.amount());
        }
    }

    @Test
    void bulkMergesMainInventoryBeforeEmptyHotbarAndPreservesCursorAcrossRollback() throws Exception {
        try (var f = new Fixture()) {
            final var held = item(67, 7, 24);
            f.inventory.getHudContainer().setItem(0, held);
            final var player = f.inventory.getInventoryContainer();
            f.set(14, item(66, 32, 23));
            assertTrue(f.place());
            final var actions = f.sent.getFirst().actions();
            assertEquals(4, actions.size());
            final var merge = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(2));
            final var empty = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(3));
            assertEquals(32, merge.count());
            assertEquals(14, merge.destination().slot());
            assertEquals(23, merge.destination().stackNetworkId());
            assertEquals(32, empty.count());
            assertEquals(0, empty.destination().slot());
            assertEquals(0, empty.destination().stackNetworkId());
            assertEquals(merge.source(), empty.source());
            assertEquals(f.sent.getFirst().requestId(), merge.source().stackNetworkId());
            assertEquals(64, player.getItem(14).amount());
            assertEquals(32, player.getItem(0).amount());
            assertSame(held, f.inventory.getHudContainer().getItem(0));
            f.reject();
            assertEquals(32, player.getItem(14).amount());
            assertEquals(23, player.getItem(14).netId());
            assertTrue(player.getItem(0).isEmpty());
            assertEquals(held, f.inventory.getHudContainer().getItem(0));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void bulkFillsOnlyAvailableSpaceAndAcceptsFullInventoryWithoutRequests(final int space) throws Exception {
        try (var f = new Fixture()) {
            final var player = f.inventory.getInventoryContainer();
            for (int slot = 0; slot < player.size(); slot++) {
                f.set(slot, item(99, 64, slot + 100));
            }
            f.set(0, item(66, 64 - space, 23));
            assertTrue(f.place());
            assertEquals(space, f.sent.size());
            assertEquals(64, player.getItem(0).amount());
            if (space != 0) {
                final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, f.sent.getFirst().actions().getLast());
                assertEquals(1, place.count());
                assertEquals(23, place.destination().stackNetworkId());
            }
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        }
    }

    @Test
    void bulkDoesNotMergeAnUnconfirmedStack() throws Exception {
        try (var f = new Fixture()) {
            final var player = f.inventory.getInventoryContainer();
            for (int slot = 0; slot < player.size(); slot++) {
                f.set(slot, item(99, 64, slot + 100));
            }
            f.set(0, item(66, 63, null));
            assertTrue(f.place());
            assertTrue(f.sent.isEmpty());
            assertEquals(63, player.getItem(0).amount());
        }
    }

    @Test
    void bulkUsesMainInventoryAfterTheHotbarAndRespectsNonstackableItems() throws Exception {
        try (var f = new Fixture()) {
            when(f.items.maxStackSize(any())).thenReturn(1);
            final var player = f.inventory.getInventoryContainer();
            for (int slot = 0; slot < 9; slot++) {
                f.set(slot, item(99, 1, slot + 100));
            }
            assertTrue(f.place());
            final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, f.sent.getFirst().actions().getLast());
            assertEquals(9, place.destination().slot());
            assertEquals(1, place.count());
            assertEquals(1, player.getItem(9).amount());
        }
    }

    @ParameterizedTest
    @CsvSource({"0,1", "0,64", "8,1", "8,64"})
    void hotbarDestroyPreservesOtherSlotsAndCursorAndRestoresRejectedStack(final int slot, final int count) throws Exception {
        try (var f = new Fixture()) {
            final var held = item(67, 7, 24);
            final var previous = item(66, count, 23);
            f.inventory.getHudContainer().setItem(0, held);
            f.set(slot, previous);
            f.set(4, item(68, 32, 25));
            f.presentation(true, false, 3);
            final var action = f.destroyAction(slot, 1);
            assertTrue(f.state.handleAction(action));
            assertFalse(f.state.handleAction(action));
            assertFalse(f.state.handleAction(f.destroyAction(4, 2)));
            assertEquals(1, f.sent.size());
            final var destroy = assertInstanceOf(ItemStackRequestAction.DestroyAction.class, f.sent.getFirst().actions().getFirst());
            assertEquals(1, f.sent.getFirst().actions().size());
            assertEquals(count, destroy.count());
            assertEquals(f.inventory.getInventoryContainer().requestSlotInfo(slot, 23), destroy.item());
            assertTrue(f.inventory.getInventoryContainer().getItem(slot).isEmpty());
            assertEquals(32, f.inventory.getInventoryContainer().getItem(4).amount());
            assertSame(held, f.inventory.getHudContainer().getItem(0));
            f.reject();
            assertEquals(previous, f.inventory.getInventoryContainer().getItem(slot));
            assertEquals(held, f.inventory.getHudContainer().getItem(0));
        }
    }

    @Test
    void emptyHotbarDestroyDoesNotCreateRequestsOrChangeTheCursor() throws Exception {
        try (var f = new Fixture()) {
            final var held = item(67, 7, 24);
            f.inventory.getHudContainer().setItem(0, held);
            f.presentation(true, false, 0);
            assertTrue(f.state.handleAction(f.destroyAction(1, 1)));
            assertTrue(f.sent.isEmpty());
            assertSame(held, f.inventory.getHudContainer().getItem(0));
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false,3", "true,false,1", "true,false,2", "true,true,3"})
    void hotbarDestroyCannotDiscardOutsideTheCreativeToolbar(final boolean creative, final boolean workbench, final int layout) throws Exception {
        try (var f = new Fixture()) {
            final var previous = item(66, 64, 23);
            f.set(0, previous);
            f.presentation(creative, workbench, layout);
            assertFalse(f.state.handleAction(f.destroyAction(0, 1)));
            assertTrue(f.sent.isEmpty());
            assertSame(previous, f.inventory.getInventoryContainer().getItem(0));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 1, 2})
    void hotbarDestroyRejectsUnconfirmedOrLockedStacks(final int lock) throws Exception {
        try (var f = new Fixture()) {
            final var previous = item(66, 64, lock == -1 ? null : 23);
            if (lock >= 0) {
                final var tag = new CompoundTag();
                tag.putByte("minecraft:item_lock", (byte) lock);
                previous.setTag(tag);
            }
            f.set(0, previous);
            f.presentation(true, false, 3);
            assertFalse(f.state.handleAction(f.destroyAction(0, 1)));
            assertTrue(f.sent.isEmpty());
            assertSame(previous, f.inventory.getInventoryContainer().getItem(0));
        }
    }

    @Test
    void hotbarDestroyRequiresTheAcknowledgedOpeningAndCurrentGeneration() throws Exception {
        try (var f = new Fixture()) {
            final var previous = item(66, 64, 23);
            f.set(0, previous);
            f.presentation(true, false, 3);
            when(f.screens.acknowledgedContainer(1)).thenReturn(null);
            assertFalse(f.state.handleAction(f.destroyAction(0, 1)));
            when(f.screens.acknowledgedContainer(1)).thenReturn(f.inventory.getInventoryContainer());
            f.inventory.setCurrentContainerClosed(false);
            f.inventory.setCurrentContainer(f.inventory.getInventoryContainer());
            assertFalse(f.state.handleAction(f.destroyAction(0, 2)));
            assertTrue(f.sent.isEmpty());
            assertSame(previous, f.inventory.getInventoryContainer().getItem(0));
        }
    }

    private static BedrockItem item(final int id, final int count, final Integer networkId) {
        final var item = new BedrockItem(id);
        item.setAmount(count);
        item.setNetId(networkId);
        return item;
    }

    private static final class Fixture implements AutoCloseable {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final ItemRewriter items = mock(ItemRewriter.class);
        private final NativePlayerRecipeState state = spy(new NativePlayerRecipeState(this.user));
        private final PlayerInventoryScreenTracker screens = mock(PlayerInventoryScreenTracker.class);
        private NativePlayerInventoryMessage message;
        private final MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class);
        private final List<ItemStackRequestInfo> sent = new ArrayList<>();
        private final BedrockItem sample = item(66, 1, null);
        private final CreativeCatalog.CollectionEntry entry = new CreativeCatalog.CollectionEntry(this.sample,
                new CreativeCatalog.Entry(1808, 0, this.sample, null, false, true));

        private Fixture() {
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            when(this.user.get(InventoryRequestTracker.class)).thenReturn(this.requests);
            when(this.user.get(ItemRewriter.class)).thenReturn(this.items);
            when(this.items.maxStackSize(any())).thenReturn(64);
            when(this.items.canMerge(any(), any())).thenAnswer(call ->
                    ((BedrockItem) call.getArgument(0)).identifier() == ((BedrockItem) call.getArgument(1)).identifier());
            this.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any())).thenAnswer(call -> {
                final var request = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                this.sent.add(request);
                this.requests.getRequest(request.requestId()).capturePrediction(this.inventory);
                return null;
            });
        }

        private void presentation(final boolean creative, final boolean workbench, final int layout) throws Exception {
            this.inventory.setCurrentContainer(this.inventory.getInventoryContainer());
            when(this.user.get(PlayerInventoryScreenTracker.class)).thenReturn(this.screens);
            when(this.screens.acknowledgedContainer(1)).thenReturn(this.inventory.getInventoryContainer());
            final var context = NativePlayerRecipeState.class.getDeclaredField("context");
            context.setAccessible(true);
            context.set(this.state, PlayerRecipeContext.forContainer(this.user, this.inventory.getInventoryContainer()));
            final var opening = NativePlayerRecipeState.class.getDeclaredField("opening");
            opening.setAccessible(true);
            opening.setLong(this.state, 1);
            final var snapshot = new PlayerInventoryUi.State(workbench, creative, layout, 2, 5, 2, false, "", "All", "Crafting",
                    List.of(0, 0, 0, 0), List.of(), "", -1);
            this.message = new NativePlayerInventoryMessage(1, workbench ? 1 : 0, workbench ? 0 : 1, this.inventory.currentContainerGeneration(), 1,
                    GsonUtil.getGson().toJson(snapshot), Map.of());
            doNothing().when(this.state).tick();
            doReturn(true).when(this.state).actionsEnabled();
            doReturn(this.message).when(this.state).publication();
        }

        private NativePlayerInventoryAction destroyAction(final int slot, final long request) {
            return new NativePlayerInventoryAction(this.message.menuId(), this.message.opening(), this.message.generation(), this.message.revision(),
                    request, NativePlayerInventoryAction.Kind.AUTO_DESTROY, slot + 36, "", null);
        }

        private boolean pick() throws Exception {
            final var method = NativePlayerRecipeState.class.getDeclaredMethod("pickCreative", CreativeCatalog.CollectionEntry.class, boolean.class);
            method.setAccessible(true);
            return (boolean) method.invoke(this.state, this.entry, true);
        }

        private boolean place() throws Exception {
            final var method = NativePlayerRecipeState.class.getDeclaredMethod("placeCreative", CreativeCatalog.CollectionEntry.class);
            method.setAccessible(true);
            return (boolean) method.invoke(this.state, this.entry);
        }

        private void set(final int slot, final BedrockItem item) {
            this.requests.setPredictingClick(true);
            try {
                this.inventory.getInventoryContainer().setItem(slot, item);
            } finally {
                this.requests.setPredictingClick(false);
            }
        }

        private void reject() {
            this.requests.setPredictingClick(true);
            try {
                this.requests.restoreRejectedRequest(this.requests.getRequest(this.sent.getLast().requestId()));
            } finally {
                this.requests.setPredictingClick(false);
            }
        }

        @Override
        public void close() {
            this.packets.close();
        }
    }

}
