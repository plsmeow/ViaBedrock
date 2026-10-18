/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackResponseType;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryTransferBatchTest {

    @Test
    void responsesWaitForTheWholeBatchAndReconcileInRequestOrder() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.sendTransferBatch(batch);
            fixture.packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()));
            fixture.packets.clearInvocations();
            final List<Integer> observed = new ArrayList<>();
            assertTrue(fixture.requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
                @Override
                public Container container() {
                    return fixture.furnace;
                }

                @Override
                public boolean apply() {
                    observed.add(fixture.furnace.getItem(0).netId());
                    return true;
                }
            }));
            fixture.requests.handleResponse(fixture.response(batch.getLast(), 9, 12, 202));
            fixture.requests.handleResponse(fixture.response(batch.getLast(), 9, 12, 202));
            assertTrue(fixture.requests.hasPending());
            assertEquals(12, fixture.furnace.getItem(0).amount());
            assertEquals(-5, fixture.furnace.getItem(0).netId());
            fixture.packets.verifyNoInteractions();
            assertTrue(observed.isEmpty());

            fixture.requests.handleResponse(fixture.response(batch.getFirst(), 0, 7, 201));
            assertFalse(fixture.requests.hasPending());
            assertEquals(item(12, 202), fixture.furnace.getItem(0));
            assertEquals(List.of(202), observed);
            assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
            assertTrue(fixture.inventory.getInventoryContainer().getItem(9).isEmpty());
        }
    }

    @Test
    void partialRejectionPreservesAcceptedCountsAndConfirmedNetworkIds() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.addTransferBatch(batch);
            fixture.requests.handleResponse(fixture.response(batch.getFirst(), 0, 7, 201));
            fixture.requests.handleResponse(rejected(batch.getLast()));
            assertFalse(fixture.requests.hasPending());
            assertEquals(item(7, 201), fixture.furnace.getItem(0));
            assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
            assertEquals(item(5, 1009), fixture.inventory.getInventoryContainer().getItem(9));
        }
    }

    @Test
    void rejectedBatchRestoresItsOldestSnapshotRatherThanAnIntermediatePrediction() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.addTransferBatch(batch);
            fixture.requests.handleResponse(rejected(batch.getLast()));
            fixture.requests.handleResponse(rejected(batch.getFirst()));
            assertFalse(fixture.requests.hasPending());
            assertTrue(fixture.furnace.getItem(0).isEmpty());
            assertEquals(item(7, 1000), fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(item(5, 1009), fixture.inventory.getInventoryContainer().getItem(9));
        }
    }

    @Test
    void rejectionDoesNotOverwriteNewerAuthoritativeContents() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.addTransferBatch(batch);
            fixture.furnace.setItem(0, item(3, 301));
            fixture.furnace.markServerUpdate();
            fixture.inventory.getInventoryContainer().setItem(9, item(8, 309));
            fixture.inventory.getInventoryContainer().markServerUpdate();
            fixture.requests.handleResponse(rejected(batch.getFirst()));
            fixture.requests.handleResponse(rejected(batch.getLast()));
            assertEquals(item(3, 301), fixture.furnace.getItem(0));
            assertEquals(item(8, 309), fixture.inventory.getInventoryContainer().getItem(9));
        }
    }

    @Test
    void laterServerContentsSupersedeAnEarlierBufferedAcknowledgment() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.addTransferBatch(batch);
            fixture.requests.handleResponse(fixture.response(batch.getFirst(), 0, 7, 201));
            fixture.furnace.setItem(0, item(3, 301));
            fixture.furnace.markServerUpdate();
            final var last = fixture.response(batch.getLast(), 9, 12, 202);
            fixture.requests.handleResponse(new ItemStackResponseInfo(last.result(), last.requestId(),
                    List.of(last.containers().getLast())));
            assertFalse(fixture.requests.hasPending());
            assertEquals(item(3, 301), fixture.furnace.getItem(0));
            assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
            assertTrue(fixture.inventory.getInventoryContainer().getItem(9).isEmpty());
        }
    }

    @Test
    void replacementMenuIgnoresResponsesFromThePreviousOwner() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            fixture.requests.addTransferBatch(batch);
            fixture.inventory.setCurrentContainerClosed(false);
            final var replacement = new FurnaceContainer(fixture.user, (byte) 5, null, null);
            fixture.inventory.setCurrentContainer(replacement);
            replacement.setItem(0, item(2, 303));
            fixture.requests.handleResponse(fixture.response(batch.getFirst(), 0, 7, 201));
            fixture.requests.handleResponse(fixture.response(batch.getLast(), 9, 12, 202));
            assertFalse(fixture.requests.hasPending());
            assertEquals(item(2, 303), replacement.getItem(0));
        }
    }

    @Test
    void failedSubmissionRestoresTheWholeBatchAndReleasesPendingOwnership() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            final var error = new IllegalStateException();
            fixture.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenThrow(error);
            assertSame(error, assertThrows(IllegalStateException.class, () -> fixture.requests.sendTransferBatch(batch)));
            assertFalse(fixture.requests.hasPending());
            assertTrue(fixture.furnace.getItem(0).isEmpty());
            assertEquals(item(7, 1000), fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(item(5, 1009), fixture.inventory.getInventoryContainer().getItem(9));
        }
    }

    @Test
    void registrationRejectsDuplicateOrUncapturedRequestsWithoutLeavingPendingState() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepare();
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.requests.addTransferBatch(List.of(batch.getFirst(), batch.getFirst())));
            assertFalse(fixture.requests.hasPending());
            final var uncaptured = new InventoryRequestStorage(batch.getFirst().requestInfo(), 0,
                    fixture.inventory.getHudContainer().copy(), List.of(fixture.furnace.copy()));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.requests.addTransferBatch(List.of(uncaptured)));
            assertFalse(fixture.requests.hasPending());
            fixture.requests.addTransferBatch(batch);
            assertThrows(IllegalStateException.class,
                    () -> fixture.requests.addRequest(batch.getFirst()));
            assertThrows(IllegalStateException.class,
                    () -> fixture.requests.removeRequest(batch.getFirst().requestInfo().requestId()));
        }
    }

    @Test
    void craftingBatchReconcilesCreatedOutputAfterOutOfOrderResponses() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepareCrafting();
            fixture.requests.sendCraftingBatch(batch);
            fixture.requests.handleResponse(fixture.craftingResponse(batch.getLast(), true));
            assertTrue(fixture.requests.hasPending());
            fixture.requests.handleResponse(fixture.craftingResponse(batch.getFirst(), false));
            assertFalse(fixture.requests.hasPending());
            assertTrue(fixture.inventory.getHudContainer().getItem(28).isEmpty());
            assertEquals(item(64, 208), fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(item(64, 209), fixture.inventory.getInventoryContainer().getItem(1));
        }
    }

    @Test
    void rejectedLaterCraftKeepsTheAcceptedGridAndOutputCounts() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepareCrafting();
            fixture.requests.addCraftingBatch(batch);
            fixture.requests.handleResponse(rejected(batch.getLast()));
            fixture.requests.handleResponse(fixture.craftingResponse(batch.getFirst(), false));
            assertFalse(fixture.requests.hasPending());
            assertEquals(15, fixture.inventory.getHudContainer().getItem(28).amount());
            assertEquals(207, fixture.inventory.getHudContainer().getItem(28).netId());
            assertEquals(item(64, 208), fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(item(4, 209), fixture.inventory.getInventoryContainer().getItem(1));
        }
    }

    @Test
    void rejectedCraftingBatchRestoresTheGridAndOutputBeforeAnyCraft() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepareCrafting();
            fixture.requests.addCraftingBatch(batch);
            fixture.requests.handleResponse(rejected(batch.getFirst()));
            fixture.requests.handleResponse(rejected(batch.getLast()));
            assertFalse(fixture.requests.hasPending());
            assertEquals(31, fixture.inventory.getHudContainer().getItem(28).amount());
            assertEquals(207, fixture.inventory.getHudContainer().getItem(28).netId());
            assertEquals(item(4, 208), fixture.inventory.getInventoryContainer().getItem(0));
            assertTrue(fixture.inventory.getInventoryContainer().getItem(1).isEmpty());
        }
    }

    @Test
    void batchAdmissionKeepsOrdinaryTransfersAndCraftingOperationsSeparate() {
        try (var fixture = new Fixture()) {
            final var batch = fixture.prepareCrafting();
            assertThrows(IllegalArgumentException.class, () -> fixture.requests.addTransferBatch(batch));
            final var original = batch.getLast();
            final var actions = new ArrayList<>(original.requestInfo().actions());
            actions.add(new ItemStackRequestAction.DestroyAction(1, fixture.inventory.getInventoryContainer().requestSlotInfo(0, 208)));
            final var invalid = new InventoryRequestStorage(new ItemStackRequestInfo(original.requestInfo().requestId(),
                    actions, List.of(), TextProcessingEventOrigin.unknown), 0, original.prevCursorContainer(), original.prevContainers());
            invalid.capturePrediction(fixture.inventory);
            assertThrows(IllegalArgumentException.class, () -> fixture.requests.addCraftingBatch(List.of(invalid)));
            assertFalse(fixture.requests.hasPending());
            fixture.packets.verifyNoInteractions();
        }
    }

    private static ItemStackResponseInfo rejected(final InventoryRequestStorage request) {
        // BDS 1.26.60.6 returns status 49 without the optional container list.
        final var wire = Unpooled.buffer();
        try {
            wire.writeByte(49);
            BedrockTypes.VAR_INT.write(wire, request.requestInfo().requestId());
            wire.writeBoolean(false);
            final var response = new ItemStackResponseType().read(wire);
            assertNull(response.containers());
            assertFalse(wire.isReadable());
            return response;
        } finally {
            wire.release();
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
        private final MockedStatic<ViaBedrock> viaBedrock = mockStatic(ViaBedrock.class);
        private final InventoryTracker inventory;
        private final InventoryRequestTracker requests;
        private final FurnaceContainer furnace;

        private Fixture() {
            when(this.user.get(any())).thenAnswer(call -> this.storage.computeIfAbsent(call.getArgument(0), key -> mock(key)));
            final var platform = mock(ViaBedrockPlatform.class);
            when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
            this.viaBedrock.when(ViaBedrock::getPlatform).thenReturn(platform);
            this.inventory = new InventoryTracker(this.user);
            this.requests = new InventoryRequestTracker(this.user);
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.requests.setPredictingClick(true);
            this.furnace = new FurnaceContainer(this.user, (byte) 5, null, null);
            this.inventory.setCurrentContainer(this.furnace);
        }

        private List<InventoryRequestStorage> prepare() {
            final var player = this.inventory.getInventoryContainer();
            player.setItem(0, item(7, 1000));
            player.setItem(9, item(5, 1009));
            return List.of(this.transfer(0, 7), this.transfer(9, 5));
        }

        private InventoryRequestStorage transfer(final int source, final int amount) {
            final var player = this.inventory.getInventoryContainer();
            final int id = this.requests.nextRequestId();
            final var request = new InventoryRequestStorage(new ItemStackRequestInfo(id,
                    List.of(new ItemStackRequestAction.PlaceAction(amount,
                            player.requestSlotInfo(source, player.getItem(source).netId()),
                            this.furnace.requestSlotInfo(0, this.furnace.getItem(0).isEmpty() ? 0 : this.furnace.getItem(0).netId()))),
                    List.of(), TextProcessingEventOrigin.unknown), 0,
                    this.inventory.getHudContainer().copy(), List.of(this.furnace.copy(), player.copy()));
            this.furnace.setItem(0, item(this.furnace.getItem(0).amount() + amount, id));
            player.setItem(source, BedrockItem.empty());
            request.capturePrediction(this.inventory);
            return request;
        }

        private List<InventoryRequestStorage> prepareCrafting() {
            final var player = this.inventory.getInventoryContainer();
            final var hud = this.inventory.getHudContainer();
            this.inventory.setCurrentContainerClosed(false);
            this.inventory.setCurrentContainer(player);
            final var log = new BedrockItem(1);
            log.setAmount(31);
            log.setNetId(207);
            hud.setItem(28, log);
            player.setItem(0, item(4, 208));
            final var firstOutput = new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, -3);
            final var first = new InventoryRequestStorage(new ItemStackRequestInfo(-3, List.of(
                    new ItemStackRequestAction.CraftRecipeAction(3587, 16),
                    new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(item(4, 0)), 1),
                    new ItemStackRequestAction.ConsumeAction(16, hud.requestSlotInfo(28, 207)),
                    new ItemStackRequestAction.PlaceAction(60, firstOutput, player.requestSlotInfo(0, 208)),
                    new ItemStackRequestAction.PlaceAction(4, firstOutput, player.requestSlotInfo(1, 0))),
                    List.of(), TextProcessingEventOrigin.unknown), 0, hud.copy(), List.of(player.copy()));
            final var remaining = log.copy();
            remaining.setAmount(15);
            remaining.setNetId(-3);
            hud.setItem(28, remaining);
            player.setItem(0, item(64, -3));
            player.setItem(1, item(4, -3));
            first.capturePrediction(this.inventory);
            final var lastOutput = new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, -5);
            final var last = new InventoryRequestStorage(new ItemStackRequestInfo(-5, List.of(
                    new ItemStackRequestAction.CraftRecipeAction(3587, 15),
                    new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(item(4, 0)), 1),
                    new ItemStackRequestAction.ConsumeAction(15, hud.requestSlotInfo(28, -3)),
                    new ItemStackRequestAction.PlaceAction(60, lastOutput, player.requestSlotInfo(1, -3))),
                    List.of(), TextProcessingEventOrigin.unknown), 0, hud.copy(), List.of(player.copy()));
            hud.setItem(28, BedrockItem.empty());
            player.setItem(1, item(64, -5));
            last.capturePrediction(this.inventory);
            return List.of(first, last);
        }

        private ItemStackResponseInfo craftingResponse(final InventoryRequestStorage request, final boolean last) {
            final var player = this.inventory.getInventoryContainer();
            final var hud = this.inventory.getHudContainer();
            final var output = last
                    ? List.of(new ItemStackResponseSlotInfo((byte) 1, (byte) 1, (byte) 64, 209, "", null, 0))
                    : List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 64, 208, "", null, 0),
                            new ItemStackResponseSlotInfo((byte) 1, (byte) 1, (byte) 4, 209, "", null, 0));
            return new ItemStackResponseInfo(ItemStackNetResult.Success, request.requestInfo().requestId(), List.of(
                    new ItemStackResponseContainerInfo(hud.getFullContainerName(28), List.of(
                            new ItemStackResponseSlotInfo((byte) 28, (byte) 28, (byte) (last ? 0 : 15), last ? 0 : 207, "", null, 0))),
                    new ItemStackResponseContainerInfo(player.getFullContainerName(0), output)));
        }

        private ItemStackResponseInfo response(final InventoryRequestStorage request, final int source,
                                               final int amount, final int id) {
            return new ItemStackResponseInfo(ItemStackNetResult.Success, request.requestInfo().requestId(), List.of(
                    new ItemStackResponseContainerInfo(this.furnace.getFullContainerName(0),
                            List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) amount, id, "", null, 0))),
                    new ItemStackResponseContainerInfo(this.inventory.getInventoryContainer().getFullContainerName(source),
                            List.of(new ItemStackResponseSlotInfo((byte) source, (byte) source, (byte) 0, 0, "", null, 0)))));
        }

        @Override
        public void close() {
            this.viaBedrock.close();
            this.packets.close();
        }
    }

}
