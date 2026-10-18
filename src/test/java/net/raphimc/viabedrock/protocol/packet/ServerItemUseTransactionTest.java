/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ComplexInventoryTransaction_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.HandSlot;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemReleaseActionType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryActionData;
import net.raphimc.viabedrock.protocol.model.inventory.InventorySource;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackDescriptorType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServerItemUseTransactionTest {

    @Test
    void stopsNegotiatedUseAfterApplyingAuthorityWithoutRepeatingConsumption() throws Exception {
        for (boolean negotiated : new boolean[]{false, true}) {
            for (boolean legacy : new boolean[]{false, true}) {
                for (ItemReleaseActionType action : ItemReleaseActionType.values()) {
                    final Map<Class<?>, Object> stores = new HashMap<>();
                    final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                            new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? stores.get(args[0]) : null);
                    stores.put(InventoryRequestTracker.class, new InventoryRequestTracker(user) {
                        @Override
                        public boolean isPredictingClick() {
                            return true;
                        }
                    });
                    final var inventory = new InventoryTracker(user);
                    stores.put(InventoryTracker.class, inventory);
                    final var channels = new ChannelStorage();
                    if (negotiated) {
                        channels.addChannels(List.of("viabedrock:item_use_stop"));
                    }
                    stores.put(ChannelStorage.class, channels);
                    final var items = mock(ItemRewriter.class);
                    when(items.newItemType()).thenReturn(new NetworkItemStackDescriptorType(0, false, NetworkItemStackFixtures.CONTEXT));
                    stores.put(ItemRewriter.class, items);
                    final var transactions = new InventoryTransactionRewriter(user);
                    stores.put(InventoryTransactionRewriter.class, transactions);
                    final var before = new BedrockItem(261, (short) 0, (byte) 8);
                    final var after = new BedrockItem(261, (short) 0, (byte) 7);
                    inventory.getInventoryContainer().setItem(0, before);
                    final var update = new InventoryActionData(new InventorySource(InventorySourceType.Container_Inventory, 0,
                            InventorySourceFlags.No_Flag), 0, before, after);
                    final var transaction = new BedrockInventoryTransaction(legacy ? -2 : 0, List.of(), List.of(update),
                            ComplexInventoryTransaction_Type.ItemReleaseTransaction,
                            new InventoryTransactionData.ReleaseItemTransactionData(action, 0, before, new Position3f(0, 0, 0), HandSlot.Mainhand));
                    final var input = Unpooled.buffer();
                    final PacketWrapper stop = mock(PacketWrapper.class);
                    try (var packets = mockStatic(PacketWrapper.class);
                         var contents = mockStatic(PacketFactory.class)) {
                        packets.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(stop);
                        doAnswer(invocation -> {
                            assertEquals(7, inventory.getInventoryContainer().getSelectedHotbarItem().amount());
                            return null;
                        }).when(stop).send(BedrockProtocol.class);
                        transactions.getInventoryTransactionType().write(input, transaction);
                        final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.INVENTORY_TRANSACTION, input, user);
                        new TestProtocol().translate(packet);
                        assertTrue(packet.isCancelled());
                        assertFalse(input.isReadable());
                        assertEquals(legacy ? 8 : 7, inventory.getInventoryContainer().getSelectedHotbarItem().amount());
                        if (negotiated && !legacy && action == ItemReleaseActionType.Use) {
                            verify(stop).write(Types.STRING, "viabedrock:item_use_stop");
                            verify(stop).send(BedrockProtocol.class);
                            verifyNoMoreInteractions(stop);
                        } else {
                            verifyNoInteractions(stop);
                        }
                    } finally {
                        input.release();
                    }
                }
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            InteractionPackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
