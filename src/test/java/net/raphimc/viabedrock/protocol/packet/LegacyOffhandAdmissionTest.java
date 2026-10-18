/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class LegacyOffhandAdmissionTest {

    @Test
    void refusesInvalidOrOversizedIncomingStacksBeforeTakingPendingOwnership() {
        final var fixture = new Fixture();
        for (final var item : new BedrockItem[]{fixture.item("minecraft:apple", 1), fixture.item("minecraft:shield", 2)}) {
            fixture.inventory.getHudContainer().setItem(0, item);
            try (var content = mockStatic(PacketFactory.class);
                 var transport = mockStatic(PacketWrapper.class)) {
                transport.when(() -> PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, fixture.user)).thenReturn(mock(PacketWrapper.class));
                assertTrue(fixture.click());
                assertFalse(fixture.requests.isWaitingForLegacyOffhand());
                content.verify(() -> PacketFactory.sendJavaContainerSetContent(fixture.user, fixture.inventory.getInventoryContainer()));
                transport.verifyNoInteractions();
            }
            assertSame(item, fixture.inventory.getHudContainer().getItem(0));
            assertTrue(fixture.inventory.getOffhandContainer().getItem(0).isEmpty());
            assertFalse(fixture.requests.isWaitingForLegacyOffhand());
            assertFalse(fixture.requests.hasPending());
        }
    }

    @Test
    void refusesSlotLockedRemovalWithoutMovingOrReservingTheSource() {
        final var fixture = new Fixture();
        final var item = fixture.item("minecraft:shield", 1);
        final var lock = new CompoundTag();
        lock.putByte("minecraft:item_lock", (byte) 1);
        item.setTag(lock);
        fixture.inventory.getOffhandContainer().setItems(new BedrockItem[]{item});
        try (var content = mockStatic(PacketFactory.class);
                 var transport = mockStatic(PacketWrapper.class)) {
            transport.when(() -> PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, fixture.user)).thenReturn(mock(PacketWrapper.class));
            assertTrue(fixture.click());
            assertFalse(fixture.requests.isWaitingForLegacyOffhand());
            content.verify(() -> PacketFactory.sendJavaContainerSetContent(fixture.user, fixture.inventory.getInventoryContainer()));
            transport.verifyNoInteractions();
        }
        assertSame(item, fixture.inventory.getOffhandContainer().getItem(0));
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
        assertFalse(fixture.requests.isWaitingForLegacyOffhand());
        assertFalse(fixture.requests.hasPending());
    }

    @Test
    void allowedTransfersWaitForServerContentsAndKeepLockPoliciesSeparate() {
        for (final boolean taking : new boolean[]{false, true}) {
            final var fixture = new Fixture();
            final var item = fixture.item("minecraft:arrow", 3);
            final var lock = new CompoundTag();
            lock.putByte("minecraft:item_lock", (byte) (taking ? 2 : 1));
            item.setTag(lock);
            if (taking) {
                fixture.inventory.getOffhandContainer().setItems(new BedrockItem[]{item});
            } else {
                fixture.inventory.getHudContainer().setItem(0, item);
            }
            final var packet = mock(PacketWrapper.class);
            try (var content = mockStatic(PacketFactory.class);
                 var transport = mockStatic(PacketWrapper.class)) {
                transport.when(() -> PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, fixture.user)).thenReturn(packet);
                assertTrue(fixture.click());
                content.verifyNoInteractions();
            }
            final var sent = ArgumentCaptor.forClass(BedrockInventoryTransaction.class);
            verify(packet).write(isNull(), sent.capture());
            assertEquals(2, sent.getValue().actions().size());
            assertEquals(item.amount(), sent.getValue().actions().get(0).fromItem().amount());
            assertTrue(fixture.requests.isWaitingForLegacyOffhand());
            assertFalse(fixture.requests.hasPending());
            assertSame(item, taking ? fixture.inventory.getOffhandContainer().getItem(0) : fixture.inventory.getHudContainer().getItem(0));
            assertTrue((taking ? fixture.inventory.getHudContainer().getItem(0) : fixture.inventory.getOffhandContainer().getItem(0)).isEmpty());
        }
    }

    private static final class Fixture {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final ItemRegistry registry = new ItemRegistry(new ItemEntry[0]);

        private Fixture() {
            final var items = mock(ItemRewriter.class);
            when(items.getItemRegistry()).thenReturn(this.registry);
            when(items.maxStackSize(any())).thenAnswer(call -> this.registry.stackingProperties(call.getArgument(0)).maximum());
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            when(this.user.get(InventoryRequestTracker.class)).thenReturn(this.requests);
            when(this.user.get(ItemRewriter.class)).thenReturn(items);
            when(this.user.get(GameSessionStorage.class)).thenReturn(mock(GameSessionStorage.class));
            when(this.user.get(InventoryTransactionRewriter.class)).thenReturn(mock(InventoryTransactionRewriter.class));
            this.requests.setPredictingClick(true);
        }

        private BedrockItem item(final String identifier, final int count) {
            return new BedrockItem(this.registry.definition(identifier).id(), (short) 0, (byte) count);
        }

        private boolean click() {
            return InventoryPackets.handleLegacyOffhandClick(this.user, this.inventory.getInventoryContainer(), (short) 45, (byte) 0, ContainerInput.PICKUP);
        }
    }

}
