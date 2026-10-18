/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.ProtocolInfoImpl;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.BaseGameVersion;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.array.ArrayType;
import net.raphimc.viabedrock.protocol.types.item.BedrockRecipeResultType;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeOutputIndexTest {

    @Test
    void ordersContextsBeforeUnlockFilteringAndDeduplicatesRepeatedContexts() throws Exception {
        final var context = context(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:ordinary", 30000, false, ItemVersion.Legacy, null)
        }));
        final var query = context.items.createDefinitionItem(context.registry.definition(30000), 0, 1);
        final var craft = recipe("test:craft", "crafting_table", 1, query);
        final var cut = recipe("test:cut", "stonecutter", 2, query);
        context.tracker.updateCraftingDataList(List.of(craft, cut), true);
        final var contexts = List.of("stonecutter", "crafting_table", "stonecutter");
        assertEquals(List.of(cut, craft), context.tracker.outputCandidates(query, contexts));
        assertFalse(context.tracker.isOutputUnlocked(query, contexts));
        context.tracker.updateUnlockedRecipes(1, List.of(cut.recipe().getUniqueId()));
        assertTrue(context.tracker.isOutputUnlocked(query, contexts));
        assertEquals(List.of(cut, craft), context.tracker.outputCandidates(query, contexts));

        final var replacement = recipe(craft.recipe().getUniqueId(), "stonecutter", 3, query);
        context.tracker.updateCraftingDataList(List.of(replacement), false);
        assertTrue(context.tracker.outputCandidates(query, List.of("crafting_table")).isEmpty());
        assertTrue(context.tracker.outputCandidates(query, List.of("stonecutter")).contains(replacement));
        context.tracker.updateCraftingDataList(List.of(craft), true);
        assertEquals(List.of(craft), context.tracker.outputCandidates(query, contexts));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_OUTPUT_INDEX", matches = ".+")
    void matchesNativeRegisteredCandidatesAndExactQueryOrder() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_RECIPE_OUTPUT_INDEX")))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final var context = context(registry(fixture));
        final var rows = fixture.getAsJsonArray("outputIndexControls");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, context.user));
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
                assertFalse(buffer.isReadable());
                context.tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
                final var current = data.recipes().getFirst();
                assertEquals(row.get("registered").getAsBoolean(), context.tracker.getCraftingDataList().contains(current));
                final List<Integer> registeredIds = new ArrayList<>();
                row.getAsJsonArray("networkIndexIds").forEach(id -> registeredIds.add(id.getAsInt()));
                assertEquals(registeredIds.stream().sorted().toList(), context.tracker.getCraftingDataList().stream()
                        .map(CraftingDataStorage::networkId).sorted().toList());
                final var query = context.items.createDefinitionItem(context.registry.definition("minecraft:apple"),
                        row.get("queryAuxiliary").getAsInt(), 1);
                for (final var nativeQuery : row.getAsJsonArray("queries")) {
                    final var expected = nativeQuery.getAsJsonObject();
                    final List<String> contexts = new ArrayList<>();
                    expected.getAsJsonArray("contexts").forEach(tag -> contexts.add(tag.getAsString()));
                    final List<Integer> expectedIds = new ArrayList<>();
                    expected.getAsJsonArray("indexedRecipes").forEach(index -> expectedIds.add(
                            rows.get(index.getAsInt()).getAsJsonObject().get("inputNetworkId").getAsInt()));
                    final var actual = context.tracker.outputCandidates(query, contexts);
                    assertEquals(expectedIds, actual.stream().map(CraftingDataStorage::networkId).toList(),
                            () -> row.get("inputName") + " " + contexts);
                    assertEquals(actual, context.tracker.outputCandidates(query, contexts));
                }
            } finally {
                buffer.release();
            }
        }
    }

    private static CraftingDataStorage recipe(final String id, final String tag, final int networkId, final BedrockItem output) {
        return new CraftingDataStorage(RecipeType.SHAPED, networkId, new ShapedRecipe(id, new UUID(0, networkId),
                tag, 0, 1, 1, List.of(new ItemDescriptor.ItemNameDescriptor("test:ordinary", 0)), List.of(output), false), false);
    }

    static Context context(final ItemRegistry registry) throws Exception {
        final var user = mock(UserConnection.class, withSettings().stubOnly());
        final var blocks = mock(BlockStateRewriter.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).stubOnly());
        field(blocks, BlockStateRewriter.class, "registryNames", new BlockRegistryNames(Set.of()));
        final var items = mock(ItemRewriter.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).stubOnly());
        field(items, ItemRewriter.class, "registry", registry);
        doReturn(user).when(items).user();
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        doReturn(new ArrayType<>(new BedrockRecipeResultType(0, items::createRecipeResult), BedrockTypes.UNSIGNED_VAR_INT))
                .when(items).recipeResultArrayType();
        final var rules = mock(GameRulesStorage.class, withSettings().stubOnly());
        when(user.get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        return new Context(user, registry, items, new CraftingDataTracker(user));
    }

    static ItemRegistry registry(final JsonObject fixture) {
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
        return new ItemRegistry(entries.toArray(ItemEntry[]::new), BaseGameVersion.parse("1.26.50"));
    }

    private static void field(final Object target, final Class<?> type, final String name, final Object value) throws Exception {
        final var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    record Context(UserConnection user, ItemRegistry registry, ItemRewriter items, CraftingDataTracker tracker) { }

}
