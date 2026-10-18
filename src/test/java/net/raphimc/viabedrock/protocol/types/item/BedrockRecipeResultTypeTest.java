/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.item;

import com.google.gson.JsonParser;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.ProtocolInfoImpl;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.ArrayList;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemStackHeader;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockRecipeResultTypeTest {

    private static final RecipeResultContext CONTEXT = new RecipeResultContext() {
        private final ItemRegistry registry = new ItemRegistry(new ItemEntry[]{
            new ItemEntry("minecraft:stripped_oak_wood", -819, false, ItemVersion.Legacy, null)});

        @Override
        public BedrockItem createRecipeResult(final int identifier, final short metadata, final byte amount, final int runtimeId) {
            return this.registry.createRecipeResult(identifier, metadata, amount,
                    runtimeId != 0 ? new ItemStackHeader.Block(runtimeId, 64717, (short) 0) : null,
                    (definition, auxiliary) -> new ItemStackHeader.Block(123, 64717, (short) 0));
        }

    };

    @Test
    void clampsSignedRecipeCountsBeforeConstructingBlockResults() {
        final int[][] counts = {
            {0, 1}, {1, 1}, {64, 64}, {65, 64}, {127, 64}, {128, 64}, {255, 64},
            {256, 64}, {257, 64}, {32767, 64}, {32768, 1}, {65535, 1}
        };
        final var codec = new BedrockRecipeResultType(0, CONTEXT);
        final var buffer = Unpooled.buffer();
        try {
            for (final int[] count : counts) {
                writeResult(buffer, count[0]);
                final var item = codec.read(buffer);
                assertEquals(count[1], item.amount());
                assertFalse(item.isEmpty());
                assertEquals(0, item.data());
                assertTrue(item.hasBlockState());
                assertEquals(123, item.blockRuntimeId());
                assertFalse(buffer.isReadable());
                buffer.clear();
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void consumesCompleteHeadersForEmptyResultIds() {
        final var codec = new BedrockRecipeResultType(0, CONTEXT);
        final var buffer = Unpooled.buffer();
        try {
            for (final int id : new int[] {0, -1}) {
                BedrockTypes.VAR_INT.write(buffer, id);
                buffer.writeShortLE(64);
                BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 3);
                BedrockTypes.VAR_INT.write(buffer, 5);
                BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 2);
                buffer.writeShortLE(0);
                writeResult(buffer, 2);
                assertTrue(codec.read(buffer).isEmpty());
                assertEquals(2, codec.read(buffer).amount());
                assertFalse(buffer.isReadable());
                buffer.clear();
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_RESULTS", matches = ".+")
    void matchesExecutedPacketResultConversionAndRegistration() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_RECIPE_RESULTS")))).getAsJsonObject();
        final var input = fixture.getAsJsonObject("wireResultItem");
        final int identifier = input.get("identifier").getAsInt();
        final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry(
                input.get("name").getAsString(), identifier, false, ItemVersion.Legacy, null)});
        final RecipeResultContext context = new RecipeResultContext() {
            @Override
            public BedrockItem createRecipeResult(final int id, final short metadata, final byte amount, final int runtimeId) {
                return registry.createRecipeResult(id, metadata, amount, null, (definition, auxiliary) -> null);
            }

        };
        final var items = mock(ItemRewriter.class);
        when(items.recipeResultArrayType()).thenReturn(new ArrayType<>(
                new BedrockRecipeResultType(0, context), BedrockTypes.UNSIGNED_VAR_INT));
        when(items.itemIdentifier(any(BedrockItem.class))).thenAnswer(call -> registry.identifier((BedrockItem) call.getArgument(0)));
        final var user = mock(UserConnection.class);
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        final var rows = fixture.getAsJsonArray("wireResultAdmission");
        assertFalse(rows.isEmpty());
        final var tracker = new CraftingDataTracker(user);
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user));
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
                assertFalse(buffer.isReadable());
                tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
                assertEquals(row.get("admitted").getAsBoolean(), !tracker.getCraftingDataList().isEmpty());
                final var expectedIds = new ArrayList<Integer>();
                for (final var indexed : row.getAsJsonArray("indexedRecipes")) {
                    expectedIds.add(indexed.getAsInt() + 100);
                }
                assertEquals(expectedIds, tracker.getCraftingDataList().stream().map(recipe -> recipe.networkId()).toList());
                final var output = ((ShapedRecipe) tracker.getCraftingDataList().getLast().recipe()).getResults().getFirst();
                assertEquals(row.get("descriptorAmount").getAsInt(), output.amount());
                assertEquals(row.get("outputAmount").getAsInt(), output.amount());
                assertEquals(row.get("outputAuxiliary").getAsInt(), output.data());
                assertEquals(row.getAsJsonObject("outputDefinition").get("id").getAsInt(), (int) (short) output.identifier());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void rejectsOutOfRangeItemIdsAtTheIdField() {
        final var codec = new BedrockRecipeResultType(0, CONTEXT);
        for (final int id : new int[] {-32769, 32768, 65535, 65536, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            final var buffer = Unpooled.buffer();
            try {
                BedrockTypes.VAR_INT.write(buffer, id);
                buffer.writeByte(0x5A);
                assertThrows(IllegalArgumentException.class, () -> codec.read(buffer));
                assertEquals(0x5A, buffer.readUnsignedByte());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void rejectsOutOfRangeAuxiliaryValuesBeforeReadingRuntimeAndUserData() {
        final var codec = new BedrockRecipeResultType(0, CONTEXT);
        for (final int auxiliary : new int[] {32768, 65535, 65536, Integer.MAX_VALUE, -1}) {
            final var buffer = Unpooled.buffer();
            try {
                BedrockTypes.VAR_INT.write(buffer, -819);
                buffer.writeShortLE(1);
                BedrockTypes.UNSIGNED_VAR_INT.write(buffer, auxiliary);
                buffer.writeByte(0x5A);
                assertThrows(IllegalArgumentException.class, () -> codec.read(buffer));
                assertEquals(0x5A, buffer.readUnsignedByte());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_RESULT_RANGES", matches = ".+")
    void matchesNativeResultFieldAcceptanceAndFailurePositions() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_RECIPE_RESULT_RANGES")))).getAsJsonObject();
        final var items = mock(ItemRewriter.class);
        when(items.recipeResultArrayType()).thenReturn(new ArrayType<>(
                new BedrockRecipeResultType(0, CONTEXT), BedrockTypes.UNSIGNED_VAR_INT));
        final var user = mock(UserConnection.class);
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        final var rows = fixture.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                if (row.get("success").getAsBoolean()) {
                    CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user));
                    assertFalse(buffer.isReadable());
                } else {
                    Throwable error = assertThrows(Exception.class,
                            () -> CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user)));
                    while (error.getCause() != null) {
                        error = error.getCause();
                    }
                    assertInstanceOf(IllegalArgumentException.class, error);
                }
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
            } finally {
                buffer.release();
            }
        }
    }

    private static void writeResult(final ByteBuf buffer, final int count) {
        BedrockTypes.VAR_INT.write(buffer, -819);
        buffer.writeShortLE(count);
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 8);
        BedrockTypes.VAR_INT.write(buffer, 123);
        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 2);
        buffer.writeShortLE(0);
    }

}
