/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.State;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.block.AnvilContainer;
import net.raphimc.viabedrock.api.model.container.block.GrindstoneContainer;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IncrementalInventoryDragTest {

    @Test
    void unstackableCursorMovesIntoEmptySlots() {
        try (var f = new Fixture()) {
            f.inventory.getHudContainer().setItem(0, item(1, 11));
            final var items = f.user.get(ItemRewriter.class);
            doReturn(false).when(items).canMerge(any(), any());
            assertTrue(f.click(-999, 0));
            assertTrue(f.click(9, 1));
            assertEquals(1, f.sent.size());
            final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class,
                    f.batch.getFirst().actions().getFirst());
            assertEquals(1, place.count());
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            f.accept();
            assertEquals(1, f.menu.getItem(9).amount());
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        }
    }

    @Test
    void changedUnstackableCursorCancelsDrawingWithoutMovingItems() {
        try (var f = new Fixture()) {
            f.inventory.getHudContainer().setItem(0, item(1, 11));
            final var items = f.user.get(ItemRewriter.class);
            doReturn(false).when(items).canMerge(any(), any());
            assertTrue(f.click(-999, 0));
            final var changed = item(1, 11);
            final var tag = new CompoundTag();
            tag.putString("name", "Changed item");
            changed.setTag(tag);
            f.inventory.getHudContainer().setItem(0, changed);
            assertFalse(f.click(9, 1));
            assertFalse(f.menu.hasIncrementalDrag());
            assertTrue(f.sent.isEmpty());
            assertTrue(f.menu.getItem(9).isEmpty());
            assertEquals(changed, f.inventory.getHudContainer().getItem(0));
        }
    }

    @ParameterizedTest
    @CsvSource({"9,0,9", "4,0,4", "1,0,1", "9,60,4", "4,64,0"})
    void selectedSourceTapSignalsOnceAndTransfersOnlyTheAdmittedQuantity(
            final int quantity, final int destinationCount, final int transferred) {
        try (var f = new Fixture()) {
            f.source(8, 9);
            if (destinationCount > 0) {
                f.menu.setItem(9, item(destinationCount, 301));
            }
            assertTrue(f.menu.handleNativeSourceTap(0, (short) 8, (short) 9, quantity));
            assertFalse(f.menu.hasIncrementalDrag());
            assertEquals(9 - transferred, f.menu.getItem(8).amount());
            f.counts(destinationCount + transferred, 0, 0, 0);
            assertEquals(transferred == 0 ? 0 : 1, f.sent.size());
            if (transferred > 0) {
                f.transfers(new int[]{8, 9, transferred});
                f.accept();
                assertEquals(9 - transferred, f.menu.getItem(8).amount());
                f.counts(destinationCount + transferred, 0, 0, 0);
            }
            assertFalse(f.click(10, 1));
            f.packets.verify(() -> PacketFactory.sendBedrockCursorItemDrag(f.user, true), times(1));
            f.packets.verify(() -> PacketFactory.sendBedrockCursorItemDrag(f.user, false), times(1));
        }
    }

    @Test
    void rejectedSelectedSourceTapRestoresBothSlotsWithoutLeavingDrawingState() {
        try (var f = new Fixture()) {
            f.source(8, 9);
            f.menu.setItem(9, item(60, 301));
            assertTrue(f.menu.handleNativeSourceTap(0, (short) 8, (short) 9, 9));
            f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.getByValue(49), f.batch.getFirst().requestId(), null));
            assertEquals(9, f.menu.getItem(8).amount());
            assertEquals(300, f.menu.getItem(8).netId());
            f.counts(60, 0, 0, 0);
            assertEquals(301, f.menu.getItem(9).netId());
            assertFalse(f.menu.hasIncrementalDrag());
            assertFalse(f.requests.hasPending());
            assertFalse(f.click(10, 1));
            assertEquals(1, f.sent.size());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 4})
    void selectedBudgetRedistributesDirectlyWithoutPickingUpTheSource(final int budget) {
        try (var f = new Fixture()) {
            f.source(8, 9);
            assertTrue(f.menu.beginNativeSourceDrag((short) 8, budget));
            assertTrue(f.sent.isEmpty());
            assertTrue(f.click(8, 1));
            assertTrue(f.click(9, 1));
            f.counts(budget, 0, 0, 0);
            assertEquals(9 - budget, f.menu.getItem(8).amount());
            f.transfers(new int[]{8, 9, budget});
            f.accept();
            final int renewed = f.menu.getItem(9).netId();

            assertTrue(f.click(10, 1));
            final int half = budget / 2;
            f.counts(half, half, 0, 0);
            if (budget == 9) {
                f.transfers(new int[]{9, 10, 4}, new int[]{9, 8, 1});
            } else {
                f.transfers(new int[]{9, 10, 2});
            }
            assertEquals(renewed, ((ItemStackRequestAction.PlaceAction) f.batch.getFirst().actions().getFirst()).source().stackNetworkId());
            f.accept();
            assertTrue(f.click(11, 1));
            if (budget == 9) {
                f.transfers(new int[]{9, 11, 1}, new int[]{10, 11, 1}, new int[]{8, 11, 1});
            } else {
                f.transfers(new int[]{9, 11, 1}, new int[]{10, 8, 1});
            }
            f.accept();
            final int third = budget / 3;
            f.counts(third, third, third, 0);
            assertEquals(9 - third * 3, f.menu.getItem(8).amount());
            assertTrue(f.click(-999, 2));
            assertFalse(f.click(12, 1));
            assertEquals(3, f.sent.size());
            verify(f.inventory, never()).setCursorItemDrag(true);
            f.packets.verify(() -> PacketFactory.sendBedrockCursorItemDrag(eq(f.user), anyBoolean()), never());
        }
    }

    @ParameterizedTest
    @CsvSource({"false,8,9", "true,0,3", "true,31,3", "true,3,4"})
    void sourceDistributionRetainsItsOwnerAcrossContainerInventoryAndHotbarSlots(
            final boolean furnace, final int source, final int first) {
        try (var f = new Fixture(furnace)) {
            f.source(source, 9);
            assertTrue(f.menu.beginNativeSourceDrag((short) source, 9));
            f.input(first, 1);
            f.input(first + 1, 1);
            f.input(first + 2, 1);
            f.input(-999, 2);
            for (int reply = 0; reply < 3; reply++) {
                f.accept();
            }
            assertFalse(f.requests.hasPending());
            assertTrue(f.menu.getItemInJavaSlot((short) source).isEmpty());
            for (int slot = first; slot < first + 3; slot++) {
                assertEquals(3, f.menu.getItemInJavaSlot((short) slot).amount());
            }
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        }
    }

    @Test
    void sourceDistributionReturnsOnlyItsOwnContributionFromNearlyFullDestinations() {
        try (var f = new Fixture()) {
            f.source(8, 9);
            f.menu.setItem(9, item(63, 301));
            f.menu.setItem(10, item(60, 302));
            assertTrue(f.menu.beginNativeSourceDrag((short) 8, 9));
            f.input(9, 1);
            f.accept();
            f.input(10, 1);
            f.accept();
            f.input(11, 1);
            f.accept();
            f.counts(64, 63, 3, 0);
            assertEquals(2, f.menu.getItem(8).amount());
            assertEquals(132, f.menu.getItem(8).amount() + f.menu.getItem(9).amount()
                    + f.menu.getItem(10).amount() + f.menu.getItem(11).amount());
        }
    }

    @Test
    void rejectedSourceRedistributionRestoresAcceptedItemsAndDiscardsVisitsBeforeClosing() {
        try (var f = new Fixture()) {
            f.source(8, 9);
            assertTrue(f.menu.beginNativeSourceDrag((short) 8, 4));
            f.input(9, 1);
            f.accept();
            f.input(10, 1);
            f.input(11, 1);
            f.input(-999, 2);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            for (final var request : List.copyOf(f.batch)) {
                f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.getByValue(49), request.requestId(), null));
            }
            f.counts(4, 0, 0, 0);
            assertEquals(5, f.menu.getItem(8).amount());
            assertSame(f.menu, f.inventory.getPendingCloseContainer());
            assertFalse(f.requests.hasPending());
            assertFalse(f.menu.hasIncrementalDrag());
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void partialSourceRedistributionRejectionKeepsItsAcceptedPredecessorAndStopsTheGesture() {
        try (var f = new Fixture()) {
            f.source(8, 9);
            assertTrue(f.menu.beginNativeSourceDrag((short) 8, 9));
            f.input(9, 1);
            f.accept();
            f.input(10, 1);
            final var replies = f.responses();
            // The second transfer returns one remainder to the source. Reject it before
            // the first transfer's successful reply to exercise ordered reconciliation.
            f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.getByValue(49), replies.get(1).requestId(), null));
            f.requests.handleResponse(replies.getFirst());
            f.counts(5, 4, 0, 0);
            assertTrue(f.menu.getItem(8).isEmpty());
            assertFalse(f.requests.hasPending());
            assertFalse(f.menu.hasIncrementalDrag());
            assertFalse(f.click(11, 1));
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void sourceChangesCancelDistributionWithoutConsumingTheReplacementStack() {
        try (var f = new Fixture()) {
            f.source(8, 9);
            assertTrue(f.menu.beginNativeSourceDrag((short) 8, 4));
            f.input(9, 1);
            f.accept();
            f.menu.setItem(8, item(6, 999));
            assertFalse(f.click(10, 1));
            f.counts(4, 0, 0, 0);
            assertEquals(6, f.menu.getItem(8).amount());
            assertFalse(f.menu.hasIncrementalDrag());
            assertEquals(1, f.sent.size());
        }
    }

    @Test
    void eachDestinationRedistributesBeforeReleaseAndUsesRenewedStackIds() {
        try (var f = new Fixture()) {
            assertTrue(f.click(-999, 0));
            assertTrue(f.click(9, 1));
            f.counts(9, 0, 0, 0);
            f.accept();
            final int renewed = f.menu.getItem(9).netId();
            assertTrue(f.click(10, 1));
            f.counts(4, 4, 0, 1);
            final var returned = assertInstanceOf(ItemStackRequestAction.TakeAction.class, f.batch.getFirst().actions().getFirst());
            assertEquals(renewed, returned.source().stackNetworkId());
            final var placed = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, f.batch.getLast().actions().getFirst());
            assertEquals(f.batch.getFirst().requestId(), placed.source().stackNetworkId());
            f.accept();
            assertTrue(f.click(11, 1));
            f.counts(3, 3, 3, 0);
            assertTrue(f.click(-999, 2));
            f.accept();
            f.counts(3, 3, 3, 0);
            assertFalse(f.click(12, 1));
            assertEquals(3, f.sent.size());
            verify(f.inventory, times(1)).setCursorItemDrag(false);
            f.packets.verify(() -> PacketFactory.sendBedrockCursorItemDrag(f.user, true), times(1));
            f.packets.verify(() -> PacketFactory.sendBedrockCursorItemDrag(f.user, false), times(1));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void largeDragKeepsEveryUniqueDestinationUntilRepliesSettleBeforeClose(final boolean furnace) {
        try (var f = new Fixture(furnace)) {
            final int first = furnace ? 3 : 0;
            f.inventory.getHudContainer().setItem(0, item(64, 11));
            f.input(-999, 0);
            for (int slot = first; slot < first + 36; slot++) {
                f.input(slot, 1);
            }
            // Re-entering queued destinations must not consume another queue entry or share.
            for (int repeat = 0; repeat < 40; repeat++) {
                f.input(10, 1);
            }
            f.input(-999, 2);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            int replies = 0;
            while (f.requests.hasPending() && replies++ < 40) {
                f.accept();
            }
            assertFalse(f.requests.hasPending());
            assertEquals(36, f.sent.size());
            for (short slot = (short) first; slot < first + 36; slot++) {
                assertEquals(1, f.menu.getItemInJavaSlot(slot).amount(), "Destination " + slot);
            }
            assertEquals(28, f.inventory.getHudContainer().getItem(0).amount());
            assertSame(f.menu, f.inventory.getPendingCloseContainer());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void dragInMenuWithNamedSlotsAppliesEveryAcceptedTransfer(final boolean anvil) {
        try (var f = new Fixture(user -> anvil ? new AnvilContainer(user, (byte) 6, null, null)
                : new GrindstoneContainer(user, (byte) 6, null, null))) {
            f.input(-999, 0);
            f.input(3, 1);
            f.input(4, 1);
            f.input(-999, 2);
            int replies = 0;
            while (f.requests.hasPending() && replies++ < 10) {
                f.accept();
            }
            assertFalse(f.requests.hasPending());
            assertEquals(List.of(4, 4, 1), List.of(f.menu.getItemInJavaSlot((short) 3).amount(),
                    f.menu.getItemInJavaSlot((short) 4).amount(), f.inventory.getHudContainer().getItem(0).amount()));
        }
    }

    @Test
    void queuedVisitsCannotCrossTheReleaseAndStartOfAnotherDrag() {
        try (var f = new Fixture()) {
            f.input(-999, 4);
            f.input(9, 5);
            f.input(10, 5);
            f.input(-999, 6);
            f.input(-999, 0);
            f.input(11, 1);
            f.input(12, 1);
            f.input(-999, 2);
            int replies = 0;
            while (f.requests.hasPending() && replies++ < 10) {
                f.accept();
            }
            assertFalse(f.requests.hasPending());
            assertEquals(List.of(1, 1, 3, 3), List.of(f.menu.getItem(9).amount(), f.menu.getItem(10).amount(),
                    f.menu.getItem(11).amount(), f.menu.getItem(12).amount()));
            assertEquals(1, f.inventory.getHudContainer().getItem(0).amount());
        }
    }

    @Test
    void visitsAndReleaseWaitForResponsesWithoutLosingTheOriginalBudget() {
        try (var f = new Fixture()) {
            f.input(-999, 0);
            f.input(9, 1);
            f.input(10, 1);
            f.input(11, 1);
            f.input(-999, 2);
            assertEquals(1, f.sent.size());
            f.counts(9, 0, 0, 0);
            f.accept();
            f.counts(4, 4, 0, 1);
            f.accept();
            f.counts(3, 3, 3, 0);
            f.accept();
            assertFalse(f.requests.hasPending());
            assertEquals(3, f.sent.size());
            verify(f.inventory, times(1)).setCursorItemDrag(false);
        }
    }

    @Test
    void closeWaitsForEarlierDragVisitsAndRejectsNewInput() {
        try (var f = new Fixture()) {
            f.input(-999, 0);
            f.input(9, 1);
            f.input(10, 1);
            f.input(11, 1);
            f.input(-999, 2);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            assertTrue(f.requests.isWaitingForDragClose());
            assertNull(f.inventory.getPendingCloseContainer());
            assertFalse(f.requests.queueClick(f.menu, 0, (short) 12, (byte) 1, ContainerInput.QUICK_CRAFT));
            f.accept();
            f.counts(4, 4, 0, 1);
            assertNull(f.inventory.getPendingCloseContainer());
            f.accept();
            f.counts(3, 3, 3, 0);
            assertNull(f.inventory.getPendingCloseContainer());
            f.accept();
            f.counts(3, 3, 3, 0);
            assertSame(f.menu, f.inventory.getPendingCloseContainer());
            assertFalse(f.requests.isWaitingForDragClose());
            f.packets.verify(() -> PacketFactory.sendBedrockContainerClose(f.user, f.menu.containerId(), ContainerType.NONE), times(1));
        }
    }

    @Test
    void closeRetainsTheDragThatStartsWhileTheInitialPickupAwaitsItsReply() {
        try (var f = new Fixture()) {
            f.menu.setItem(12, item(9, 300));
            f.inventory.getHudContainer().setItem(0, BedrockItem.empty());
            assertTrue(f.menu.handleClick(0, (short) 12, (byte) 0, ContainerInput.PICKUP));
            f.input(-999, 0);
            f.input(9, 1);
            f.input(10, 1);
            f.input(11, 1);
            f.input(-999, 2);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            assertTrue(f.requests.isWaitingForDragClose());
            for (int index = 0; index < 4; index++) {
                f.accept();
            }
            f.counts(3, 3, 3, 0);
            assertTrue(f.menu.getItem(12).isEmpty());
            assertSame(f.menu, f.inventory.getPendingCloseContainer());
            assertEquals(4, f.sent.size());
        }
    }

    @Test
    void rejectedRedistributionStillClosesWithTheLastAcceptedItems() {
        try (var f = new Fixture()) {
            f.input(-999, 0);
            f.input(9, 1);
            f.accept();
            f.input(10, 1);
            f.input(11, 1);
            f.input(-999, 2);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            for (final var request : List.copyOf(f.batch)) {
                f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.getByValue(49), request.requestId(), null));
            }
            f.counts(9, 0, 0, 0);
            assertSame(f.menu, f.inventory.getPendingCloseContainer());
            assertFalse(f.requests.hasPending());
            assertFalse(f.requests.isWaitingForDragClose());
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void retiredDragCloseCannotCloseTheReplacementWithTheSameJavaMenuId() {
        try (var f = new Fixture()) {
            f.input(-999, 0);
            f.input(9, 1);
            f.input(10, 1);
            InventoryPackets.handleContainerClose(f.user, f.menu);
            f.inventory.setCurrentContainerClosed(false);
            final var replacement = new ChestContainer(f.user, f.menu.containerId(), null, null, 27);
            f.inventory.setCurrentContainer(replacement);
            replacement.setItem(10, item(7, 300));
            f.accept();
            assertSame(replacement, f.inventory.getCurrentContainer());
            assertNull(f.inventory.getPendingCloseContainer());
            assertEquals(7, replacement.getItem(10).amount());
            assertEquals(300, replacement.getItem(10).netId());
            assertFalse(f.requests.isWaitingForDragClose());
            f.packets.verify(() -> PacketFactory.sendBedrockContainerClose(eq(f.user), anyByte(), any()), never());
        }
    }

    @Test
    void rejectionRestoresTheLastAcceptedDistributionAndDiscardsQueuedVisits() {
        try (var f = new Fixture()) {
            f.click(-999, 0);
            f.click(9, 1);
            f.accept();
            f.click(10, 1);
            f.input(11, 1);
            for (final var request : List.copyOf(f.batch)) {
                f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.getByValue(49), request.requestId(), null));
            }
            assertFalse(f.requests.hasPending());
            f.counts(9, 0, 0, 0);
            assertFalse(f.click(11, 1));
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void duplicateSlotsAndLaterServerEditsCannotBeCollectedAsDragContributions() {
        try (var f = new Fixture()) {
            f.menu.setItem(9, item(63, 10));
            f.click(-999, 0);
            f.click(9, 1);
            f.counts(64, 0, 0, 8);
            f.accept();
            f.click(10, 1);
            f.counts(64, 4, 0, 4);
            f.accept();
            assertTrue(f.click(9, 1));
            assertEquals(2, f.sent.size());
            f.menu.setItem(10, item(3, 999));
            assertFalse(f.click(11, 1));
            f.counts(64, 3, 0, 4);
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void anUnnegotiatedClientRetainsReleaseTimeQuickCraft() {
        try (var f = new Fixture()) {
            f.channels.removeChannels(List.of(Container.INCREMENTAL_DRAG_CHANNEL));
            f.click(-999, 0);
            f.click(9, 1);
            f.click(10, 1);
            assertTrue(f.sent.isEmpty());
            f.counts(0, 0, 0, 9);
            assertTrue(f.click(-999, 2));
            f.counts(4, 4, 0, 1);
        }
    }

    @Test
    void secondaryDragPlacesOnePerUniqueDestinationAndStopsAfterCapabilityWithdrawal() {
        try (var f = new Fixture()) {
            f.click(-999, 4);
            f.click(9, 5);
            f.accept();
            f.click(10, 5);
            f.accept();
            f.click(11, 5);
            f.counts(1, 1, 1, 6);
            f.accept();
            assertTrue(f.sent.stream().flatMap(List::stream).allMatch(request ->
                    request.actions().getFirst() instanceof ItemStackRequestAction.PlaceAction place && place.count() == 1));
            f.channels.removeChannels(List.of(Container.INCREMENTAL_DRAG_CHANNEL));
            assertFalse(f.click(12, 5));
            f.counts(1, 1, 1, 6);
            assertEquals(3, f.sent.size());
        }
    }

    @Test
    void replacingTheMenuRetiresItsQueuedDragWithoutTouchingTheNewOpening() {
        try (var f = new Fixture()) {
            f.input(-999, 0);
            f.input(9, 1);
            f.input(10, 1);
            final var replacement = new ChestContainer(f.user, (byte) 6, null, null, 27);
            f.inventory.setCurrentContainerClosed(false);
            f.inventory.setCurrentContainer(replacement);
            replacement.setItem(10, item(7, 300));
            f.accept();
            assertEquals(7, replacement.getItem(10).amount());
            assertEquals(300, replacement.getItem(10).netId());
            assertEquals(1, f.sent.size());
            assertFalse(f.click(11, 1));
        }
    }

    private static BedrockItem item(final int amount, final int id) {
        final var item = new BedrockItem(2);
        item.setAmount(amount);
        item.setNetId(id);
        return item;
    }

    private static final class Fixture implements AutoCloseable {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = mock(UserConnection.class);
        private final MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class);
        private final MockedStatic<ViaBedrock> platform = mockStatic(ViaBedrock.class);
        private final InventoryTracker inventory;
        private final InventoryRequestTracker requests;
        private final ChannelStorage channels = new ChannelStorage();
        private final Container menu;
        private final List<List<ItemStackRequestInfo>> sent = new ArrayList<>();
        private List<ItemStackRequestInfo> batch;
        private int nextNetworkId = 100;

        private Fixture() {
            this(false);
        }

        private Fixture(final boolean furnace) {
            this(user -> furnace ? new FurnaceContainer(user, (byte) 6, null, null)
                    : new ChestContainer(user, (byte) 6, null, null, 27));
        }

        private Fixture(final Function<UserConnection, Container> menu) {
            when(this.user.get(any())).thenAnswer(call -> this.storage.computeIfAbsent(call.getArgument(0), key -> mock(key)));
            final var api = mock(ViaBedrockPlatform.class);
            when(api.getLogger()).thenReturn(Logger.getAnonymousLogger());
            this.platform.when(ViaBedrock::getPlatform).thenReturn(api);
            final var info = mock(ProtocolInfo.class);
            when(this.user.getProtocolInfo()).thenReturn(info);
            when(info.getServerState()).thenReturn(State.CONFIGURATION);
            this.inventory = spy(new InventoryTracker(this.user));
            this.requests = new InventoryRequestTracker(this.user);
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.storage.put(ChannelStorage.class, this.channels);
            this.channels.addChannels(List.of(Container.INCREMENTAL_DRAG_CHANNEL));
            when(this.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()).thenReturn(true);
            final var items = this.user.get(ItemRewriter.class);
            when(items.maxStackSize(any())).thenReturn(64);
            when(items.canMerge(any(), any())).thenAnswer(call -> !((BedrockItem) call.getArgument(0)).isDifferent(call.getArgument(1)));
            this.requests.setPredictingClick(true);
            this.menu = menu.apply(this.user);
            this.inventory.setCurrentContainer(this.menu);
            this.inventory.getHudContainer().setItem(0, item(9, 11));
            this.requests.setPredictingClick(false);
            this.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any())).thenAnswer(call -> {
                this.batch = List.of((ItemStackRequestInfo[]) call.getArgument(1));
                for (final var request : this.batch) {
                    final var retained = this.requests.getRequest(request.requestId());
                    if (!retained.hasPrediction()) {
                        retained.capturePrediction(this.inventory);
                    }
                }
                this.sent.add(this.batch);
                return null;
            });
        }

        private boolean click(final int slot, final int button) {
            return this.menu.handleClick(0, (short) slot, (byte) button, ContainerInput.QUICK_CRAFT);
        }

        private void source(final int javaSlot, final int amount) {
            this.inventory.getHudContainer().setItem(0, BedrockItem.empty());
            if (javaSlot < this.menu.javaSize()) {
                this.menu.setItem(this.menu.bedrockSlot(javaSlot), item(amount, 300));
            } else {
                final var owner = this.inventory.getInventoryContainer();
                owner.setItem(owner.bedrockSlot(javaSlot - this.menu.javaSize() + 9), item(amount, 300));
            }
        }

        private void transfers(final int[]... expected) {
            assertEquals(expected.length, this.batch.size());
            for (int index = 0; index < expected.length; index++) {
                final var action = assertInstanceOf(ItemStackRequestAction.PlaceAction.class,
                        this.batch.get(index).actions().getFirst());
                assertEquals(this.menu.getFullContainerName(expected[index][0]), action.source().container());
                assertEquals(expected[index][0], Byte.toUnsignedInt(action.source().slot()));
                assertEquals(this.menu.getFullContainerName(expected[index][1]), action.destination().container());
                assertEquals(expected[index][1], Byte.toUnsignedInt(action.destination().slot()));
                assertEquals(expected[index][2], action.count());
            }
        }

        private void input(final int slot, final int button) {
            if (this.requests.hasPending()) {
                assertTrue(this.requests.queueClick(this.menu, 0, (short) slot, (byte) button, ContainerInput.QUICK_CRAFT));
            } else {
                assertTrue(this.click(slot, button));
            }
        }

        private List<ItemStackResponseInfo> responses() {
            final var responses = new ArrayList<ItemStackResponseInfo>();
            for (final var request : this.batch) {
                final var action = request.actions().getFirst();
                final List<ItemStackRequestSlotInfo> slots;
                if (action instanceof ItemStackRequestAction.TakeAction take) {
                    slots = List.of(take.source(), take.destination());
                } else {
                    final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, action);
                    slots = List.of(place.source(), place.destination());
                }
                final var updates = new ArrayList<ItemStackResponseContainerInfo>();
                for (final var slot : slots) {
                    final var owner = this.inventory.getContainerFromName(slot.container(), Byte.toUnsignedInt(slot.slot()));
                    final var predicted = this.requests.getRequest(request.requestId()).predictedItem(owner, owner.slotFromRequest(Byte.toUnsignedInt(slot.slot())));
                    updates.add(new ItemStackResponseContainerInfo(slot.container(), List.of(new ItemStackResponseSlotInfo(slot.slot(), slot.slot(),
                            (byte) predicted.amount(), predicted.isEmpty() ? 0 : this.nextNetworkId++, "", null, 0))));
                }
                responses.add(new ItemStackResponseInfo(ItemStackNetResult.Success, request.requestId(), updates));
            }
            return responses;
        }

        private void accept() {
            final var responses = this.responses();
            // The response owner must reconcile a transfer batch in request order.
            for (final var response : responses.reversed()) {
                this.requests.handleResponse(response);
            }
        }

        private void counts(final int first, final int second, final int third, final int cursor) {
            assertEquals(List.of(first, second, third, cursor), List.of(this.menu.getItem(9).amount(), this.menu.getItem(10).amount(),
                    this.menu.getItem(11).amount(), this.inventory.getHudContainer().getItem(0).amount()));
        }

        @Override
        public void close() {
            this.packets.close();
            this.platform.close();
        }
    }

}
