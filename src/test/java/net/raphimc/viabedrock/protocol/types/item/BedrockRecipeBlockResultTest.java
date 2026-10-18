/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.item;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.ProtocolInfoImpl;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemStackHeader;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BedrockRecipeBlockResultTest {

    @Test
    void recipeResultsSelectTheDefaultBlockWhileInventoryKeepsItsAuxiliary() {
        final var registry = new ItemRegistry(new ItemEntry[]{
            new ItemEntry("minecraft:acacia_log", 162, false, ItemVersion.Legacy, null)});
        final var recipe = registry.createRecipeResult(162, (short) 1, (byte) 1, null,
                (definition, auxiliary) -> new ItemStackHeader.Block(100 + auxiliary, 162, auxiliary));
        final var inventory = registry.createNetworkItem(162, (short) 1, (byte) 1, null,
                (definition, auxiliary) -> new ItemStackHeader.Block(100 + auxiliary, 162, auxiliary));
        assertEquals(100, recipe.blockRuntimeId());
        assertNotEquals(recipe.blockRuntimeId(), inventory.blockRuntimeId());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_BLOCK_RESULTS", matches = ".+")
    void matchesOriginalPacketConstructionAndBlockResultAdmission() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_RECIPE_BLOCK_RESULTS")))).getAsJsonObject();
        final List<ItemEntry> entries = new ArrayList<>();
        for (final var input : fixture.getAsJsonArray("resultInputDeclarations")) {
            final var row = input.getAsJsonObject();
            final var bytes = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("nbtHex").getAsString()));
            try {
                entries.add(new ItemEntry(row.get("name").getAsString(), row.get("id").getAsInt(),
                        row.get("componentBased").getAsBoolean(), ItemVersion.getByValue(row.get("version").getAsInt()),
                        (CompoundTag) BedrockTypes.TAG_LE.read(bytes)));
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }
        final var registry = new ItemRegistry(entries.toArray(ItemEntry[]::new));
        final JsonObject states = fixture.getAsJsonObject("wireResultBlockStates");
        final Map<String, Map<Short, JsonObject>> selections = new HashMap<>();
        for (final var input : fixture.getAsJsonArray("resultAssociationInputs")) {
            final var row = input.getAsJsonObject();
            if (!row.get("association").isJsonNull()) {
                selections.computeIfAbsent(row.get("association").getAsString(), _ -> new HashMap<>())
                        .put(row.get("auxiliary").getAsShort(), states.getAsJsonObject(row.get("state").getAsString()));
            }
        }
        final RecipeResultContext context = (identifier, metadata, amount, runtimeId) -> {
            assertEquals(0, runtimeId);
            return registry.createRecipeResult(identifier, metadata, amount, null, (definition, auxiliary) -> {
                final String association = registry.associatedBlock(definition);
                if (association == null) {
                    return null;
                }
                final var state = selections.get(association).get(auxiliary);
                assertNotNull(state);
                return new ItemStackHeader.Block(state.get("nativeRuntimeId").getAsInt(),
                        state.get("numericItemId").getAsInt(), state.get("canonicalAuxiliary").getAsShort());
            });
        };
        final var items = mock(ItemRewriter.class);
        when(items.recipeResultArrayType()).thenReturn(new ArrayType<>(new BedrockRecipeResultType(0, context), BedrockTypes.UNSIGNED_VAR_INT));
        when(items.itemIdentifier(any(BedrockItem.class))).thenAnswer(call -> registry.identifier((BedrockItem) call.getArgument(0)));
        final var user = mock(UserConnection.class);
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        final var rows = fixture.getAsJsonArray("blockResultAdmission");
        assertFalse(rows.isEmpty());
        for (final var input : rows) {
            final var row = input.getAsJsonObject();
            final var bytes = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, bytes, user));
                assertEquals(row.get("consumed").getAsInt(), bytes.readerIndex());
                assertFalse(bytes.isReadable());
                final var tracker = new CraftingDataTracker(user);
                tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
                assertEquals(row.get("admitted").getAsBoolean(), !tracker.getCraftingDataList().isEmpty());
                final var output = ((ShapedRecipe) tracker.getCraftingDataList().getFirst().recipe()).getResults().getFirst();
                assertEquals(row.get("outputAmount").getAsInt(), output.amount());
                assertEquals(row.get("outputAuxiliary").getAsInt(), output.data());
                assertEquals(row.getAsJsonObject("outputDefinition").get("id").getAsInt(), (int) (short) output.identifier());
                assertEquals(row.getAsJsonObject("outputDefinition").get("storedName").getAsString(), registry.identifier(output));
                final var expectedBlock = row.get("outputBlock");
                assertEquals(!expectedBlock.isJsonNull(), output.hasBlockState());
                if (!expectedBlock.isJsonNull()) {
                    assertEquals(states.getAsJsonObject(expectedBlock.getAsString()).get("nativeRuntimeId").getAsInt(), output.blockRuntimeId());
                }
            } finally {
                bytes.release();
            }
        }
    }

}
