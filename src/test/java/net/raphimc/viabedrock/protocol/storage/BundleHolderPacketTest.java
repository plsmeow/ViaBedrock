/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import com.viaversion.viaversion.api.type.OptionalType;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackDescriptorType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BundleHolderPacketTest {

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void deeplyNestedSlotPacketRefreshesRootButKeepsImmediateNativeAddress() throws Exception {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        f.screen.setItem(2, bundle(0));
        for (int id = 0; id < 15; id++) {
            f.register(id).setItem(0, bundle(id + 1));
        }
        final BundleContainer inner = f.register(15);
        final PacketWrapper packet = f.slot(inner, 3, item(306, 4, 41));
        assertFalse(packet.isCancelled());
        assertEquals(5, packet.get(Types.VAR_INT, 0));
        assertEquals((short) 2, packet.get(Types.SHORT, 0));
        assertEquals(864, packet.get(VersionedTypes.V26_3.item, 0).identifier());
        assertSame(f.screen, inner.javaHoldingContainer());
        assertEquals(1, inner.serverRevision());
        assertEquals(41, inner.getItem(3).netId());
        assertEquals(name(15), inner.requestSlotInfo(3, 41).container());
        assertEquals((byte) 3, inner.requestSlotInfo(3, 41).slot());
        assertEquals(41, inner.requestSlotInfo(3, 41).stackNetworkId());
    }

    @Test
    void orphanSlotUpdateRetainsAuthoritativeRevisionAndResolvesLaterAttachment() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer inner = f.register(1);
        final PacketWrapper packet = f.slot(inner, 0, item(306, 2, 40));
        assertTrue(packet.isCancelled());
        assertEquals(1, inner.serverRevision());
        assertEquals(40, inner.getItem(0).netId());
        assertNull(inner.javaHoldingContainer());
        assertEquals(-1, inner.javaSlot(0));
        final BundleContainer outer = f.register(0);
        outer.setItem(0, bundle(1));
        f.inventory.getInventoryContainer().setItem(2, bundle(0));
        assertSame(f.inventory.getInventoryContainer(), inner.javaHoldingContainer());
        assertEquals(38, inner.javaSlot(0));
        assertEquals(2, inner.getItem(0).amount());
        assertEquals(name(1), inner.getFullContainerName(0));
    }

    @Test
    void fullNestedUpdateIncludesExternalMenuAndPlayerSlots() throws Exception {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final BundleContainer outer = f.register(0);
        final BundleContainer inner = f.register(1);
        f.screen.setItem(2, bundle(0));
        outer.setItem(0, bundle(1));
        f.inventory.getInventoryContainer().setItem(9, item(523, 3, 20));
        f.inventory.getInventoryContainer().setItem(0, item(306, 5, 21));
        final PacketWrapper packet = f.content(inner, new BedrockItem[]{item(306, 2, 40)});
        assertFalse(packet.isCancelled());
        final var contents = packet.get(VersionedTypes.V26_3.itemArray, 0);
        assertEquals(5, packet.get(Types.VAR_INT, 0));
        assertEquals(45, contents.length);
        assertEquals(864, contents[2].identifier());
        assertEquals(523, contents[9].identifier());
        assertEquals(3, contents[9].amount());
        assertEquals(306, contents[36].identifier());
        assertEquals(5, contents[36].amount());
        assertEquals(1, inner.serverRevision());
    }

    @Test
    void orphanPrefixContentsKeepTailAndCancelOnlyJavaEmission() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer inner = f.register(1);
        inner.setItem(1, item(523, 3, 5));
        final PacketWrapper packet = f.content(inner, new BedrockItem[]{item(306, 2, 40)});
        assertTrue(packet.isCancelled());
        assertEquals(1, inner.serverRevision());
        assertEquals(40, inner.getItem(0).netId());
        assertEquals(5, inner.getItem(1).netId());
        final ByteBuf empty = Unpooled.buffer();
        try {
            final PacketWrapper refresh = new PacketWrapperImpl(ClientboundPackets26_3.CONTAINER_SET_CONTENT, empty, f.user);
            PacketFactory.writeJavaContainerSetContent(refresh, inner);
            assertTrue(refresh.isCancelled());
        } finally {
            empty.release();
        }
        final BundleContainer outer = f.register(0);
        outer.setItem(0, bundle(1));
        f.screen.setItem(2, bundle(0));
        f.inventory.setCurrentContainer(f.screen);
        assertEquals(2, inner.javaSlot(0));
        assertEquals(3, inner.getItem(1).amount());
    }

    @Test
    void cyclicAndMissingParentsDoNotHangOrAliasOtherDynamicIdentities() {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final BundleContainer target = f.register(3);
        final BundleContainer zero = f.register(0);
        final BundleContainer one = f.register(1);
        f.screen.setItem(0, bundle(0));
        zero.setItem(0, bundle(1));
        one.setItem(0, bundle(0));
        f.screen.setItem(1, bundle(2));
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            assertNull(target.javaHoldingContainer());
            assertEquals(-1, target.javaSlot(0));
        });
        one.setItem(1, bundle(3));
        assertSame(f.screen, target.javaHoldingContainer());
        assertEquals(0, target.javaSlot(0));
        one.setItem(1, BedrockItem.empty());
        f.screen.setItem(2, bundle(3));
        assertEquals(2, target.javaSlot(0));
        f.screen.setItem(2, BedrockItem.empty());
        f.registry.remove(name(1));
        assertNull(target.javaHoldingContainer());
    }

    @Test
    void newerUnheldServerUpdateSurvivesRejectedPrediction() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer inner = f.register(1);
        inner.setItem(0, item(306, 4, 4));
        final InventoryRequestStorage before = f.request(inner);
        before.capturePrediction(f.inventory);
        assertTrue(f.slot(inner, 0, item(306, 2, 40)).isCancelled());
        f.requests.restoreRejectedRequest(before);
        assertEquals(2, inner.getItem(0).amount());
        assertEquals(40, inner.getItem(0).netId());
        assertEquals(1, inner.serverRevision());
        final InventoryRequestStorage unchanged = f.request(inner);
        inner.setItem(0, item(306, 1, 40));
        unchanged.capturePrediction(f.inventory);
        assertTrue(f.requests.restoreRejectedRequest(unchanged).contains(inner));
        assertEquals(2, inner.getItem(0).amount());
        assertEquals(40, inner.getItem(0).netId());
    }

    @Test
    void nestedCursorSlotUpdateUsesCursorPacketInsteadOfCraftingSlotZero() throws Exception {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final BundleContainer outer = f.register(0);
        final BundleContainer inner = f.register(1);
        outer.setItem(0, bundle(1));
        f.inventory.getHudContainer().setItem(0, bundle(0));
        final PacketWrapper packet = f.slot(inner, 1, item(306, 2, 40));
        assertFalse(packet.isCancelled());
        assertSame(ClientboundPackets26_3.SET_CURSOR_ITEM, packet.getPacketType());
        assertEquals(864, packet.get(VersionedTypes.V26_3.item, 0).identifier());
        assertSame(f.inventory.getHudContainer(), inner.javaHoldingContainer());
        assertEquals(name(1), inner.requestSlotInfo(1, 40).container());
    }

    @Test
    void nestedCursorFullUpdateRefreshesCurrentMenuCursor() throws Exception {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final BundleContainer outer = f.register(0);
        final BundleContainer inner = f.register(1);
        outer.setItem(0, bundle(1));
        f.inventory.getHudContainer().setItem(0, bundle(0));
        final PacketWrapper packet = f.content(inner, new BedrockItem[]{item(306, 2, 40)});
        assertFalse(packet.isCancelled());
        assertSame(ClientboundPackets26_3.SET_CURSOR_ITEM, packet.getPacketType());
        assertEquals(864, packet.get(VersionedTypes.V26_3.item, 0).identifier());
        assertEquals(1, inner.serverRevision());
        assertEquals(40, inner.getItem(0).netId());
        assertEquals(name(1), inner.getFullContainerName(0));
        assertFalse(packet.is(Types.VAR_INT, 0));
        assertFalse(packet.is(VersionedTypes.V26_3.itemArray, 0));
    }

    @Test
    void nonCursorHudRefreshPreservesInventoryContentSemantics() {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final BundleContainer inner = f.register(1);
        f.inventory.getHudContainer().setItem(28, bundle(1));
        final PacketWrapper packet = new PacketWrapperImpl(ClientboundPackets26_3.CONTAINER_SET_CONTENT, null, f.user);
        PacketFactory.writeJavaContainerSetContent(packet, inner);
        assertFalse(packet.isCancelled());
        assertSame(ClientboundPackets26_3.CONTAINER_SET_CONTENT, packet.getPacketType());
        assertEquals(0, packet.get(Types.VAR_INT, 0));
        assertEquals(864, packet.get(VersionedTypes.V26_3.itemArray, 0)[1].identifier());
        assertEquals(0, packet.get(VersionedTypes.V26_3.item, 0).amount());
    }

    @Test
    void authoritativeHudSnapshotRefreshesExternalCursorAndPreservesCraftingSlots() throws Exception {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        final List<PacketWrapper> sent = new ArrayList<>();
        try (var transport = mockStatic(PacketWrapper.class)) {
            transport.when(() -> PacketWrapper.create(any(PacketType.class), eq(f.user))).thenAnswer(call -> {
                final PacketWrapper packet = spy(new PacketWrapperImpl(call.getArgument(0), null, f.user));
                doNothing().when(packet).send(BedrockProtocol.class);
                sent.add(packet);
                return packet;
            });
            final BedrockItem[] contents = BedrockItem.emptyArray(57);
            contents[0] = bundle(0);
            contents[28] = item(306, 3, 40);
            final PacketWrapper snapshot = f.content(f.inventory.getHudContainer(), contents);
            assertEquals(1, sent.size());
            assertSame(ClientboundPackets26_3.SET_CURSOR_ITEM, sent.getFirst().getPacketType());
            assertEquals(864, sent.getFirst().get(VersionedTypes.V26_3.item, 0).identifier());
            assertSame(ClientboundPackets26_3.CONTAINER_SET_CONTENT, snapshot.getPacketType());
            assertEquals(0, snapshot.get(Types.VAR_INT, 0));
            assertEquals(306, snapshot.get(VersionedTypes.V26_3.itemArray, 0)[1].identifier());
            assertEquals(3, snapshot.get(VersionedTypes.V26_3.itemArray, 0)[1].amount());
            assertEquals(1, f.inventory.getHudContainer().serverRevision());
            f.content(f.inventory.getHudContainer(), BedrockItem.emptyArray(57));
            assertEquals(2, sent.size());
            assertEquals(0, sent.getLast().get(VersionedTypes.V26_3.item, 0).amount());
            f.inventory.setCurrentContainerClosed(false);
            f.content(f.inventory.getHudContainer(), BedrockItem.emptyArray(57));
            assertEquals(2, sent.size());
        }
    }

    @Test
    void explicitHudRefreshAlsoSendsCurrentExternalCursor() {
        final Fixture f = new Fixture();
        f.inventory.setCurrentContainer(f.screen);
        f.inventory.getHudContainer().setItem(0, bundle(0));
        final List<PacketWrapper> sent = new ArrayList<>();
        try (var transport = mockStatic(PacketWrapper.class)) {
            transport.when(() -> PacketWrapper.create(any(PacketType.class), eq(f.user))).thenAnswer(call -> {
                final PacketWrapper packet = spy(new PacketWrapperImpl(call.getArgument(0), null, f.user));
                doNothing().when(packet).send(BedrockProtocol.class);
                sent.add(packet);
                return packet;
            });
            PacketFactory.sendJavaContainerSetContent(f.user, f.inventory.getHudContainer());
            assertEquals(2, sent.size());
            assertSame(ClientboundPackets26_3.CONTAINER_SET_CONTENT, sent.getFirst().getPacketType());
            assertEquals(0, sent.getFirst().get(Types.VAR_INT, 0));
            assertSame(ClientboundPackets26_3.SET_CURSOR_ITEM, sent.getLast().getPacketType());
            assertEquals(864, sent.getLast().get(VersionedTypes.V26_3.item, 0).identifier());
        }
    }

    @Test
    void movingRootBetweenMenuInventoryAndCursorKeepsDynamicContentsAndAddress() {
        final Fixture f = new Fixture();
        final BundleContainer outer = f.register(0);
        final BundleContainer inner = f.register(1);
        outer.setItem(0, bundle(1));
        inner.setItem(3, item(306, 2, 40));
        f.inventory.setCurrentContainer(f.screen);
        f.screen.setItem(2, bundle(0));
        assertEquals(2, inner.javaSlot(3));
        f.screen.setItem(2, BedrockItem.empty());
        f.inventory.getInventoryContainer().setItem(4, bundle(0));
        assertEquals(40, inner.javaSlot(3));
        f.inventory.getInventoryContainer().setItem(4, BedrockItem.empty());
        f.inventory.getHudContainer().setItem(0, bundle(0));
        assertEquals(0, inner.javaSlot(3));
        assertEquals(name(1), inner.requestSlotInfo(3, 40).container());
        assertEquals((byte) 3, inner.requestSlotInfo(3, 40).slot());
        assertEquals(40, inner.getItem(3).netId());
    }

    private static FullContainerName name(final int id) {
        return new FullContainerName(ContainerEnumName.DynamicContainer, id);
    }

    private static BedrockItem item(final int identifier, final int amount, final int networkId) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(amount);
        item.setNetId(networkId);
        return item;
    }

    private static BedrockItem bundle(final int id) {
        final BedrockItem item = item(864, 1, 100 + id);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("bundle_id", id);
        item.setTag(tag);
        return item;
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> stores = new HashMap<>();
        private final Map<FullContainerName, BundleContainer> registry = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? this.stores.get(args[0]) : null);
        private final InventoryTracker inventory = new InventoryTracker(this.user) {
            @Override
            public BundleContainer getDynamicContainer(final FullContainerName name) {
                return Fixture.this.registry.get(name);
            }

            @Override
            public Container getContainerClientbound(final byte id, final FullContainerName name, final BedrockItem storageItem) {
                return id == (byte) ContainerID.CONTAINER_ID_REGISTRY.getValue() ? Fixture.this.registry.get(name)
                        : super.getContainerClientbound(id, name, storageItem);
            }

            @Override
            public Container getContainerFromName(final FullContainerName name, final int slot) {
                return name.name() == ContainerEnumName.DynamicContainer ? Fixture.this.registry.get(name)
                        : super.getContainerFromName(name, slot);
            }
        };
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final Container screen = new Container(this.user, (byte) 5, ContainerType.CONTAINER, null, null, 9) { };
        private final NetworkItemStackDescriptorType itemType = new NetworkItemStackDescriptorType(0, true, NetworkItemStackFixtures.CONTEXT);
        private final ArrayType<BedrockItem> itemArray = new ArrayType<>(this.itemType, BedrockTypes.UNSIGNED_VAR_INT);
        private final OptionalType<BedrockItem> optionalItem = new OptionalType<>(this.itemType);
        private final TestProtocol protocol = new TestProtocol();

        private Fixture() {
            this.stores.put(InventoryTracker.class, this.inventory);
            this.stores.put(InventoryRequestTracker.class, this.requests);
            final ItemRewriter rewriter = mock(ItemRewriter.class);
            when(rewriter.isBundle(any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 864);
            when(rewriter.javaItem(any(BedrockItem.class))).thenAnswer(call -> {
                final BedrockItem item = call.getArgument(0);
                return item.isEmpty() ? StructuredItem.empty() : new StructuredItem(item.identifier(), item.amount(), new StructuredDataContainer());
            });
            when(rewriter.javaItems(any(BedrockItem[].class))).thenAnswer(call -> Arrays.stream((BedrockItem[]) call.getArgument(0))
                    .map(rewriter::javaItem).toArray(Item[]::new));
            when(rewriter.newItemType()).thenReturn(this.itemType);
            when(rewriter.newItemArrayType()).thenReturn(this.itemArray);
            when(rewriter.optionalNewItemType()).thenReturn(this.optionalItem);
            this.stores.put(ItemRewriter.class, rewriter);
            this.requests.setPredictingClick(true);
        }

        private BundleContainer register(final int id) {
            return this.registry.computeIfAbsent(name(id), key -> new BundleContainer(this.user, key));
        }

        private InventoryRequestStorage request(final BundleContainer container) {
            return new InventoryRequestStorage(new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                    0, this.inventory.getHudContainer().copy(), List.of(container.copy()));
        }

        private PacketWrapper slot(final BundleContainer container, final int slot, final BedrockItem item) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.write(input, ContainerID.CONTAINER_ID_REGISTRY.getValue());
                BedrockTypes.UNSIGNED_VAR_INT.write(input, slot);
                BedrockTypes.OPTIONAL_FULL_CONTAINER_NAME.write(input, container.getFullContainerName(0));
                this.optionalItem.write(input, bundle(container.getFullContainerName(0).dynamicId()));
                this.itemType.write(input, item);
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.INVENTORY_SLOT, input, this.user);
                this.protocol.clientbound(packet);
                assertFalse(input.isReadable());
                return packet;
            } finally {
                input.release();
            }
        }

        private PacketWrapper content(final Container container, final BedrockItem[] items) throws Exception {
            final ByteBuf input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.write(input, Byte.toUnsignedInt(container.containerId()));
                this.itemArray.write(input, items);
                BedrockTypes.FULL_CONTAINER_NAME.write(input, container.getFullContainerName(0));
                this.itemType.write(input, container instanceof BundleContainer
                        ? bundle(container.getFullContainerName(0).dynamicId()) : BedrockItem.empty());
                final PacketWrapper packet = new PacketWrapperImpl(ClientboundBedrockPackets.INVENTORY_CONTENT, input, this.user);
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
