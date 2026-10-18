/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.OptionalType;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackDescriptorType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** CubeCraft Skyblock sends workbench grid slots as player UI slots 32 to 40 named with the zero enum value. */
class WorkbenchGridSlotPacketTest {

    private static final int OAK_LOG = 17;
    private static final int WOODEN_AXE = 271;
    private static final int STRIPPED_OAK_LOG = 265;
    private static final int PLANKS = 5;

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void openWorkbenchGridSlotsUpdateTheTableWithoutClearingThePlayerHotbar() throws Exception {
        try (Fixture f = new Fixture()) {
            f.fillHotbar();
            final CraftingTableContainer table = new CraftingTableContainer(f.user, (byte) 124, null, null);
            f.inventory.setCurrentContainer(table);
            table.setItem(36, item(PLANKS, 4, 60));
            f.sent.clear();

            final PacketWrapper clear = f.playerUiSlot(36, BedrockItem.empty());
            final PacketWrapper place = f.playerUiSlot(40, item(PLANKS, 2, 61));

            assertTrue(clear.isCancelled());
            assertTrue(place.isCancelled());
            assertTrue(table.getItem(36).isEmpty());
            assertEquals(61, table.getItem(40).netId());
            assertEquals(2, f.sent.size());
            for (final PacketWrapper packet : f.sent) {
                assertSame(ClientboundPackets26_3.CONTAINER_SET_CONTENT, packet.getPacketType());
                assertEquals(124, packet.get(Types.VAR_INT, 0));
            }
            final Item[] java = f.sent.getLast().get(VersionedTypes.V26_3.itemArray, 0);
            assertEquals(46, java.length);
            assertEquals(0, java[5].amount());
            assertEquals(PLANKS, java[9].identifier());
            assertEquals(2, java[9].amount());
            assertHotbar(java, 37);
            assertHotbar(f.inventory.getInventoryContainer().getJavaItems(), 36);
        }
    }

    @Test
    void closedWorkbenchGridClearDoesNotWriteThePlayerMenu() throws Exception {
        try (Fixture f = new Fixture()) {
            f.fillHotbar();
            f.inventory.getHudContainer().setItem(32, item(PLANKS, 1, 62));
            f.sent.clear();
            for (int slot = 32; slot <= 40; slot++) {
                assertTrue(f.playerUiSlot(slot, BedrockItem.empty()).isCancelled());
            }
            assertTrue(f.sent.isEmpty());
            assertTrue(f.inventory.getHudContainer().getItem(32).isEmpty());
            assertHotbar(f.inventory.getInventoryContainer().getJavaItems(), 36);
        }
    }

    private static void assertHotbar(final Item[] items, final int firstSlot) {
        assertEquals(OAK_LOG, items[firstSlot].identifier());
        assertEquals(2, items[firstSlot].amount());
        assertEquals(WOODEN_AXE, items[firstSlot + 3].identifier());
        assertEquals(STRIPPED_OAK_LOG, items[firstSlot + 4].identifier());
    }

    private static BedrockItem item(final int identifier, final int amount, final int networkId) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(amount);
        item.setNetId(networkId);
        return item;
    }

    private static final class Fixture implements AutoCloseable {
        private final Map<Class<?>, Object> stores = new HashMap<>();
        private final List<PacketWrapper> sent = new ArrayList<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? this.stores.get(args[0]) : null);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final NetworkItemStackDescriptorType itemType = new NetworkItemStackDescriptorType(0, true, NetworkItemStackFixtures.CONTEXT);
        private final OptionalType<BedrockItem> optionalItem = new OptionalType<>(this.itemType);
        private final TestProtocol protocol = new TestProtocol();
        private final MockedStatic<PacketWrapper> transport = mockStatic(PacketWrapper.class);

        private Fixture() {
            this.transport.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(call -> {
                final PacketWrapper packet = spy(new PacketWrapperImpl(call.getArgument(0), null, this.user));
                doNothing().when(packet).send(BedrockProtocol.class);
                this.sent.add(packet);
                return packet;
            });
            this.stores.put(InventoryTracker.class, this.inventory);
            this.stores.put(InventoryRequestTracker.class, new InventoryRequestTracker(this.user));
            this.stores.put(CraftingDataTracker.class, mock(CraftingDataTracker.class));
            final ItemRewriter rewriter = mock(ItemRewriter.class);
            when(rewriter.javaItem(any(BedrockItem.class))).thenAnswer(call -> {
                final BedrockItem item = call.getArgument(0);
                return item.isEmpty() ? StructuredItem.empty() : new StructuredItem(item.identifier(), item.amount(), new StructuredDataContainer());
            });
            when(rewriter.javaItems(any(BedrockItem[].class))).thenAnswer(call -> Arrays.stream((BedrockItem[]) call.getArgument(0))
                    .map(rewriter::javaItem).toArray(Item[]::new));
            when(rewriter.newItemType()).thenReturn(this.itemType);
            when(rewriter.optionalNewItemType()).thenReturn(this.optionalItem);
            this.stores.put(ItemRewriter.class, rewriter);
        }

        @Override
        public void close() {
            this.transport.close();
        }

        /** The reproduction opened the table with an empty selected hand and stacks in hotbar slots 0, 3 and 4. */
        private void fillHotbar() {
            this.inventory.getInventoryContainer().setSelectedHotbarSlot(1);
            this.inventory.getInventoryContainer().setItem(0, item(OAK_LOG, 2, 10));
            this.inventory.getInventoryContainer().setItem(3, item(WOODEN_AXE, 1, 13));
            this.inventory.getInventoryContainer().setItem(4, item(STRIPPED_OAK_LOG, 1, 14));
        }

        /** Mirrors the captured wire form: container 124, a present zero name without dynamic id, no storage item. */
        private PacketWrapper playerUiSlot(final int slot, final BedrockItem item) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.write(input, 124);
                BedrockTypes.UNSIGNED_VAR_INT.write(input, slot);
                BedrockTypes.OPTIONAL_FULL_CONTAINER_NAME.write(input, FullContainerName.EMPTY);
                this.optionalItem.write(input, null);
                this.itemType.write(input, item);
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.INVENTORY_SLOT, input, this.user);
                this.protocol.clientbound(packet);
                assertFalse(input.isReadable());
                return packet;
            } finally {
                input.release();
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            InventoryPackets.register(this);
        }

        private void clientbound(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            assertNotNull(mapping);
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
