/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class InventoryResponseRemapTest {

    @Test
    void acceptsSlotlessAcknowledgementsWithoutAnItemPrediction() {
        final Fixture fixture = fixture();
        final InventoryRequestStorage request = request(fixture, fixture.inventory.getInventoryContainer());
        assertTrue(fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CombinedHotbarAndInventoryContainer), request).isEmpty());
        assertTrue(fixture.requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, -3, List.of()), request).isEmpty());
    }

    @Test
    void insertsTheRequestedPrototypeAndRetiresItsRedirectedPrediction() {
        for (final boolean duplicateNetworkId : new boolean[]{false, true}) {
            final Fixture fixture = fixture();
            final Container inventory = fixture.inventory.getInventoryContainer();
            inventory.setItem(2, item(399, duplicateNetworkId ? 3 : 8, 11));
            final InventoryRequestStorage request = request(fixture, inventory);
            inventory.setItem(1, item(388, 1, 5));
            request.capturePrediction(fixture.inventory);
            fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CombinedHotbarAndInventoryContainer,
                    slot(1, 2, 3)), request);

            assertEquals(388, inventory.getItem(2).identifier());
            assertEquals(3, inventory.getItem(2).netId());
            assertEquals(5, inventory.getItem(2).tag().getInt("Damage"));
            assertTrue(inventory.getItem(1).isEmpty());
        }
    }

    @Test
    void keepsNewerAuthoritativeMetadataAtTheActualDestination() {
        final Fixture fixture = fixture();
        final Container inventory = fixture.inventory.getInventoryContainer();
        final InventoryRequestStorage request = request(fixture, inventory);
        inventory.setItem(1, item(388, 1, 5));
        request.capturePrediction(fixture.inventory);
        inventory.setItem(2, item(700, 3, 7));
        inventory.markServerUpdate();
        fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CombinedHotbarAndInventoryContainer,
                slot(1, 2, 3)), request);
        assertEquals(700, inventory.getItem(2).identifier());
        assertEquals(7, inventory.getItem(2).tag().getInt("Damage"));
    }

    @Test
    void resolvesBothPrototypesFromTheSnapshotWhenResponsesExchangeSlots() {
        final Fixture fixture = fixture();
        final Container inventory = fixture.inventory.getInventoryContainer();
        inventory.setItem(1, item(388, 1, 5));
        inventory.setItem(2, item(399, 2, 11));
        final InventoryRequestStorage request = request(fixture, inventory);
        request.capturePrediction(fixture.inventory);
        fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CombinedHotbarAndInventoryContainer,
                slot(1, 2, 3), slot(2, 1, 4)), request);
        assertEquals(388, inventory.getItem(2).identifier());
        assertEquals(399, inventory.getItem(1).identifier());
    }

    @Test
    void rejectsRemappedResponsesFromAnEarlierOpeningOfTheSameWindowId() {
        final Fixture fixture = fixture();
        final ChestContainer previous = new ChestContainer(fixture.user, (byte) 6, null, null, 27);
        fixture.inventory.setCurrentContainer(previous);
        previous.setItem(1, item(388, 1, 5));
        final InventoryRequestStorage request = request(fixture, previous);
        request.capturePrediction(fixture.inventory);
        final ChestContainer current = new ChestContainer(fixture.user, (byte) 6, null, null, 27);
        current.setItem(2, item(399, 3, 11));
        fixture.inventory.setCurrentContainerClosed(false);
        fixture.inventory.setCurrentContainer(current);
        fixture.requests.applySuccessfulResponse(response(ContainerEnumName.LevelEntityContainer, slot(1, 2, 3)), request);
        assertEquals(399, current.getItem(2).identifier());
        assertEquals(11, current.getItem(2).tag().getInt("Damage"));
        assertTrue(current.getItem(1).isEmpty());
    }

    @Test
    void remapsWorkbenchOpenedWithThePlayerUiIdFromItsOwnPrediction() {
        final Fixture fixture = fixture();
        final CraftingTableContainer table = new CraftingTableContainer(fixture.user, (byte) 124, null, null);
        fixture.inventory.setCurrentContainer(table);
        final InventoryRequestStorage request = request(fixture, table);
        table.setItem(33, item(5, 1, 6));
        request.capturePrediction(fixture.inventory);
        fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CraftingInputContainer, slot(33, 34, 8)), request);
        assertEquals(5, table.getItem(34).identifier());
        assertEquals(8, table.getItem(34).netId());
    }

    @Test
    void clearsThePredictedWorkbenchSlotWhenTheServerPlacesTheStackElsewhere() {
        final Fixture fixture = fixture();
        final CraftingTableContainer table = new CraftingTableContainer(fixture.user, (byte) 7, null, null);
        fixture.inventory.setCurrentContainer(table);
        final InventoryRequestStorage request = request(fixture, table);
        table.setItem(33, item(5, 1, 6));
        request.capturePrediction(fixture.inventory);
        fixture.requests.applySuccessfulResponse(response(ContainerEnumName.CraftingInputContainer, slot(33, 34, 8)), request);
        assertEquals(5, table.getItem(34).identifier());
        assertTrue(table.getItem(33).isEmpty());
    }

    private static BedrockItem item(final int identifier, final int networkId, final int damage) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(1);
        item.setNetId(networkId);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("Damage", damage);
        item.setTag(tag);
        return item;
    }

    private static InventoryRequestStorage request(final Fixture fixture, final Container target) {
        return new InventoryRequestStorage(new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                0, fixture.inventory.getHudContainer().copy(), List.of(target.copy()));
    }

    private static ItemStackResponseSlotInfo slot(final int requested, final int actual, final int networkId) {
        return new ItemStackResponseSlotInfo((byte) requested, (byte) actual, (byte) 1, networkId, "", null, 5);
    }

    private static ItemStackResponseInfo response(final ContainerEnumName name, final ItemStackResponseSlotInfo... slots) {
        return new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                List.of(new ItemStackResponseContainerInfo(new FullContainerName(name, null), List.of(slots))));
    }

    private static Fixture fixture() {
        final Map<Class<?>, Object> stores = new HashMap<>();
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? stores.get(args[0]) : null);
        final InventoryTracker inventory = new InventoryTracker(user);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user);
        stores.put(InventoryTracker.class, inventory);
        stores.put(InventoryRequestTracker.class, requests);
        requests.setPredictingClick(true);
        return new Fixture(user, inventory, requests);
    }

    private record Fixture(UserConnection user, InventoryTracker inventory, InventoryRequestTracker requests) { }

}
