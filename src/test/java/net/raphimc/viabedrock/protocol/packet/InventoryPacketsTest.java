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
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.exception.InformativeException;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.ArmorContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.container.player.OffhandContainer;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryActionData;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackContext;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.BaseGameVersion;
import net.raphimc.viabedrock.protocol.model.ItemDescriptionContext;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class InventoryPacketsTest {

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void rapidCreativePacketsDuringNativeCloseRetainTheirSlotsAndQuantities() {
        final CloseFixture fixture = new CloseFixture();
        final InventoryContainer inventory = fixture.inventory.getInventoryContainer();
        fixture.inventory.setCurrentContainer(inventory);
        fixture.inventory.markPendingClose(inventory);
        assertFalse(fixture.requests.hasPending());
        assertFalse(fixture.requests.isWaitingForInventoryOpen());

        final int[] slots = {36, -1, 9, 36};
        final int[] quantities = {64, 1, 64, 16};
        for (int index = 0; index < slots.length; index++) {
            final PacketWrapper packet = new PacketWrapperImpl(0, Unpooled.buffer(), fixture.user);
            packet.write(Types.SHORT, (short) slots[index]);
            packet.write(VersionedTypes.V26_3.lengthPrefixedItem,
                    new StructuredItem(1, quantities[index], new StructuredDataContainer()));
            packet.resetReader();
            InventoryPackets.handleCreativeSlotPacket(packet);
            assertTrue(packet.isCancelled());
        }
        assertEquals(List.of(36, -1, 9, 36), fixture.requests.creativeSlots);
        assertEquals(List.of(64, 1, 64, 16), fixture.requests.creativeItems.stream().map(Item::amount).toList());
        assertSame(inventory, fixture.inventory.getPendingCloseContainer());
    }

    @Test
    void nativePlayerInventoryCloseAcknowledgementDoesNotCloseTheJavaCreativeScreen() {
        final CloseFixture fixture = new CloseFixture();
        final InventoryContainer inventory = fixture.inventory.getInventoryContainer();
        fixture.inventory.setCurrentContainer(inventory);
        fixture.inventory.markPendingClose(inventory);
        final PacketWrapper response = fixture.closePacket(ContainerType.NONE, false);

        InventoryPackets.handleContainerClose(response);

        assertTrue(response.isCancelled());
        assertFalse(fixture.inventory.serverInitiated);
        assertNull(fixture.inventory.getCurrentContainer());
        assertNull(fixture.inventory.getPendingCloseContainer());
    }

    @Test
    void workbenchCloseAcknowledgementRetiresTheNativeMenuWithoutClosingReplacementJavaScreens() {
        final CloseFixture fixture = new CloseFixture();
        final Container workbench = mock(Container.class);
        when(workbench.type()).thenReturn(ContainerType.WORKBENCH);
        fixture.inventory.setCurrentContainer(workbench);
        fixture.inventory.markPendingClose(workbench);
        final PacketWrapper response = fixture.closePacket(ContainerType.NONE, false);
        response.set(Types.VAR_INT, 0, 2);

        InventoryPackets.handleContainerClose(response);

        assertTrue(response.isCancelled());
        assertFalse(fixture.inventory.serverInitiated);
        assertNull(fixture.inventory.getCurrentContainer());
        assertNull(fixture.inventory.getPendingCloseContainer());
    }

    @Test
    void genuineServerWorkbenchClosureStillClosesTheJavaScreen() {
        final CloseFixture fixture = new CloseFixture();
        final Container workbench = mock(Container.class);
        when(workbench.type()).thenReturn(ContainerType.WORKBENCH);
        fixture.inventory.setCurrentContainer(workbench);
        final PacketWrapper response = fixture.closePacket(ContainerType.WORKBENCH, true);
        response.set(Types.VAR_INT, 0, 2);

        InventoryPackets.handleContainerClose(response);

        assertFalse(response.isCancelled());
        assertTrue(fixture.inventory.serverInitiated);
        assertNull(fixture.inventory.getCurrentContainer());
    }

    @Test
    void genuineServerInventoryClosureStillClosesTheJavaScreen() {
        final CloseFixture fixture = new CloseFixture();
        fixture.inventory.setCurrentContainer(fixture.inventory.getInventoryContainer());
        final PacketWrapper response = fixture.closePacket(ContainerType.INVENTORY, true);

        InventoryPackets.handleContainerClose(response);

        assertFalse(response.isCancelled());
        assertTrue(fixture.inventory.serverInitiated);
        assertNull(fixture.inventory.getCurrentContainer());
    }

    @Test
    void creativeDescriptorsConsumeEmptyIconBeforeTaggedFirework() throws InformativeException {
        final CompoundTag fireworks = new CompoundTag();
        fireworks.putByte("Flight", (byte) 1);
        final CompoundTag tag = new CompoundTag();
        tag.put("Fireworks", fireworks);

        final ByteBuf userData = Unpooled.buffer();
        userData.writeShortLE(-1);
        userData.writeByte(1);
        BedrockTypes.TAG_LE.write(userData, tag);
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, new String[0]);
        BedrockTypes.UTF8_STRING_ARRAY.write(userData, new String[0]);

        final ByteBuf descriptors = Unpooled.buffer();
        writeCreativeDescriptor(descriptors, 0, new byte[0]);
        final byte[] fireworkData = new byte[userData.readableBytes()];
        userData.readBytes(fireworkData);
        writeCreativeDescriptor(descriptors, 529, fireworkData);
        final PacketWrapper wrapper = new PacketWrapperImpl(0, descriptors, null);

        final var context = mock(NetworkItemStackContext.class);
        when(context.createNetworkItem(529, (short) 0, (byte) 1, 0)).thenReturn(new BedrockItem(529));
        assertTrue(InventoryPackets.readCreativeItem(wrapper, 0, context).isEmpty());
        final BedrockItem firework = InventoryPackets.readCreativeItem(wrapper, 0, context);
        assertEquals(529, firework.identifier());
        assertEquals(1, firework.tag().getCompoundTag("Fireworks").getByte("Flight"));
        assertEquals(0, descriptors.readableBytes());
    }

    @Test
    void creativePotionMetadataStaysNonBlockAndSupportsSecondarySearchText() throws Exception {
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("minecraft:potion", 30001, false, ItemVersion.None, null)});
        final var user = mock(UserConnection.class);
        final var blocks = mock(BlockStateRewriter.class);
        final var items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        doReturn(user).when(items).user();
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        final var field = ItemRewriter.class.getDeclaredField("registry");
        field.setAccessible(true);
        field.set(items, registry);
        final var data = Unpooled.buffer();
        try {
            BedrockTypes.VAR_INT.write(data, 30001);
            data.writeShortLE(1);
            BedrockTypes.UNSIGNED_VAR_INT.write(data, 5);
            BedrockTypes.VAR_INT.write(data, 0);
            BedrockTypes.BYTE_ARRAY.write(data, new byte[0]);
            final var item = InventoryPackets.readCreativeItem(new PacketWrapperImpl(0, data, user), 0, items);
            assertSame(registry.definition(30001), item.definition());
            assertFalse(item.hasBlockState());
            assertEquals(5, item.data());
            final var description = registry.secondaryDescription(item, true, new ItemDescriptionContext(key -> key,
                    () -> BaseGameVersion.INVALID, stack -> {
                        assertFalse(stack.hasBlockState());
                        return stack.data();
                    }, ignored -> BedrockItem.empty(), ignored -> "", (key, value) -> Integer.toString(value)));
            assertFalse(description.isEmpty());
            assertEquals(0, data.readableBytes());
            verifyNoInteractions(blocks);
        } finally {
            data.release();
        }
    }

    private static void writeCreativeDescriptor(
            final ByteBuf buffer, final int id, final byte[] userData) {
        BedrockTypes.VAR_INT.write(buffer, id);
        buffer.writeShortLE(1);
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 0);
        BedrockTypes.VAR_INT.write(buffer, 0);
        BedrockTypes.BYTE_ARRAY.write(buffer, userData);
    }

    @Test
    void legacyOffhandTransferMovesTheAuthoritativePlayerUiCursor() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        shield.setNetId(17);

        final BedrockInventoryTransaction transaction =
                InventoryPackets.legacyOffhandTransaction(shield);
        assertEquals(2, transaction.actions().size());
        final InventoryActionData take = transaction.actions().get(0);
        final InventoryActionData place = transaction.actions().get(1);
        assertEquals(InventorySourceType.Container_Inventory, take.source().type());
        assertEquals(ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(), take.source().containerId());
        assertEquals(0, take.slot());
        assertEquals(shield, take.fromItem());
        assertTrue(take.toItem().isEmpty());
        assertEquals(InventorySourceType.Container_Inventory, place.source().type());
        assertEquals(ContainerID.CONTAINER_ID_OFFHAND.getValue(), place.source().containerId());
        assertEquals(0, place.slot());
        assertTrue(place.fromItem().isEmpty());
        assertEquals(shield, place.toItem());
    }

    @Test
    void legacyOffhandTakeMovesTheAuthoritativeOffhandStackToPlayerUiCursor() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);
        shield.setNetId(17);

        final BedrockInventoryTransaction transaction =
                InventoryPackets.legacyOffhandTakeTransaction(shield);
        assertEquals(2, transaction.actions().size());
        final InventoryActionData take = transaction.actions().get(0);
        final InventoryActionData place = transaction.actions().get(1);
        assertEquals(InventorySourceType.Container_Inventory, take.source().type());
        assertEquals(ContainerID.CONTAINER_ID_OFFHAND.getValue(), take.source().containerId());
        assertEquals(0, take.slot());
        assertEquals(shield, take.fromItem());
        assertTrue(take.toItem().isEmpty());
        assertEquals(InventorySourceType.Container_Inventory, place.source().type());
        assertEquals(ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(), place.source().containerId());
        assertEquals(0, place.slot());
        assertTrue(place.fromItem().isEmpty());
        assertEquals(shield, place.toItem());
    }

    @Test
    void legacyCursorPlacementMovesTheServerCursorIntoTheClickedInventorySlot() {
        final BedrockItem shield = new BedrockItem(358);
        shield.setAmount(1);

        final BedrockInventoryTransaction transaction =
                InventoryPackets.legacyCursorInventoryTransaction(shield, 9);
        assertEquals(2, transaction.actions().size());
        final InventoryActionData take = transaction.actions().get(0);
        final InventoryActionData place = transaction.actions().get(1);
        assertEquals(ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(), take.source().containerId());
        assertEquals(0, take.slot());
        assertEquals(shield, take.fromItem());
        assertTrue(take.toItem().isEmpty());
        assertEquals(ContainerID.CONTAINER_ID_INVENTORY.getValue(), place.source().containerId());
        assertEquals(9, place.slot());
        assertTrue(place.fromItem().isEmpty());
        assertEquals(shield, place.toItem());
    }

    @Test
    void entityBackedGenericContainerKeepsTheWireTypeAndUsesEntitySlots() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> null);
        final Entity chestBoat = new Entity(
                user, 1, 2, "minecraft:chest_boat", 3, new UUID(0, 1), null);
        final Entity chestMinecart = new Entity(
                user, 4, 5, "minecraft:chest_minecart", 6, new UUID(0, 2), null);
        final Entity hopperMinecart = new Entity(
                user, 7, 8, "minecraft:hopper_minecart", 9, new UUID(0, 3), null);

        assertEquals(ContainerType.CHEST_BOAT,
                InventoryPackets.vehicleScreenType(ContainerType.CONTAINER, chestBoat));
        assertEquals(ContainerType.MINECART_CHEST,
                InventoryPackets.vehicleScreenType(ContainerType.CONTAINER, chestMinecart));
        assertEquals(ContainerType.MINECART_HOPPER,
                InventoryPackets.vehicleScreenType(ContainerType.CONTAINER, hopperMinecart));
        assertEquals(ContainerType.CONTAINER,
                InventoryPackets.vehicleScreenType(ContainerType.CONTAINER, null));

        final ChestContainer container = new ChestContainer(
                user, (byte) 10, ContainerType.CONTAINER, null, null, 27);
        assertEquals(ContainerType.CONTAINER, container.type());
        assertNull(container.position());
        assertEquals(ContainerEnumName.LevelEntityContainer,
                container.getFullContainerName(0).name());
    }

    @Test
    void replacingCreativeStackUsesItsPaletteIdentityAndDestroysThePreviousStack() {
        final BedrockItem previous = new BedrockItem(1);
        previous.setAmount(5);
        previous.setNetId(17);
        final BedrockItem selected = new BedrockItem(2);
        selected.setAmount(64);
        final InventoryContainer inventory = new InventoryContainer(null);
        final List<ItemStackRequestAction> actions = InventoryPackets.creativeSlotActions(
                inventory, 4, previous, selected, 300, -3);

        assertEquals(4, actions.size());
        assertEquals(new ItemStackRequestAction.CraftCreativeAction(300, 1), actions.get(0));
        final ItemStackRequestAction.CraftResultsDeprecatedAction results =
                (ItemStackRequestAction.CraftResultsDeprecatedAction) actions.get(1);
        assertEquals(1, results.timesCrafted());
        assertEquals(64, results.resultItems().get(0).amount());
        assertEquals(2, results.resultItems().get(0).identifier());
        final ItemStackRequestAction.DestroyAction destroy = (ItemStackRequestAction.DestroyAction) actions.get(2);
        assertEquals(5, destroy.count());
        assertEquals(17, destroy.item().stackNetworkId());
        assertEquals(inventory.getFullContainerName(4), destroy.item().container());
        assertEquals(4, destroy.item().slot());
        final ItemStackRequestAction.PlaceAction place = (ItemStackRequestAction.PlaceAction) actions.get(3);
        assertEquals(64, place.count());
        assertEquals(ContainerEnumName.CreatedOutputContainer, place.source().container().name());
        assertEquals(50, place.source().slot());
        assertEquals(-3, place.source().stackNetworkId());
        assertEquals(inventory.getFullContainerName(4), place.destination().container());
        assertEquals(4, place.destination().slot());
        assertEquals(0, place.destination().stackNetworkId());
        selected.setAmount(1);
        assertEquals(64, results.resultItems().get(0).amount());
        assertEquals(5, previous.amount());
    }

    @Test
    void clearingCreativeSlotOnlyDestroysItsAuthoritativeStack() {
        final BedrockItem previous = new BedrockItem(1);
        previous.setAmount(12);
        previous.setNetId(29);
        final InventoryContainer inventory = new InventoryContainer(null);
        final List<ItemStackRequestAction> actions = InventoryPackets.creativeSlotActions(
                inventory, 12, previous, BedrockItem.empty(), 0, -3);

        assertEquals(1, actions.size());
        final ItemStackRequestAction.DestroyAction destroy = (ItemStackRequestAction.DestroyAction) actions.get(0);
        assertEquals(12, destroy.count());
        assertEquals(29, destroy.item().stackNetworkId());
        assertEquals(inventory.getFullContainerName(12), destroy.item().container());
        assertEquals(12, destroy.item().slot());
    }

    @Test
    void creativeRequestsUseArmorAndOffhandWireSlots() {
        for (final Container container : List.of(new ArmorContainer(null), new OffhandContainer(null))) {
            final BedrockItem selected = new BedrockItem(1);
            selected.setAmount(1);
            final List<ItemStackRequestAction> actions = InventoryPackets.creativeSlotActions(
                    container, 0, BedrockItem.empty(), selected, 31, -5);

            assertEquals(3, actions.size());
            final ItemStackRequestAction.PlaceAction place = (ItemStackRequestAction.PlaceAction) actions.get(2);
            assertEquals(container.getFullContainerName(0), place.destination().container());
            assertEquals(container instanceof OffhandContainer ? 1 : 0, place.destination().slot());
            assertEquals(1, place.count());
            final BedrockItem previous = new BedrockItem(2);
            previous.setAmount(4);
            previous.setNetId(19);
            final List<ItemStackRequestAction> replacement = InventoryPackets.creativeSlotActions(
                    container, 0, previous, selected, 31, -7);
            final ItemStackRequestAction.DestroyAction destroy =
                    (ItemStackRequestAction.DestroyAction) replacement.get(2);
            assertEquals(container.getFullContainerName(0), destroy.item().container());
            assertEquals(container instanceof OffhandContainer ? 1 : 0, destroy.item().slot());
            assertEquals(19, destroy.item().stackNetworkId());
        }
    }

    @Test
    void rejectsOverstackedCreativeWeaponsBeforeOpeningInventory() {
        final CloseFixture fixture = new CloseFixture();
        final var entities = org.mockito.Mockito.mock(net.raphimc.viabedrock.protocol.storage.EntityTracker.class);
        final var player = org.mockito.Mockito.mock(net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity.class);
        org.mockito.Mockito.when(entities.getClientPlayer()).thenReturn(player);
        org.mockito.Mockito.when(player.javaGameMode()).thenReturn(net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode.CREATIVE);
        org.mockito.Mockito.when(player.gameType()).thenReturn(net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType.Creative);
        fixture.storage.put(net.raphimc.viabedrock.protocol.storage.EntityTracker.class, entities);
        final var rewriter = org.mockito.Mockito.mock(net.raphimc.viabedrock.protocol.rewriter.ItemRewriter.class);
        final var catalog = org.mockito.Mockito.mock(net.raphimc.viabedrock.protocol.model.CreativeCatalog.class);
        final Item weapon = new StructuredItem(7, 64, new StructuredDataContainer());
        final BedrockItem nativeWeapon = new BedrockItem(13);
        org.mockito.Mockito.when(rewriter.creativeCatalog()).thenReturn(catalog);
        org.mockito.Mockito.when(catalog.creativeEntry(weapon)).thenReturn(
                new net.raphimc.viabedrock.protocol.model.CreativeCatalog.Entry(9, 0, nativeWeapon, weapon, true, false));
        org.mockito.Mockito.when(rewriter.maxStackSize(nativeWeapon)).thenReturn(1);
        fixture.storage.put(net.raphimc.viabedrock.protocol.rewriter.ItemRewriter.class, rewriter);
        assertFalse(InventoryPackets.handleCreativeSlot(fixture.user, 36, weapon));
        assertFalse(InventoryPackets.handleCreativeSlot(fixture.user, -1, weapon));
        assertFalse(fixture.requests.hasPending());
        assertFalse(fixture.requests.isWaitingForInventoryOpen());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
    }

    @Test
    void creativeMenuDropPacketsCraftAndDropWithoutReplacingTheHeldStack() throws Exception {
        for (final int nativeId : new int[]{1, -295}) {
            for (final int count : new int[]{1, 64}) {
                final CloseFixture fixture = new CloseFixture();
                final var entities = mock(net.raphimc.viabedrock.protocol.storage.EntityTracker.class);
                final var player = mock(net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity.class);
                when(entities.getClientPlayer()).thenReturn(player);
                when(player.javaGameMode()).thenReturn(net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode.CREATIVE);
                when(player.gameType()).thenReturn(net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType.Creative);
                fixture.storage.put(net.raphimc.viabedrock.protocol.storage.EntityTracker.class, entities);
                final var rewriter = mock(net.raphimc.viabedrock.protocol.rewriter.ItemRewriter.class);
                final var catalog = mock(CreativeCatalog.class);
                final Item javaItem = new StructuredItem(nativeId == 1 ? 1 : 872, count, new StructuredDataContainer());
                final BedrockItem nativeItem = new BedrockItem(nativeId);
                nativeItem.setAmount(1);
                when(rewriter.creativeCatalog()).thenReturn(catalog);
                when(catalog.creativeEntry(any())).thenReturn(new CreativeCatalog.Entry(1852, 0, nativeItem, javaItem, false, true));
                when(rewriter.maxStackSize(nativeItem)).thenReturn(64);
                fixture.storage.put(net.raphimc.viabedrock.protocol.rewriter.ItemRewriter.class, rewriter);
                final InventoryContainer inventory = fixture.inventory.getInventoryContainer();
                fixture.inventory.setCurrentContainer(inventory);
                final BedrockItem held = new BedrockItem(363);
                held.setAmount(5);
                held.setNetId(19);
                fixture.requests.setPredictingClick(true);
                inventory.setItem(0, held);
                fixture.requests.setPredictingClick(false);
                final List<ItemStackRequestInfo> sent = new ArrayList<>();
                try (var packets = mockStatic(PacketFactory.class)) {
                    packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(fixture.user), any())).thenAnswer(call -> {
                        sent.addAll(List.of(call.getArgument(1, ItemStackRequestInfo[].class)));
                        return null;
                    });
                    final var input = Unpooled.buffer();
                    try {
                        input.writeShort(-1);
                        VersionedTypes.V26_3.lengthPrefixedItem.write(input, javaItem);
                        final PacketWrapper drop = new PacketWrapperImpl(0, input, fixture.user);
                        InventoryPackets.handleCreativeSlotPacket(drop);
                        assertTrue(drop.isCancelled());
                        assertFalse(input.isReadable());
                    } finally {
                        input.release();
                    }
                    assertEquals(1, sent.size());
                    final ItemStackRequestInfo request = sent.getFirst();
                    assertEquals(3, request.actions().size());
                    assertEquals(new ItemStackRequestAction.CraftCreativeAction(1852, 1), request.actions().get(0));
                    final var result = (ItemStackRequestAction.CraftResultsDeprecatedAction) request.actions().get(1);
                    assertEquals(nativeId, result.resultItems().getFirst().identifier());
                    assertEquals(count, result.resultItems().getFirst().amount());
                    final var action = (ItemStackRequestAction.DropAction) request.actions().get(2);
                    assertEquals(count, action.count());
                    assertEquals(ContainerEnumName.CreatedOutputContainer, action.item().container().name());
                    assertEquals(50, action.item().slot());
                    assertEquals(request.requestId(), action.item().stackNetworkId());
                    assertFalse(action.randomly());
                    assertTrue(fixture.requests.hasPending());
                    assertEquals(363, inventory.getItem(0).identifier());
                    assertEquals(5, inventory.getItem(0).amount());
                    assertEquals(19, inventory.getItem(0).netId());
                    assertEquals(1, nativeItem.amount());
                }
            }
        }
    }

    private static final class CloseFixture {

        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final ClosingInventoryTracker inventory = new ClosingInventoryTracker(this.user);
        private final RecordingCreativeRequests requests = new RecordingCreativeRequests(this.user);

        private CloseFixture() {
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
        }

        private PacketWrapper closePacket(final ContainerType type, final boolean serverInitiated) {
            final ByteBuf data = Unpooled.buffer();
            data.writeByte(type.getValue());
            data.writeBoolean(serverInitiated);
            final PacketWrapper packet = new PacketWrapperImpl(0, data, this.user);
            packet.write(Types.VAR_INT, 0);
            return packet;
        }
    }

    private static final class ClosingInventoryTracker extends InventoryTracker {

        private boolean serverInitiated;

        private ClosingInventoryTracker(final UserConnection user) {
            super(user);
        }

        @Override
        public void setCurrentContainerClosed(final boolean serverInitiated) {
            this.serverInitiated = serverInitiated;
            super.setCurrentContainerClosed(false);
        }
    }

    private static final class RecordingCreativeRequests extends InventoryRequestTracker {

        private final List<Integer> creativeSlots = new ArrayList<>();
        private final List<Item> creativeItems = new ArrayList<>();

        private RecordingCreativeRequests(final UserConnection user) {
            super(user);
        }

        @Override
        public boolean queueCreativeSlot(final InventoryContainer inventory, final int javaSlot, final Item item) {
            this.creativeSlots.add(javaSlot);
            this.creativeItems.add(item.copy());
            return true;
        }
    }

}
