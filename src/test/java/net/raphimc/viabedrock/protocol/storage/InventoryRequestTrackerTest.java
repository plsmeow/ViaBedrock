/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.api.model.container.entity.MerchantContainer;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.container.block.EnchantmentContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

class InventoryRequestTrackerTest {

    @Test
    void recipePlacementWaitsForLegacyOffhandConfirmationAndCursorPlacement() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        requests.setPredictingClick(true);
        final BedrockItem shield = new BedrockItem(358);
        shield.setNetId(17);
        assertTrue(requests.canStartRecipePlacement());
        requests.awaitLegacyOffhand(shield);
        assertFalse(requests.canStartRecipePlacement());
        inventory.getOffhandContainer().setItem(0, shield.copy());
        assertTrue(requests.handleLegacyOffhandUpdate(inventory.getOffhandContainer()));
        assertTrue(requests.canStartRecipePlacement());
        requests.awaitLegacyOffhandTake(shield);
        assertFalse(requests.canStartRecipePlacement());
        inventory.getOffhandContainer().setItem(0, BedrockItem.empty());
        assertTrue(requests.handleLegacyOffhandUpdate(inventory.getOffhandContainer()));
        assertTrue(requests.hasLegacyOffhandCursor());
        assertFalse(requests.canStartRecipePlacement());
    }

    @Test
    void serverClearedCursorStopsRoutingInventoryClicksThroughTheLegacyOffhandCursor() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        requests.setPredictingClick(true);
        final BedrockItem shield = new BedrockItem(358);
        inventory.getOffhandContainer().setItem(0, shield.copy());
        requests.awaitLegacyOffhandTake(shield);
        inventory.getOffhandContainer().setItem(0, BedrockItem.empty());
        assertTrue(requests.handleLegacyOffhandUpdate(inventory.getOffhandContainer()));
        assertTrue(requests.hasLegacyOffhandCursor());

        // A legacy server returns the carried stack when the inventory closes and empties the cursor.
        inventory.getHudContainer().setItem(0, BedrockItem.empty());
        requests.handleAuthoritativeSlot(inventory.getHudContainer(), 0);

        assertFalse(requests.hasLegacyOffhandCursor());
        assertFalse(InventoryPackets.handleLegacyOffhandClick(user, inventory.getInventoryContainer(),
                (short) 9, (byte) 0, ContainerInput.PICKUP));
    }

    @Test
    void successfulOffhandResponseOverridesContentReceivedDuringPredictionBeforeQueuedPlacement() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        inventory.setCurrentContainer(inventory.getInventoryContainer());
        requests.setPredictingClick(true);
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        shield.setNetId(2);
        inventory.getOffhandContainer().setItem(0, shield.copy());
        final Container previousOffhand = inventory.getOffhandContainer().copy();
        final Container previousCursor = inventory.getHudContainer().copy();
        final int takeId = requests.nextRequestId();
        requests.addRequest(new InventoryRequestStorage(new ItemStackRequestInfo(takeId,
                List.of(), List.of(), TextProcessingEventOrigin.unknown), 0, previousCursor,
                List.of(previousOffhand)));
        inventory.getOffhandContainer().setItem(0, BedrockItem.empty());
        inventory.getHudContainer().setItem(0, shield.copy());
        requests.getRequest(takeId).capturePrediction(inventory);

        // The inventory-open snapshot arrives after the locally predicted take.
        inventory.getOffhandContainer().setItems(new BedrockItem[] {shield.copy()});
        inventory.getOffhandContainer().markServerUpdate();
        inventory.getHudContainer().setItem(0, shield.copy());
        inventory.getHudContainer().markServerUpdate();
        final List<ItemStackRequestAction.PlaceAction> placements = new ArrayList<>();
        assertTrue(requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
            @Override
            public Container container() {
                return inventory.getInventoryContainer();
            }

            @Override
            public boolean apply() {
                final BedrockItem cursor = inventory.getHudContainer().getItem(0);
                placements.add(new ItemStackRequestAction.PlaceAction(cursor.amount(),
                        inventory.getHudContainer().requestSlotInfo(0, cursor.netId()),
                        this.container().requestSlotInfo(9, 0)));
                final InventoryRequestStorage placement = new InventoryRequestStorage(new ItemStackRequestInfo(
                        requests.nextRequestId(), List.of(), List.of(), TextProcessingEventOrigin.unknown),
                        0, inventory.getHudContainer().copy(), List.of(this.container().copy()));
                requests.addRequest(placement);
                placement.capturePrediction(inventory);
                return true;
            }
        }));
        requests.drainQueuedInteractions();
        assertTrue(placements.isEmpty());

        requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, takeId,
                List.of(new ItemStackResponseContainerInfo(
                                new FullContainerName(ContainerEnumName.OffhandContainer, null),
                                List.of(new ItemStackResponseSlotInfo((byte) 1, (byte) 1, (byte) 0,
                                        0, "", null, 0))),
                        new ItemStackResponseContainerInfo(
                                new FullContainerName(ContainerEnumName.CursorContainer, null),
                                List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 1,
                                        3, "", null, 0))))), requests.getRequest(takeId));
        requests.removeRequest(takeId);
        requests.drainQueuedInteractions();

        assertTrue(inventory.getOffhandContainer().getItem(0).isEmpty());
        assertEquals(1, inventory.getHudContainer().getItem(0).amount());
        assertEquals(3, inventory.getHudContainer().getItem(0).netId());
        assertEquals(1, placements.size());
        assertEquals(3, placements.get(0).source().stackNetworkId());
        assertTrue(requests.hasPending());
        requests.drainQueuedInteractions();
        assertEquals(1, placements.size());
    }

    @Test
    void inventoryOpenWithoutScreenClicksRemainsPendingUntilAcknowledgedOrExpired() {
        final InventoryRequestTracker.PendingInventoryOpenClicks pending =
                new InventoryRequestTracker.PendingInventoryOpenClicks();
        assertTrue(pending.begin(100));
        assertFalse(pending.begin(104));
        assertTrue(pending.isWaiting());
        assertFalse(pending.expire(104, 5));
        assertTrue(pending.expire(105, 5));
        assertFalse(pending.isWaiting());

        assertTrue(pending.begin(200));
        assertTrue(pending.drain().isEmpty());
        assertFalse(pending.isWaiting());
    }

    @Test
    void successfulResponseRestoresPredictedIdentityAfterEmptyOrReplacedInventoryContent() {
        for (int scenario = 0; scenario < 3; scenario++) {
            final boolean offhand = scenario == 0;
            final Map<Class<?>, Object> storage = new HashMap<>();
            final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                    UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                    (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
            final InventoryTracker inventory = new InventoryTracker(user);
            final InventoryRequestTracker requests = new InventoryRequestTracker(user);
            storage.put(InventoryTracker.class, inventory);
            storage.put(InventoryRequestTracker.class, requests);
            requests.setPredictingClick(true);
            final Container target = offhand ? inventory.getOffhandContainer() : inventory.getInventoryContainer();
            final int slot = offhand ? 0 : 9;
            final BedrockItem previous = offhand ? BedrockItem.empty() : new BedrockItem(388);
            if (!previous.isEmpty()) {
                previous.setAmount(1);
                previous.setNetId(2);
            }
            target.setItem(slot, previous.copy());
            final InventoryRequestStorage request = new InventoryRequestStorage(
                    new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                    0, inventory.getHudContainer().copy(), List.of(target.copy()));
            final BedrockItem predicted = new BedrockItem(offhand ? 358 : 399);
            predicted.setAmount(1);
            target.setItem(slot, predicted);
            request.capturePrediction(inventory);
            final BedrockItem authoritative = predicted.copy();
            authoritative.setNetId(3);
            final CompoundTag authoritativeTag = new CompoundTag();
            authoritativeTag.putInt("Damage", 7);
            authoritative.setTag(authoritativeTag);
            predicted.setIdentifier(1);
            predicted.setAmount(64);
            target.setItem(slot, scenario == 2 ? authoritative : previous.copy());
            target.markServerUpdate();

            final ContainerEnumName name = offhand ? ContainerEnumName.OffhandContainer
                    : ContainerEnumName.CombinedHotbarAndInventoryContainer;
            final byte requestSlot = (byte) target.requestSlot(slot);
            requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                    List.of(new ItemStackResponseContainerInfo(new FullContainerName(name, null),
                            List.of(new ItemStackResponseSlotInfo(requestSlot, requestSlot,
                                    (byte) 1, 3, "", null, 0))))), request);

            assertEquals(offhand ? 358 : 399, target.getItem(slot).identifier());
            assertEquals(1, target.getItem(slot).amount());
            assertEquals(3, target.getItem(slot).netId());
            if (scenario == 2) {
                assertEquals(7, target.getItem(slot).tag().getInt("Damage"));
            }
            assertEquals(offhand ? 0 : 388, request.prevContainers().get(0).getItem(slot).identifier());
        }
    }

    @Test
    void successfulResponseCorrectsDurabilityWhenTheStackNetworkIdStaysTheSame() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        requests.setPredictingClick(true);
        final Container target = inventory.getInventoryContainer();
        final BedrockItem current = new BedrockItem(388);
        current.setAmount(1);
        current.setNetId(29);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("Damage", 5);
        current.setTag(tag);
        target.setItem(9, current);
        final InventoryRequestStorage request = new InventoryRequestStorage(
                new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                0, inventory.getHudContainer().copy(), List.of(target.copy()));
        request.capturePrediction(inventory);
        final byte slot = (byte) target.requestSlot(9);
        requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                List.of(new ItemStackResponseContainerInfo(new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                        List.of(new ItemStackResponseSlotInfo(slot, slot, (byte) 1, 29, "", null, 20))))), request);

        assertEquals(20, target.getItem(9).tag().getInt("Damage"));
        assertEquals(29, target.getItem(9).netId());
        assertEquals(5, request.prevContainers().getFirst().getItem(9).tag().getInt("Damage"));
    }

    @Test
    void successfulResponseRestoresPlayerWindowPredictionAfterWindowCloses() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        final InventoryContainer playerWindow = new InventoryContainer(user, (byte) 7, null,
                inventory.getInventoryContainer());
        inventory.setCurrentContainer(playerWindow);
        final BedrockItem emerald = new BedrockItem(388);
        emerald.setAmount(1);
        emerald.setNetId(2);
        playerWindow.setItem(9, emerald.copy());
        final InventoryRequestStorage request = new InventoryRequestStorage(
                new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                0, inventory.getHudContainer().copy(), List.of(playerWindow.copy()));
        final BedrockItem result = new BedrockItem(399);
        result.setAmount(1);
        playerWindow.setItem(9, result);
        request.capturePrediction(inventory);
        inventory.setCurrentContainerClosed(false);
        inventory.getInventoryContainer().setItem(9, emerald.copy());
        inventory.getInventoryContainer().markServerUpdate();

        requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                List.of(new ItemStackResponseContainerInfo(
                        new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                        List.of(new ItemStackResponseSlotInfo((byte) 9, (byte) 9,
                                (byte) 1, 3, "", null, 0))))), request);

        assertEquals(399, inventory.getInventoryContainer().getItem(9).identifier());
        assertEquals(1, playerWindow.getItem(9).amount());
        assertEquals(3, playerWindow.getItem(9).netId());
        assertEquals(388, request.prevContainers().get(0).getItem(9).identifier());
        assertEquals(2, request.prevContainers().get(0).getItem(9).netId());
    }

    @Test
    void craftingClicksSnapshotMappedInputAndInventoryContainersOnceAndRollbackBoth() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        final ItemRewriter items = mock(ItemRewriter.class);
        when(items.maxStackSize(any())).thenReturn(64);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        storage.put(ItemRewriter.class, items);
        storage.put(CraftingDataTracker.class, mock(CraftingDataTracker.class));
        final CraftingTableContainer table = new CraftingTableContainer(user, (byte) 5, null, null);
        inventory.setCurrentContainer(table);
        final BedrockItem ingredient = new BedrockItem(358);
        ingredient.setAmount(4);
        ingredient.setNetId(17);
        final ItemStackRequestInfo[] sent = new ItemStackRequestInfo[1];
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(user), any())).thenAnswer(call -> {
                sent[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                requests.getRequest(sent[0].requestId()).capturePrediction(inventory);
                return null;
            });
            for (final short javaSlot : new short[]{1, 10}) {
                final boolean input = javaSlot == 1;
                final Container source = input ? table : inventory.getInventoryContainer();
                final int nativeSlot = input ? 32 : 9;
                source.setItem(nativeSlot, ingredient.copy());
                assertTrue(table.handleClick(0, javaSlot, (byte) 0, ContainerInput.PICKUP));
                final InventoryRequestStorage request = requests.getRequest(sent[0].requestId());
                assertEquals(input ? 1 : 2, request.prevContainers().size());
                assertEquals(List.of(new ItemStackRequestAction.TakeAction(4,
                        source.requestSlotInfo(nativeSlot, 17),
                        inventory.getHudContainer().requestSlotInfo(0, 0))), sent[0].actions());
                assertTrue(source.getItem(nativeSlot).isEmpty());
                assertEquals(4, inventory.getHudContainer().getItem(0).amount());
                requests.restoreRejectedRequest(request);
                requests.removeRequest(request.requestInfo().requestId());
                assertEquals(4, source.getItem(nativeSlot).amount());
                assertEquals(17, source.getItem(nativeSlot).netId());
                assertTrue(inventory.getHudContainer().getItem(0).isEmpty());
            }
            final Container snapshot = table.copy();
            inventory.setCurrentContainerClosed(false);
            assertNull(InventoryRequestStorage.resolveSnapshotContainer(inventory, snapshot));
        }
    }

    @Test
    void requestPredictionSnapshotsPreserveCraftingAndEnchantingWireSlotMappings() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        storage.put(InventoryTracker.class, inventory);
        final Container[] containers = {
            new CraftingTableContainer(user, (byte) 5, null, null),
            new EnchantmentContainer(user, (byte) 6, null, null),
            new MerchantContainer(user, (byte) 8, null, -42, true, true, 0, List.of())
        };
        for (final Container container : containers) {
            inventory.setCurrentContainer(container);
            final int slot = container instanceof CraftingTableContainer ? 32
                    : container instanceof MerchantContainer ? 4 : 14;
            final InventoryRequestStorage request = new InventoryRequestStorage(
                    new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                    0, inventory.getHudContainer().copy(), List.of(container.copy()));
            final BedrockItem predicted = new BedrockItem(358);
            predicted.setAmount(1);
            predicted.setNetId(2);
            container.setItem(slot, predicted);
            request.capturePrediction(inventory);
            container.setItem(slot, BedrockItem.empty());

            assertTrue(request.prevContainers().get(0).getItem(slot).isEmpty());
            assertEquals(358, request.predictedItem(container, slot).identifier());
            assertEquals(2, request.predictedItem(container, slot).netId());
            inventory.setCurrentContainerClosed(false);
        }
    }

    @Test
    void globalInteractionsWaitForInventoryCloseAndAuthoritativeResponses() {
        final Map<Class<?>, Object> storage = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? storage.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        storage.put(InventoryTracker.class, inventory);
        storage.put(InventoryRequestTracker.class, requests);
        final List<Integer> applied = new ArrayList<>();
        final List<Integer> requestIds = new ArrayList<>();
        final int initialRequestId = requests.nextRequestId();
        requests.addRequest(pendingRequest(initialRequestId, inventory));

        for (int sequence = 0; sequence < 3; sequence++) {
            final int index = sequence;
            assertTrue(requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
                @Override
                public Container container() {
                    return inventory.getInventoryContainer();
                }

                @Override
                public boolean isScreenInteraction() {
                    return false;
                }

                @Override
                public boolean isValid(final InventoryTracker tracker) {
                    return tracker.getInventoryContainer() == this.container();
                }

                @Override
                public boolean apply() {
                    applied.add(index);
                    final int id = requests.nextRequestId();
                    requestIds.add(id);
                    requests.addRequest(pendingRequest(id, inventory));
                    return true;
                }
            }));
            assertTrue(requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
                @Override
                public Container container() {
                    return inventory.getInventoryContainer();
                }

                @Override
                public boolean apply() {
                    throw new AssertionError("A closed screen interaction must be discarded");
                }
            }));
        }
        inventory.setCurrentContainer(inventory.getInventoryContainer());
        inventory.markPendingClose(inventory.getInventoryContainer());
        requests.drainQueuedInteractions();
        assertTrue(applied.isEmpty());
        requests.removeRequest(initialRequestId);
        requests.drainQueuedInteractions();
        assertTrue(applied.isEmpty());
        inventory.setCurrentContainerClosed(false);
        assertEquals(List.of(0), applied);
        for (int sequence = 0; sequence < 3; sequence++) {
            requests.drainQueuedInteractions();
            assertEquals(sequence + 1, applied.size());
            assertEquals(sequence, applied.get(sequence));
            assertTrue(requests.hasPending());
            requests.drainQueuedInteractions();
            assertEquals(sequence + 1, applied.size());
            requests.removeRequest(requestIds.get(sequence));
        }
        requests.drainQueuedInteractions();
        assertEquals(List.of(0, 1, 2), applied);
        assertFalse(requests.hasPending());
    }

    private static InventoryRequestStorage pendingRequest(final int id, final InventoryTracker inventory) {
        return new InventoryRequestStorage(new ItemStackRequestInfo(id, List.of(), List.of(),
                TextProcessingEventOrigin.unknown), 0, inventory.getHudContainer(),
                List.of(inventory.getInventoryContainer()));
    }

    @Test
    void successfulResponseAppliesTheNativeDurabilityCorrection() {
        final BedrockItem current = new BedrockItem(276);
        current.setAmount(1);
        current.setNetId(17);
        final CompoundTag originalTag = new CompoundTag();
        originalTag.putInt("Damage", 5);
        originalTag.putString("keep", "unrelated");
        current.setTag(originalTag);
        // Installed Bedrock 1.26.60.5 stored and sent Damage 20 after a success response corrected 5 to 20.
        final BedrockItem reconciled = InventoryRequestTracker.reconcileResponseItem(current, slot(20, "Repaired"));
        assertEquals(1, reconciled.amount());
        assertEquals(29, reconciled.netId());
        assertEquals(20, reconciled.tag().getInt("Damage"));
        assertEquals("unrelated", reconciled.tag().getString("keep"));
        assertEquals("Repaired", reconciled.tag().getCompoundTag("display").getString("Name"));
        assertEquals(5, current.tag().getInt("Damage"));
        // Original helper controls: 7 and 0 are written, an equal value leaves the tag unchanged.
        assertEquals(7, InventoryRequestTracker.reconcileResponseItem(current, slot(7, null)).tag().getInt("Damage"));
        assertEquals(0, InventoryRequestTracker.reconcileResponseItem(current, slot(0, null)).tag().getInt("Damage"));
        assertEquals(5, InventoryRequestTracker.reconcileResponseItem(current, slot(5, null)).tag().getInt("Damage"));
    }

    @Test
    void durabilityCorrectionCreatesDamageOnlyWhenItDiffersFromAbsentNbt() {
        final BedrockItem current = new BedrockItem(276);
        current.setAmount(1);
        current.setNetId(17);
        assertEquals(7, InventoryRequestTracker.reconcileResponseItem(current, slot(7, null)).tag().getInt("Damage"));
        assertEquals(-1, InventoryRequestTracker.reconcileResponseItem(current, slot(-1, null)).tag().getInt("Damage"));
        assertNull(InventoryRequestTracker.reconcileResponseItem(current, slot(0, null)).tag());
    }

    private static ItemStackResponseSlotInfo slot(final int durability, final String name) {
        return new ItemStackResponseSlotInfo((byte) 1, (byte) 1, (byte) 1, 29, name, null, durability);
    }

    @Test
    void inventoryClicksWaitForOpenInOrderAndExpireWhenItNeverArrives() {
        final InventoryRequestTracker.PendingInventoryOpenClicks pending =
                new InventoryRequestTracker.PendingInventoryOpenClicks();
        final InventoryRequestTracker.InventoryOpenClick first =
                new InventoryRequestTracker.InventoryOpenClick(1, (short) 37, (byte) 0,
                        ContainerInput.PICKUP);
        final InventoryRequestTracker.InventoryOpenClick second =
                new InventoryRequestTracker.InventoryOpenClick(2, (short) 45, (byte) 0,
                        ContainerInput.PICKUP);

        assertTrue(pending.add(first, 100));
        assertTrue(pending.add(second, 101));
        assertFalse(pending.expire(104, 5));
        assertEquals(List.of(first, second), pending.drain());
        assertTrue(pending.isEmpty());

        assertTrue(pending.add(first, 200));
        assertTrue(pending.expire(205, 5));
        assertTrue(pending.isEmpty());
    }

    @Test
    void inventoryOpenQueueRejectsUnboundedOptimisticClicks() {
        final InventoryRequestTracker.PendingInventoryOpenClicks pending =
                new InventoryRequestTracker.PendingInventoryOpenClicks();
        final InventoryRequestTracker.InventoryOpenClick click =
                new InventoryRequestTracker.InventoryOpenClick(0, (short) 36, (byte) 0,
                        ContainerInput.PICKUP);

        for (int i = 0; i < 32; i++) {
            assertTrue(pending.add(click, i));
        }
        assertFalse(pending.add(click, 32));
        assertTrue(pending.isEmpty());
    }

    @Test
    void legacyOffhandAcceptsReassignedNetIdForSameStack() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        shield.setNetId(12);
        final InventoryRequestTracker.PendingLegacyOffhand pending =
                new InventoryRequestTracker.PendingLegacyOffhand(shield, false, 0);

        final BedrockItem accepted = shield.copy();
        assertTrue(pending.matches(accepted));

        accepted.setNetId(13);
        assertTrue(pending.matches(accepted));
        accepted.setNetId(12);
        accepted.setAmount(2);
        assertFalse(pending.matches(accepted));
        accepted.setAmount(1);
        accepted.setIdentifier(359);
        assertFalse(pending.matches(accepted));
    }

    @Test
    void legacyOffhandTakeWaitsForAuthoritativeEmptySlot() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        final InventoryRequestTracker.PendingLegacyOffhand pending =
                new InventoryRequestTracker.PendingLegacyOffhand(shield, true, 0);

        assertFalse(pending.matches(shield));
        assertTrue(pending.matches(BedrockItem.empty()));
    }

    @Test
    void legacyCursorPlacementWaitsForMatchingInventoryStack() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        final InventoryRequestTracker.PendingLegacyCursorPlacement pending =
                new InventoryRequestTracker.PendingLegacyCursorPlacement(shield, 9, 0);

        assertEquals(9, pending.inventorySlot());
        assertFalse(pending.matches(BedrockItem.empty()));
        final BedrockItem observed = shield.copy();
        observed.setNetId(5);
        assertTrue(pending.matches(observed));
        observed.setAmount(2);
        assertFalse(pending.matches(observed));
    }

}
