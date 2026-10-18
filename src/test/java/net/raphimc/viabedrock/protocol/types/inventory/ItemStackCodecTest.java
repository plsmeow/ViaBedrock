/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.types.inventory;

import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.InventorySource;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.model.FullContainerNameType;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ItemStackCodecTest {

    @Test
    void fullContainerNamePreservesOptionalDynamicId() {
        final FullContainerNameType type = new FullContainerNameType();
        final FullContainerName name = new FullContainerName(
                ContainerEnumName.CombinedHotbarAndInventoryContainer, 0x12345678);
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, name);

        assertArrayEquals(new byte[]{12, 1, 0x78, 0x56, 0x34, 0x12}, bytes(buffer));
        assertEquals(name, type.read(buffer));
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void responseContainerPreservesOptionalDynamicId() {
        final ItemStackContainerResponseType type = new ItemStackContainerResponseType();
        final ItemStackResponseContainerInfo container = new ItemStackResponseContainerInfo(
                new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                List.of());
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, container);

        assertArrayEquals(new byte[]{12, 0, 0}, bytes(buffer));
        assertEquals(container, type.read(buffer));
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void failureResponseCarriesAbsentContainers() {
        final ItemStackResponseType type = new ItemStackResponseType();
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackResponseInfo(ItemStackNetResult.Error, -3, null));

        assertArrayEquals(new byte[]{1, 5, 0}, bytes(buffer));
        final ItemStackResponseInfo decoded = type.read(buffer);
        assertEquals(ItemStackNetResult.Error, decoded.result());
        assertEquals(-3, decoded.requestId());
        assertNull(decoded.containers());
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void successResponseCarriesPresentEmptyContainers() {
        final ItemStackResponseType type = new ItemStackResponseType();
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackResponseInfo(ItemStackNetResult.Success, -3, List.of()));

        assertArrayEquals(new byte[]{0, 5, 1, 0}, bytes(buffer));
        final ItemStackResponseInfo decoded = type.read(buffer);
        assertEquals(List.of(), decoded.containers());
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void emptySlotOmitsItemNetworkId() {
        final ItemStackSlotResponseType type = new ItemStackSlotResponseType();
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackResponseSlotInfo((byte) 4, (byte) 5, (byte) 0, 0, "", null, 0));

        assertArrayEquals(new byte[]{4, 5, 0, 0, 0, 0, 0}, bytes(buffer));
        assertEquals(0, type.read(buffer).itemNetId());
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void requestSlotRetainsNegativeClientRequestId() {
        final ItemStackSlotRequestType type = new ItemStackSlotRequestType();
        final ByteBuf buffer = Unpooled.buffer();
        final ItemStackRequestSlotInfo slot = new ItemStackRequestSlotInfo(
                FullContainerName.EMPTY, (byte) 50, -57);
        type.write(buffer, slot);

        assertArrayEquals(new byte[]{
            0, 0, 50, (byte) 0xC7, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF
        }, bytes(buffer));
        assertEquals(slot, type.read(buffer));
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void requestSlotUsesLittleEndianIntForServerNetId() {
        final ItemStackSlotRequestType type = new ItemStackSlotRequestType();
        final ByteBuf buffer = Unpooled.buffer();
        final ItemStackRequestSlotInfo slot = new ItemStackRequestSlotInfo(
                new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                (byte) 5, 300);
        type.write(buffer, slot);

        assertArrayEquals(new byte[]{12, 0, 5, 0x2C, 1, 0, 0}, bytes(buffer));
        assertEquals(slot, type.read(buffer));
        assertEquals(0, buffer.readableBytes());
    }

    @Test
    void protocol2193CraftRequestWritesUnionIndexAndActionType() {
        final ItemStackRequestType type = new ItemStackRequestType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackRequestInfo(-1,
                List.of(new ItemStackRequestAction.CraftRecipeAction(42, 1)), List.of(),
                TextProcessingEventOrigin.AnvilText));

        assertArrayEquals(new byte[]{1, 1, 10, 12, 42, 1, 0, 3, 0, 0, 0}, bytes(buffer));
    }

    @Test
    void protocol2193LoomCraftRetainsPatternAndUnsignedCount() {
        final ItemStackActionType type = new ItemStackActionType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        try {
            type.write(buffer, new ItemStackRequestAction.CraftLoomAction("hh", 255));
            assertArrayEquals(new byte[]{15, 17, 2, 'h', 'h', (byte) 255}, bytes(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void protocol2193CreativeCraftRetainsPaletteIdAndRequestedCount() {
        final ItemStackActionType type = new ItemStackActionType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        try {
            type.write(buffer, new ItemStackRequestAction.CraftCreativeAction(300, 4));
            assertArrayEquals(new byte[]{12, 14, (byte) 0xAC, 2, 4}, bytes(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void protocol2193OptionalCraftUsesLegacyActionByte() {
        final ItemStackActionType type = new ItemStackActionType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackRequestAction.CraftRecipeOptionalAction(42, 3));

        assertArrayEquals(new byte[]{13, 15, 42, 3, 0, 0, 0}, bytes(buffer));
    }

    @Test
    void protocol2193MineBlockUsesHudActionAndLittleEndianNetId() {
        final ItemStackActionType type = new ItemStackActionType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        type.write(buffer, new ItemStackRequestAction.MineBlockAction(4, 12, 0x12345678));

        assertArrayEquals(new byte[]{9, 11, 8, 24, 0x78, 0x56, 0x34, 0x12}, bytes(buffer));
    }

    @Test
    void protocol2193TakeRequestUsesLiveSlotEncoding() {
        final ItemStackRequestType type = new ItemStackRequestType(
                new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT));
        final ByteBuf buffer = Unpooled.buffer();
        final ItemStackRequestSlotInfo source = new ItemStackRequestSlotInfo(
                new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                (byte) 5, 300);
        final ItemStackRequestSlotInfo destination = new ItemStackRequestSlotInfo(
                new FullContainerName(ContainerEnumName.CursorContainer, null), (byte) 0, 0);
        type.write(buffer, new ItemStackRequestInfo(-3,
                List.of(new ItemStackRequestAction.TakeAction(2, source, destination)),
                List.of(), TextProcessingEventOrigin.unknown));

        assertArrayEquals(new byte[]{
            5, 1, 0, 0, 2,
            12, 0, 5, 0x2C, 1, 0, 0,
            59, 0, 0, 0, 0, 0, 0,
            0, -1, -1, -1, -1
        }, bytes(buffer));
    }

    @Test
    void protocol2225ContainerAndInventorySourceIds() {
        final ByteBuf container = Unpooled.buffer();
        new ItemStackSlotRequestType().write(container,
                new ItemStackRequestSlotInfo(
                        new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                        (byte) 5, 0));
        assertArrayEquals(new byte[]{12, 0, 5, 0, 0, 0, 0}, bytes(container));

        final ByteBuf source = Unpooled.buffer();
        new InventorySourcePacketType().write(source,
                new InventorySource(InventorySourceType.Non_Implemented_Feature_TODO, 7,
                        InventorySourceFlags.No_Flag));
        // InventorySource uses Enum-as-Value: 99999, not declaration index 4.
        assertArrayEquals(new byte[]{(byte) 0x9F, (byte) 0x8D, 6, 1, 7, 0}, bytes(source));
        final var decoded = new InventorySourcePacketType().read(source);
        assertEquals(InventorySourceType.Non_Implemented_Feature_TODO, decoded.type());
        assertEquals(7, decoded.containerId());
        assertEquals(0, source.readableBytes());
    }

    private static byte[] bytes(final ByteBuf buffer) {
        final byte[] bytes = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), bytes);
        return bytes;
    }

}
