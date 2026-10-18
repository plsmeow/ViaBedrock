/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BundleSelectionPacketTest {

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void registeredPacketReadsBothVarIntsBeforeNativeInventoryOpens() throws Exception {
        final Fixture fixture = new Fixture();
        assertNull(fixture.inventory.getCurrentContainer());
        fixture.selection(36, 1);
        assertEquals(5, fixture.bundle.selectedItem(true).netId());
        // A multi-byte index outside the bundle resets selection, like Java's mutable contents.
        fixture.selection(36, 128);
        assertEquals(4, fixture.bundle.selectedItem(true).netId());
        fixture.selection(36, 1);
        fixture.selection(36, -1);
        assertEquals(4, fixture.bundle.selectedItem(true).netId());
        assertFalse(fixture.requests.hasPending());
    }

    @Test
    void registeredSelectionQueuesBeforeRegisteredClickAndExtractsTheSelectedStack() throws Exception {
        final Fixture fixture = new Fixture();
        final Container screen = fixture.inventory.getInventoryContainer();
        fixture.inventory.setCurrentContainer(screen);
        final int pendingId = -101;
        fixture.requests.addRequest(new InventoryRequestStorage(
                new ItemStackRequestInfo(pendingId, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                0, fixture.inventory.getHudContainer().copy(), List.of(fixture.bundle.copy())));
        fixture.selection(36, 1);
        fixture.click(36);
        assertEquals(4, fixture.bundle.selectedItem(true).netId());
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());

        final ItemStackRequestInfo[] sent = new ItemStackRequestInfo[1];
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()))
                    .thenAnswer(call -> {
                        sent[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                        fixture.requests.getRequest(sent[0].requestId()).capturePrediction(fixture.inventory);
                        return null;
                    });
            fixture.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, pendingId, List.of()));
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any()));
        }
        assertNotNull(sent[0]);
        assertEquals(List.of(new ItemStackRequestAction.TakeAction(3, fixture.bundle.requestSlotInfo(0, 5),
                        fixture.inventory.getHudContainer().requestSlotInfo(0, 0)),
                new ItemStackRequestAction.PlaceAction(4, fixture.bundle.requestSlotInfo(1, 4),
                        fixture.bundle.requestSlotInfo(0, 0))), sent[0].actions());
        assertEquals(5, fixture.inventory.getHudContainer().getItem(0).netId());
        assertEquals(4, fixture.bundle.getItem(0).netId());
        assertTrue(fixture.bundle.getItem(1).isEmpty());
        assertTrue(fixture.requests.hasPending());
        assertEquals(5, fixture.requests.getRequest(sent[0].requestId())
                .predictedItem(fixture.inventory.getHudContainer(), 0).netId());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 128, 32768, 65572, -65500, Integer.MAX_VALUE})
    void invalidSlotCannotNarrowToTheBundleSlotOrChangeSelection(final int slot) throws Exception {
        final Fixture fixture = new Fixture();
        fixture.selection(36, 1);
        fixture.selection(slot, 0);
        assertEquals(5, fixture.bundle.selectedItem(true).netId());
        assertEquals(5, fixture.bundle.getItem(0).netId());
        assertEquals(4, fixture.bundle.getItem(1).netId());
        assertFalse(fixture.requests.hasPending());
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void pendingCloseCancelsSelectionWithoutChangingItsContentsOrHolder() throws Exception {
        final Fixture fixture = new Fixture();
        final Container screen = fixture.inventory.getInventoryContainer();
        fixture.inventory.setCurrentContainer(screen);
        fixture.selection(36, 1);
        fixture.inventory.markPendingClose(screen);
        fixture.selection(36, 0);
        assertSame(screen, fixture.inventory.getPendingCloseContainer());
        assertEquals(5, fixture.bundle.selectedItem(true).netId());
        assertEquals(5, fixture.bundle.getItem(0).netId());
        assertEquals(4, fixture.bundle.getItem(1).netId());
        assertEquals(100, screen.getItem(0).netId());
        assertFalse(fixture.requests.hasPending());
    }

    private static BedrockItem item(final int identifier, final int amount, final int networkId) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(amount);
        item.setNetId(networkId);
        return item;
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> stores = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? this.stores.get(args[0]) : null);
        private final FullContainerName name = new FullContainerName(ContainerEnumName.DynamicContainer, 0);
        private final BundleContainer bundle = new BundleContainer(this.user, this.name);
        private final InventoryTracker inventory = new InventoryTracker(this.user) {
            @Override
            public BundleContainer getDynamicContainer(final FullContainerName name) {
                return Fixture.this.name.equals(name) ? Fixture.this.bundle : null;
            }

            @Override
            public Container getContainerFromName(final FullContainerName name, final int slot) {
                return Fixture.this.name.equals(name) ? Fixture.this.bundle : super.getContainerFromName(name, slot);
            }
        };
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final TestProtocol protocol = new TestProtocol();

        private Fixture() {
            this.stores.put(InventoryTracker.class, this.inventory);
            this.stores.put(InventoryRequestTracker.class, this.requests);
            final ItemRewriter rewriter = mock(ItemRewriter.class);
            when(rewriter.isBundle(any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 864);
            this.stores.put(ItemRewriter.class, rewriter);
            this.requests.setPredictingClick(true);
            final BedrockItem holder = item(864, 1, 100);
            final CompoundTag tag = new CompoundTag();
            tag.putInt("bundle_id", 0);
            holder.setTag(tag);
            this.inventory.getInventoryContainer().setItem(0, holder);
            this.bundle.setItem(0, item(523, 3, 5));
            this.bundle.setItem(1, item(306, 4, 4));
            this.requests.setPredictingClick(false);
        }

        private void selection(final int slot, final int selectedItem) throws Exception {
            final var input = Unpooled.buffer();
            try {
                Types.VAR_INT.write(input, slot);
                Types.VAR_INT.write(input, selectedItem);
                final PacketWrapper packet = new PacketWrapperImpl(ServerboundPackets26_3.BUNDLE_ITEM_SELECTED, input, this.user);
                this.protocol.serverbound(packet);
                assertTrue(packet.isCancelled());
                assertFalse(input.isReadable());
            } finally {
                input.release();
            }
        }

        private void click(final int slot) throws Exception {
            final var input = Unpooled.buffer();
            try {
                Types.VAR_INT.write(input, 0);
                Types.VAR_INT.write(input, 17);
                input.writeShort(slot);
                input.writeByte(1);
                Types.VAR_INT.write(input, ContainerInput.PICKUP.ordinal());
                final PacketWrapper packet = new PacketWrapperImpl(ServerboundPackets26_3.CONTAINER_CLICK, input, this.user);
                this.protocol.serverbound(packet);
                assertTrue(packet.isCancelled());
                assertFalse(input.isReadable());
            } finally {
                input.release();
            }
        }
    }

    private static final class TestProtocol extends BedrockProtocol {
        private TestProtocol() {
            InventoryPackets.register(this);
        }

        private void serverbound(final PacketWrapper packet) throws Exception {
            final var mapping = this.serverboundMappings.mappedPacket(State.PLAY, packet.getId());
            assertNotNull(mapping);
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
