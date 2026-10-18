/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.ProtocolInfoImpl;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptors;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemStates;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import net.raphimc.viabedrock.api.chunk.blockstate.RuntimeBlockPalette;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.item.BedrockRecipeResultType;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipePaletteTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_PALETTE", matches = ".+")
    void matchesOwnedNativePaletteResultConstructionAndOutputLookup() throws Exception {
        final Path reference = Path.of(System.getenv("STACKANVIL_NATIVE_RECIPE_PALETTE"));
        final JsonObject fixture = JsonParser.parseString(Files.readString(reference)).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final JsonObject owned = fixture.getAsJsonObject("ownedPalette");
        final byte[] paletteBytes = Files.readAllBytes(reference.resolveSibling(owned.get("statesFile").getAsString()));
        assertEquals(owned.get("statesSha256").getAsString(),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(paletteBytes)));
        final var nativeStates = JsonParser.parseString(new String(paletteBytes, StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("states");
        final List<BedrockBlockState> states = new ArrayList<>();
        final Map<String, Integer> legacyIds = new HashMap<>();
        for (final var entry : nativeStates) {
            final var row = entry.getAsJsonObject();
            states.add(state(row));
            legacyIds.put(row.get("name").getAsString(), row.get("blockId").getAsInt());
        }
        assertEquals(owned.get("count").getAsInt(), states.size());
        assertFalse(states.isEmpty());
        final var palette = new RuntimeBlockPalette(states, false);
        final var descriptors = new BlockItemDescriptors(states, Map.of());
        for (int index = 0; index < states.size(); index++) {
            final var row = nativeStates.get(index).getAsJsonObject();
            assertEquals(index, row.get("runtimeId").getAsInt());
            assertEquals(index, palette.registeredIdentifier(states.get(index)));
            assertEquals(row.get("auxiliary").getAsInt(),
                    Short.toUnsignedInt(descriptors.resolve(states.get(index)).auxiliary()), "palette index " + index);
        }
        final var names = new BlockRegistryNames(legacyIds.keySet());
        final Map<Integer, BedrockBlockState> legacyStates = new HashMap<>();
        final var focusedStates = fixture.getAsJsonObject("wireResultBlockStates");
        for (final var entry : fixture.getAsJsonArray("resultAssociationInputs")) {
            final var row = entry.getAsJsonObject();
            final int auxiliary = row.get("auxiliary").getAsInt();
            if (row.get("association").isJsonNull() || row.get("state").isJsonNull() || auxiliary < 0 || auxiliary > 63) {
                continue;
            }
            final var observed = focusedStates.getAsJsonObject(row.get("state").getAsString());
            legacyStates.put(legacyIds.get(row.get("association").getAsString()) << 6 | auxiliary,
                    palette.state(observed.get("nativeRuntimeId").getAsInt()));
        }
        final var itemStates = new BlockItemStates(states, names, descriptors, legacyIds, legacyStates);
        final var registry = registry(fixture);
        final var user = mock(UserConnection.class);
        final var blocks = mock(BlockStateRewriter.class, CALLS_REAL_METHODS);
        field(blocks, BlockStateRewriter.class, "palette", palette);
        field(blocks, BlockStateRewriter.class, "registryNames", names);
        field(blocks, BlockStateRewriter.class, "blockItemDescriptors", descriptors);
        field(blocks, BlockStateRewriter.class, "blockItemStates", itemStates);
        final var items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        field(items, ItemRewriter.class, "registry", registry);
        doReturn(user).when(items).user();
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        doReturn(new ArrayType<>(new BedrockRecipeResultType(0, items::createRecipeResult), BedrockTypes.UNSIGNED_VAR_INT))
                .when(items).recipeResultArrayType();
        final var rules = mock(GameRulesStorage.class);
        when(user.get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        final var tracker = new CraftingDataTracker(user);
        final var rows = fixture.getAsJsonArray("paletteResultAdmission");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user));
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
                assertFalse(buffer.isReadable());
                tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
                final var current = data.recipes().getFirst();
                assertEquals(row.get("registered").getAsBoolean(), tracker.getCraftingDataList().contains(current));
                final List<Integer> registeredIds = new ArrayList<>();
                for (final var registered : row.getAsJsonArray("registeredRecipes")) {
                    registeredIds.add(registered.getAsInt() + 100);
                }
                assertEquals(registeredIds, tracker.getCraftingDataList().stream().map(recipe -> recipe.networkId()).toList());
                final var output = ((ShapedRecipe) current.recipe()).getResults().getFirst();
                assertEquals(row.get("outputAmount").getAsInt(), output.amount());
                assertEquals(row.get("outputAuxiliary").getAsInt(), output.data());
                final var definition = row.getAsJsonObject("outputDefinition");
                assertEquals(definition.get("id").getAsInt(), (int) (short) output.identifier());
                assertEquals(definition.get("storedName").getAsString(), registry.identifier(output));
                final boolean hasBlock = !row.get("outputBlock").isJsonNull();
                assertEquals(hasBlock, output.hasBlockState());
                if (hasBlock) {
                    final var observed = focusedStates.getAsJsonObject(row.get("outputBlock").getAsString());
                    final int runtimeId = observed.get("nativeRuntimeId").getAsInt();
                    assertEquals(runtimeId, output.blockRuntimeId());
                    assertSame(palette.state(runtimeId), blocks.blockState(output.blockRuntimeId()));
                    assertEquals(observed.get("name").getAsString(), blocks.blockState(runtimeId).namespacedIdentifier());
                }
                // The native index reconstructs a count-one registration key. A
                // retained nondefault-axis result need not find its own recipe.
                tracker.updateUnlockedRecipes(1, tracker.getCraftingDataList().stream()
                        .map(recipe -> recipe.recipe().getUniqueId()).toList());
                final List<Integer> expectedCandidates = new ArrayList<>();
                row.getAsJsonArray("indexedRecipes").forEach(index -> expectedCandidates.add(index.getAsInt() + 100));
                assertEquals(expectedCandidates, tracker.outputCandidates(output, List.of("crafting_table")).stream()
                        .map(recipe -> recipe.networkId()).toList());
                assertEquals(!row.getAsJsonArray("indexedRecipes").isEmpty(),
                        tracker.isOutputUnlocked(output, List.of("crafting_table")), row::toString);
            } finally {
                buffer.release();
            }
        }
    }

    private static BedrockBlockState state(final JsonObject row) {
        final var tag = new CompoundTag();
        tag.putString("name", row.get("name").getAsString());
        tag.putInt("version", row.get("version").getAsInt());
        tag.putInt("block_id", row.get("blockId").getAsInt());
        final var properties = new CompoundTag();
        for (final var entry : row.getAsJsonArray("states")) {
            final var property = entry.getAsJsonArray();
            final String name = property.get(0).getAsString();
            switch (property.get(1).getAsInt()) {
                case 1 -> properties.putByte(name, property.get(2).getAsByte());
                case 3 -> properties.putInt(name, property.get(2).getAsInt());
                case 8 -> properties.putString(name, property.get(2).getAsString());
                default -> throw new AssertionError("Unsupported native state scalar");
            }
        }
        tag.put("states", properties);
        return BedrockBlockState.fromNbt(tag);
    }

    private static ItemRegistry registry(final JsonObject fixture) {
        final List<ItemEntry> entries = new ArrayList<>();
        for (final var entry : fixture.getAsJsonArray("resultInputDeclarations")) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("nbtHex").getAsString()));
            try {
                entries.add(new ItemEntry(row.get("name").getAsString(), row.get("id").getAsInt(),
                        row.get("componentBased").getAsBoolean(), ItemVersion.getByValue(row.get("version").getAsInt()),
                        (CompoundTag) BedrockTypes.TAG_LE.read(buffer)));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
        return new ItemRegistry(entries.toArray(ItemEntry[]::new));
    }

    private static void field(final Object target, final Class<?> type, final String name, final Object value) throws Exception {
        final var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

}
