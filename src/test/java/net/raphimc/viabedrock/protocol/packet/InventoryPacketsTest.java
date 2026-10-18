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
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.exception.InformativeException;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryActionData;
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
import java.util.HashMap;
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
    void replacingOccupiedCreativeSlotDeletesTheOldItemBeforePickingTheNewItem() {
        final BedrockItem oldItem = new BedrockItem(1);
        final BedrockItem newItem = new BedrockItem(2);
        final BedrockInventoryTransaction transaction =
                InventoryPackets.creativeSlotTransaction(ContainerID.CONTAINER_ID_INVENTORY.getValue(), 4, oldItem, newItem);

        assertEquals(3, transaction.actions().size());
        final InventoryActionData delete = transaction.actions().get(0);
        assertEquals(InventorySourceType.Creative_Inventory, delete.source().type());
        assertEquals(0, delete.slot());
        assertTrue(delete.fromItem().isEmpty());
        assertSame(oldItem, delete.toItem());

        final InventoryActionData pick = transaction.actions().get(1);
        assertEquals(InventorySourceType.Creative_Inventory, pick.source().type());
        assertEquals(1, pick.slot());
        assertSame(newItem, pick.fromItem());
        assertTrue(pick.toItem().isEmpty());

        final InventoryActionData replace = transaction.actions().get(2);
        assertEquals(InventorySourceType.Container_Inventory, replace.source().type());
        assertEquals(ContainerID.CONTAINER_ID_INVENTORY.getValue(), replace.source().containerId());
        assertEquals(4, replace.slot());
        assertSame(oldItem, replace.fromItem());
        assertSame(newItem, replace.toItem());
    }

    @Test
    void clearingOccupiedCreativeSlotOnlyDeletesTheOldItem() {
        final BedrockItem oldItem = new BedrockItem(1);
        final BedrockInventoryTransaction transaction =
                InventoryPackets.creativeSlotTransaction(ContainerID.CONTAINER_ID_INVENTORY.getValue(), 12, oldItem, BedrockItem.empty());

        assertEquals(2, transaction.actions().size());
        final InventoryActionData delete = transaction.actions().get(0);
        assertEquals(InventorySourceType.Creative_Inventory, delete.source().type());
        assertEquals(0, delete.slot());
        assertSame(oldItem, delete.toItem());

        final InventoryActionData clear = transaction.actions().get(1);
        assertEquals(InventorySourceType.Container_Inventory, clear.source().type());
        assertEquals(ContainerID.CONTAINER_ID_INVENTORY.getValue(), clear.source().containerId());
        assertEquals(12, clear.slot());
        assertSame(oldItem, clear.fromItem());
        assertTrue(clear.toItem().isEmpty());
    }

    @Test
    void creativeTransactionsAddressArmorAndOffhandContainers() {
        for (int containerId : new int[]{ContainerID.CONTAINER_ID_ARMOR.getValue(), ContainerID.CONTAINER_ID_OFFHAND.getValue()}) {
            final BedrockInventoryTransaction transaction = InventoryPackets.creativeSlotTransaction(
                    containerId, 0, BedrockItem.empty(), new BedrockItem(1));
            final InventoryActionData target = transaction.actions().get(transaction.actions().size() - 1);
            assertEquals(InventorySourceType.Container_Inventory, target.source().type());
            assertEquals(containerId, target.source().containerId());
            assertEquals(0, target.slot());
        }
    }

    private static final class CloseFixture {

        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final ClosingInventoryTracker inventory = new ClosingInventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);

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

}
