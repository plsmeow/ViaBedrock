/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.api.model.container.RecipeIngredientMatcher;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeKey;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class ResolvedRecipeIngredientTest {

    private static final List<ContainerEnumName> COLLECTIONS = List.of(ContainerEnumName.CraftingInputContainer,
            ContainerEnumName.HotbarContainer, ContainerEnumName.InventoryContainer, ContainerEnumName.CursorContainer);
    private static final List<String> NAMES = List.of("crafting_input_items", "hotbar_items", "inventory_items", "cursor_items");

    @Test
    void rejectsTypedSourceGuardsBeforeDescriptorConversion() {
        final var lookups = new AtomicInteger();
        final var source = new BedrockItem(1);
        final var tag = new CompoundTag();
        tag.put("ench", new ListTag<>(IntTag.class));
        source.setTag(tag);
        assertFalse(RecipeIngredientMatcher.matches(new ItemRecipeKey(1, (short) 0), source,
                ignored -> {
                    lookups.incrementAndGet();
                    return null;
                }, ignored -> null));
        assertEquals(0, lookups.get());
        tag.remove("ench");
        tag.putByte("minecraft:item_lock", (byte) -1);
        assertFalse(RecipeIngredientMatcher.matches(null, source,
                ignored -> {
                    lookups.incrementAndGet();
                    return null;
                }, ignored -> null));
        assertEquals(0, lookups.get());
    }

    @Test
    void composesResolvedIngredientsWithCurrentOwnerSourcesAndRetainsEmptyPositions() throws Exception {
        final var user = Mockito.mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        Mockito.when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var requests = Mockito.mock(InventoryRequestTracker.class);
        Mockito.when(requests.isPredictingClick()).thenReturn(true);
        Mockito.when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        final var items = items(user);
        final var owner = inventory.getInventoryContainer();
        inventory.setCurrentContainer(owner);
        final var grid = new BedrockItem(1, (short) 0, (byte) 4);
        final var hotbar = new BedrockItem(1, (short) 0, (byte) 7);
        inventory.getHudContainer().setItem(28, grid);
        owner.setItem(0, hotbar);
        final var ingredient = new ItemRecipeKey(1, (short) 0);
        final var result = items.countResolvedRecipeInputs(Arrays.asList(ingredient, null, ingredient), owner, false);
        assertEquals(5, result.count());
        assertEquals(List.of(6, 0, 5), result.rounds().getFirst().stream().map(NativeRecipeCounter.IngredientCount::amount).toList());
        final var enchanted = new CompoundTag();
        enchanted.put("ench", new ListTag<>(IntTag.class));
        grid.setTag(enchanted);
        assertEquals(0, items.countResolvedRecipeInputs(List.of(ingredient), owner, false).count());
        grid.setTag(null);
        hotbar.setTag(enchanted);
        assertEquals(11, items.countResolvedRecipeInputs(List.of(ingredient), owner, false).count());
        assertThrows(IllegalArgumentException.class, () -> items.countResolvedRecipeInputs(Arrays.asList(null, null), owner, false));
    }

    @Test
    void countsRichAliasInputsThroughTheCurrentOwnerWithLiveMembership() throws Exception {
        final var user = Mockito.mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        Mockito.when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var requests = Mockito.mock(InventoryRequestTracker.class);
        Mockito.when(requests.isPredictingClick()).thenReturn(true);
        Mockito.when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        final var items = items(user);
        final var owner = inventory.getInventoryContainer();
        inventory.setCurrentContainer(owner);
        inventory.getHudContainer().setItem(28, new BedrockItem(1, (short) 0, (byte) 4));
        owner.setItem(0, new BedrockItem(1, (short) 0, (byte) 7));
        final var definition = items.getItemRegistry().definition("test:ordinary_1");
        final var registry = Mockito.mock(NativeRecipeDescriptor.Registry.class);
        Mockito.when(registry.aliasMembers("test:alias")).thenReturn(List.of());
        Mockito.doReturn(definition).when(registry).aliasMember("member");
        final List<NativeRecipeDescriptor> ingredients = List.of(
                new NativeRecipeDescriptor.ComplexAlias("test:alias", definition),
                new NativeRecipeDescriptor.Ordinary(definition, (short) 0));
        assertEquals(11, items.countResolvedRecipeInputs(ingredients, registry, owner, false).count());
        Mockito.when(registry.aliasMembers("test:alias")).thenReturn(List.of("member"));
        assertEquals(5, items.countResolvedRecipeInputs(ingredients, registry, owner, false).count());
    }

    @Test
    void bindsResolvedIngredientsToCanonicalAssociatedBlockOwnership() throws Exception {
        final var user = Mockito.mock(UserConnection.class);
        final var items = items(user);
        final var registry = items.getItemRegistry();
        final var definition = registry.definition(1);
        Mockito.doReturn("test:block").when(registry).associatedBlock(definition);
        final var blocks = Mockito.mock(BlockStateRewriter.class);
        Mockito.when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        final var state = Mockito.mock(BedrockBlockState.class);
        Mockito.when(blocks.blockItemState("test:block", (short) 0)).thenReturn(state);
        Mockito.when(blocks.blockItemState("test:block", (short) 3)).thenReturn(state);
        final var source = new BedrockItem(1, (short) 3, (byte) 7);
        assertTrue(items.matchesResolvedRecipeIngredient(new ItemRecipeKey(1, (short) 0), source));
        Mockito.when(blocks.blockItemState("test:block", (short) 3)).thenReturn(Mockito.mock(BedrockBlockState.class));
        assertFalse(items.matchesResolvedRecipeIngredient(new ItemRecipeKey(1, (short) 0), source));
        assertTrue(items.matchesResolvedRecipeIngredient(new ItemRecipeKey(1, Short.MAX_VALUE), source));
        assertFalse(items.matchesResolvedRecipeIngredient(new ItemRecipeKey(2, (short) 0), source));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_MATCHER", matches = ".+")
    void matchesConcreteNativeRecipesAndFullCounterComposition() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_RECIPE_MATCHER")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) throws Exception {
        final var items = items(Mockito.mock(UserConnection.class));
        final var rows = fixture.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            assertEquals(row.get("matches").getAsBoolean(), items.matchesResolvedRecipeIngredient(
                    ingredient(row.getAsJsonObject("ingredient")), item(row.getAsJsonObject("item"))), row::toString);
        }
        for (final var element : fixture.getAsJsonArray("counts")) {
            final var row = element.getAsJsonObject();
            final List<ItemRecipeKey> ingredients = new ArrayList<>();
            for (final var value : row.getAsJsonArray("ingredients")) {
                ingredients.add(ingredient(value.getAsJsonObject()));
            }
            final List<NativeRecipeCounter.Source> sources = new ArrayList<>();
            final var rawSources = row.getAsJsonArray("sources");
            for (int index = 0; index < rawSources.size(); index++) {
                final List<BedrockItem> stacks = new ArrayList<>();
                for (final var value : rawSources.get(index).getAsJsonArray()) {
                    final var stack = item(value.getAsJsonObject());
                    stack.setNetId(index * 1000 + stacks.size());
                    stacks.add(stack);
                }
                sources.add(new NativeRecipeCounter.Source(COLLECTIONS.get(index), stacks));
            }
            final List<Match> matches = new ArrayList<>();
            final var recipe = new NativeRecipeCounter.Recipe() {
                @Override
                public int ingredientCount() {
                    return ingredients.size();
                }

                @Override
                public boolean emptyIngredient(final int index) {
                    return ingredients.get(index) == null;
                }

                @Override
                public boolean matchesIngredient(final int index, final BedrockItem stack) {
                    final boolean result = items.matchesResolvedRecipeIngredient(ingredients.get(index), stack);
                    matches.add(new Match(index, stack.netId() / 1000, stack.netId() % 1000, result));
                    return result;
                }
            };
            final var result = NativeRecipeCounter.count(recipe, sources, stack -> {
                final var key = items.recipeKey(stack);
                return key != null ? key.descriptorHash() : 0;
            });
            final List<List<NativeRecipeCounter.IngredientCount>> rounds = new ArrayList<>();
            for (final var batch : row.getAsJsonArray("batches")) {
                final List<NativeRecipeCounter.IngredientCount> round = new ArrayList<>();
                for (final var entry : batch.getAsJsonArray()) {
                    final var value = entry.getAsJsonObject();
                    final List<NativeRecipeCounter.Location> locations = new ArrayList<>();
                    for (final var location : value.getAsJsonArray("sources")) {
                        final var ref = location.getAsJsonObject();
                        locations.add(new NativeRecipeCounter.Location(COLLECTIONS.get(NAMES.indexOf(ref.get("collection").getAsString())), ref.get("slot").getAsInt()));
                    }
                    round.add(new NativeRecipeCounter.IngredientCount(value.get("amount").getAsInt(), locations));
                }
                rounds.add(round);
            }
            assertEquals(new NativeRecipeCounter.Result(row.get("count").getAsInt(), rounds), result, row::toString);
            final List<Match> expected = new ArrayList<>();
            for (final var match : row.getAsJsonArray("matches")) {
                final var value = match.getAsJsonObject();
                expected.add(new Match(value.get("ingredient").getAsInt(), value.getAsJsonArray("source").get(0).getAsInt(),
                        value.getAsJsonArray("source").get(1).getAsInt(), value.get("result").getAsBoolean()));
            }
            assertEquals(expected, matches, row::toString);
        }
        return rows.size() + fixture.getAsJsonArray("counts").size();
    }

    private static ItemRewriter items(final UserConnection user) throws Exception {
        final var result = Mockito.mock(ItemRewriter.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(user).when(result).user();
        final var entries = new ItemEntry[4];
        for (int index = 0; index < entries.length; index++) {
            entries[index] = new ItemEntry("test:ordinary_" + (index + 1), index + 1, false, ItemVersion.Legacy, null);
        }
        final var registry = Mockito.spy(new ItemRegistry(entries));
        Mockito.doReturn(null).when(registry).associatedBlock(Mockito.any());
        for (final var value : Map.of("registry", registry).entrySet()) {
            final var field = ItemRewriter.class.getDeclaredField(value.getKey());
            field.setAccessible(true);
            field.set(result, value.getValue());
        }
        return result;
    }

    private static ItemRecipeKey ingredient(final JsonObject value) {
        return value.has("empty") && value.get("empty").getAsBoolean() ? null
                : new ItemRecipeKey(integer(value, "id", 1), (short) integer(value, "meta", 0));
    }

    private static BedrockItem item(final JsonObject value) {
        final var result = new BedrockItem(integer(value, "id", 1), (short) integer(value, "meta", 0), (byte) integer(value, "count", 1));
        if (value.has("tag") && !value.get("tag").isJsonNull()) {
            final var tag = new CompoundTag();
            for (final var entry : value.getAsJsonObject("tag").entrySet()) {
                final int kind = entry.getValue().getAsJsonArray().get(0).getAsInt();
                final int scalar = entry.getValue().getAsJsonArray().get(1).getAsInt();
                tag.put(entry.getKey(), switch (kind) {
                    case 1 -> new ByteTag((byte) scalar);
                    case 2 -> new ShortTag((short) scalar);
                    case 3 -> new IntTag(scalar);
                    case 4 -> new LongTag(scalar);
                    case 5 -> new FloatTag(scalar);
                    case 6 -> new DoubleTag(scalar);
                    case 7 -> new ByteArrayTag(new byte[0]);
                    case 8 -> new StringTag("");
                    case 9 -> new ListTag<>(IntTag.class);
                    case 10 -> new CompoundTag();
                    case 11 -> new IntArrayTag(new int[0]);
                    default -> throw new IllegalArgumentException("Unsupported native fixture tag type");
                });
            }
            result.setTag(tag);
        }
        return result;
    }

    private static int integer(final JsonObject value, final String name, final int fallback) {
        return value.has(name) ? value.get(name).getAsInt() : fallback;
    }

    private record Match(int ingredient, int source, int slot, boolean result) { }

}
