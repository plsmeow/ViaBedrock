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

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ItemStackAutoCraftTypeTest {

    @Test
    void multipleOutputsMatchNativeSelectionByproductDropAndPrimaryCursorTransfer() {
        // Accepted native protocol-2225 request -21 consumes four grid stacks with a full inventory.
        final var honey = new BedrockItem(42);
        honey.setBlockRuntimeId(1517479843);
        final var bottles = new BedrockItem(43, (short) 0, (byte) 4);
        final var input = new ItemDescriptor.ItemNameDescriptor("minecraft:honey_bottle", 32767);
        final var output = slot(ContainerEnumName.CreatedOutputContainer, 50, -21);
        final var request = new ItemStackRequestInfo(-21, List.of(
                new ItemStackRequestAction.CraftRecipeAutoAction(4239, 4, List.of(input, input, input, input)),
                new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(honey, bottles), 4),
                new ItemStackRequestAction.ConsumeAction(4, slot(ContainerEnumName.CraftingInputContainer, 32, 141)),
                new ItemStackRequestAction.ConsumeAction(4, slot(ContainerEnumName.CraftingInputContainer, 33, 142)),
                new ItemStackRequestAction.ConsumeAction(4, slot(ContainerEnumName.CraftingInputContainer, 35, 143)),
                new ItemStackRequestAction.ConsumeAction(4, slot(ContainerEnumName.CraftingInputContainer, 36, 140)),
                new ItemStackRequestAction.CreateAction(1),
                new ItemStackRequestAction.DropAction(16, output, false),
                new ItemStackRequestAction.CreateAction(0),
                new ItemStackRequestAction.TakeAction(4, output, slot(ContainerEnumName.CursorContainer, 0, 0))),
                List.of(), TextProcessingEventOrigin.unknown);
        assertNativePacket(request, id -> id == 42 ? "minecraft:honey_block" : id == 43 ? "minecraft:glass_bottle" : null, """
                01290a0b0d8f2104040101166d696e6563726166743a686f6e65795f626f74746c65feff0301000101166d696e6563726166
                743a686f6e65795f626f74746c65feff0301000101166d696e6563726166743a686f6e65795f626f74746c65feff03010001
                01166d696e6563726166743a686f6e65795f626f74746c65feff0301001214020101156d696e6563726166743a686f6e6579
                5f626c6f636b000100a3cfcbd3050a000000000000000000000101166d696e6563726166743a676c6173735f626f74746c65
                000400000a00000000000000000000040505040d00208d0000000505040d00218e0000000505040d00238f0000000505040d
                00248c0000000606010303103c0032ebffffff000606000000043c0032ebffffff3b00000000000000ffffffff
                """);
    }

    @Test
    void resultSelectionRetainsTheUnsignedByteIndexAndRejectsTruncation() {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            new ItemStackActionType(new ItemStackRequestResultType(id -> null, 0))
                    .write(buffer, new ItemStackRequestAction.CreateAction(255));
            assertEquals(6, buffer.readUnsignedByte());
            assertEquals(6, buffer.readUnsignedByte());
            assertEquals(255, buffer.readUnsignedByte());
            assertThrows(IllegalArgumentException.class, () -> new ItemStackRequestAction.CreateAction(-1));
            assertThrows(IllegalArgumentException.class, () -> new ItemStackRequestAction.CreateAction(256));
        } finally {
            buffer.release();
        }
    }

    @Test
    void bulkOverflowPreservesNativeDropBeforeCursorReplacement() {
        // Official 1.26.60.5 -> BDS 1.26.60.6, protocol 2225, accepted request -7.
        // Full inventory, 32 logs, and 60 held planks: drop the held stack, then take 64.
        final var result = new BedrockItem(42, (short) 0, (byte) 4);
        result.setBlockRuntimeId(1921718966);
        final var request = new ItemStackRequestInfo(-7, List.of(
                new ItemStackRequestAction.CraftRecipeAutoAction(3587, 16,
                        List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:oak_log", 32767))),
                new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(result), 16),
                new ItemStackRequestAction.ConsumeAction(16,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 0, 9)),
                new ItemStackRequestAction.DropAction(60, slot(ContainerEnumName.CursorContainer, 0, 7), false),
                new ItemStackRequestAction.TakeAction(64,
                        slot(ContainerEnumName.CreatedOutputContainer, 50, -7),
                        slot(ContainerEnumName.CursorContainer, 0, -7))), List.of(), TextProcessingEventOrigin.unknown);
        assertNativePacket(request, "minecraft:oak_planks", """
                010d050b0d831c10010101116d696e6563726166743a6f616b5f6c6f67feff0301001214010101146d696e6563726166743a6f
                616b5f706c616e6b73000400b6b5ac94070a00000000000000000000100505100c00000900000003033c3b0000070000000000
                00403c0032f9ffffff3b0000f9ffffff00ffffffff
                """);
    }

    @Test
    void nonstackableBulkOutputPreservesRepeatedIngredientConsumption() {
        // Accepted native request -15 crafts one sword despite ingredients for 32.
        final var oak = new ItemDescriptor.ItemNameDescriptor("minecraft:oak_planks", 0);
        final var request = new ItemStackRequestInfo(-15, List.of(
                new ItemStackRequestAction.CraftRecipeAutoAction(4603, 1,
                        List.of(oak, oak, new ItemDescriptor.ItemNameDescriptor("minecraft:stick", 32767))),
                new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(new BedrockItem(42)), 1),
                new ItemStackRequestAction.ConsumeAction(1,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 0, 157)),
                new ItemStackRequestAction.ConsumeAction(1,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 0, -15)),
                new ItemStackRequestAction.ConsumeAction(1,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 1, 159)),
                new ItemStackRequestAction.PlaceAction(1,
                        slot(ContainerEnumName.CreatedOutputContainer, 50, -15),
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 2, 0))),
                List.of(), TextProcessingEventOrigin.unknown);
        assertNativePacket(request, "minecraft:wooden_sword", """
                011d060b0dfb2301030101146d696e6563726166743a6f616b5f706c616e6b730001000101146d696e6563726166743a6f616b
                5f706c616e6b7300010001010f6d696e6563726166743a737469636bfeff0301001214010101166d696e6563726166743a776f6f
                64656e5f73776f7264000100000a00000000000000000000010505010c00009d0000000505010c0000f1ffffff0505010c0001
                9f0000000101013c0032f1ffffff0c00020000000000ffffffff
                """);
    }

    @Test
    void splitBulkPlacementPreservesMergeBeforeReusingConsumedSlot() {
        // Accepted native request -23 turns two logs into eight planks beside an existing 63.
        final var result = new BedrockItem(42, (short) 0, (byte) 4);
        result.setBlockRuntimeId(1921718966);
        final var created = slot(ContainerEnumName.CreatedOutputContainer, 50, -23);
        final var request = new ItemStackRequestInfo(-23, List.of(
                new ItemStackRequestAction.CraftRecipeAutoAction(3587, 2,
                        List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:oak_log", 32767))),
                new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(result), 2),
                new ItemStackRequestAction.ConsumeAction(2,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 0, 381)),
                new ItemStackRequestAction.PlaceAction(1, created,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 1, 383)),
                new ItemStackRequestAction.PlaceAction(7, created,
                        slot(ContainerEnumName.CombinedHotbarAndInventoryContainer, 0, -23))),
                List.of(), TextProcessingEventOrigin.unknown);
        assertNativePacket(request, "minecraft:oak_planks", """
                012d050b0d831c02010101116d696e6563726166743a6f616b5f6c6f67feff0301001214010101146d696e6563726166743a6f
                616b5f706c616e6b73000400b6b5ac94070a00000000000000000000020505020c00007d0100000101013c0032e9ffffff0c00
                017f0100000101073c0032e9ffffff0c0000e9ffffff00ffffffff
                """);
    }

    private static ItemStackRequestSlotInfo slot(final ContainerEnumName container, final int slot, final int networkId) {
        return new ItemStackRequestSlotInfo(new FullContainerName(container, null), (byte) slot, networkId);
    }

    private static void assertNativePacket(final ItemStackRequestInfo request, final String resultName, final String nativePayload) {
        assertNativePacket(request, id -> id == 42 ? resultName : null, nativePayload);
    }

    private static void assertNativePacket(final ItemStackRequestInfo request, final IntFunction<String> resultName, final String nativePayload) {
        final ByteBuf buffer = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 1);
            new ItemStackRequestType(new ItemStackRequestResultType(resultName, 0)).write(buffer, request);
            final byte[] actual = new byte[buffer.readableBytes()];
            buffer.readBytes(actual);
            assertArrayEquals(HexFormat.of().parseHex(nativePayload.replaceAll("\\s", "")), actual);
        } finally {
            buffer.release();
        }
    }

    @Test
    void workbenchBulkCraftMatchesNative2225IngredientDescriptors() {
        // Official 1.26.60.5: Shift-click Chest with 30 oak and two birch planks.
        // The selected candidate crafts three chests with eight named oak ingredients.
        final var oak = new ItemDescriptor.ItemNameDescriptor("minecraft:oak_planks", 0);
        final var ingredients = new ArrayList<ItemDescriptor>(List.of(oak, oak, oak, oak, oak, oak, oak, oak));
        final var action = new ItemStackRequestAction.CraftRecipeAutoAction(4065, 3, ingredients);
        ingredients.clear();
        final ByteBuf buffer = Unpooled.buffer();
        try {
            new ItemStackActionType(new ItemStackRequestResultType(id -> null, 0)).write(buffer, action);
            final byte[] actual = new byte[buffer.readableBytes()];
            buffer.readBytes(actual);
            assertArrayEquals(HexFormat.of().parseHex("""
                0b0de11f03080101146d696e6563726166743a6f616b5f706c616e6b730001000101146d696e6563726166743a6f616b5f706c61
                6e6b730001000101146d696e6563726166743a6f616b5f706c616e6b730001000101146d696e6563726166743a6f616b5f706c61
                6e6b730001000101146d696e6563726166743a6f616b5f706c616e6b730001000101146d696e6563726166743a6f616b5f706c61
                6e6b730001000101146d696e6563726166743a6f616b5f706c616e6b730001000101146d696e6563726166743a6f616b5f706c61
                6e6b73000100
                """.replaceAll("\\s", "")), actual);
            assertEquals(8, action.ingredients().size());
        } finally {
            buffer.release();
        }
    }

    @Test
    void descriptorUnionPreservesUnsignedCountsAndMolangVersion() {
        // Protocol-2225 RecipeIngredient schema, distinct from CraftingData's map/count format.
        final var action = new ItemStackRequestAction.CraftRecipeAutoAction(-1, 255, List.of(
                new ItemDescriptor.InvalidDescriptor(),
                new ItemDescriptor.MolangDescriptor("q.all_tags('x')", 13, 300),
                new ItemDescriptor.ItemTagDescriptor("planks", 65535)));
        final ByteBuf buffer = Unpooled.buffer();
        try {
            new ItemStackActionType(new ItemStackRequestResultType(id -> null, 0)).write(buffer, action);
            final byte[] actual = new byte[buffer.readableBytes()];
            buffer.readBytes(actual);
            assertArrayEquals(HexFormat.of().parseHex(
                    "0b0dffffffff0fff030000010002020f712e616c6c5f7461677328277827290d002c01030306706c616e6b73ffff"), actual);
        } finally {
            buffer.release();
        }
    }

    @Test
    void automaticCraftRejectsValuesThatWouldWrapOnTheWire() {
        final var ingredient = new ItemDescriptor.ItemNameDescriptor("minecraft:oak_planks", 0);
        assertThrows(IllegalArgumentException.class,
                () -> new ItemStackRequestAction.CraftRecipeAutoAction(0, 1, List.of(ingredient)));
        for (final int count : new int[]{0, 256}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemStackRequestAction.CraftRecipeAutoAction(1, count, List.of(ingredient)));
        }
        for (final int amount : new int[]{0, 65536}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemStackRequestAction.CraftRecipeAutoAction(1, 1, List.of(ingredient.withAmount(amount))));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new ItemStackRequestAction.CraftRecipeAutoAction(1, 1,
                        List.of(new ItemDescriptor.MolangDescriptor("q.all_tags('x')", 65549, 1))));
    }

}
