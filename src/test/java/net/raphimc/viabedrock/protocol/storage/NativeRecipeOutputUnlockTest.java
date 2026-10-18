/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import net.raphimc.viabedrock.protocol.model.NativeItemName;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.Recipe;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.SmithingRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class NativeRecipeOutputUnlockTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_OUTPUT_UNLOCKS", matches = ".+")
    void matchesNativeOutputRegistrationQueriesAndLiveUnlockChanges() throws Exception {
        verify(JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_OUTPUT_UNLOCKS")))).getAsJsonObject());
    }

    static int verify(final JsonObject fixture) throws Exception {
        assertFalse(fixture.getAsJsonArray("rows").isEmpty());
        // All cases declare the same stable definitions; only tracker state changes.
        final var registry = registry();
        int controls = 0;
        for (final var element : fixture.getAsJsonArray("rows")) {
            final var row = element.getAsJsonObject();
            if (!row.get("component").getAsString().equals("present")) {
                continue; // Missing native actor components belong to screen ownership, not this tracker instance.
            }
            final var tracker = tracker(row.get("ruleCount").getAsInt() > 4 ? row.get("enabled").getAsBoolean() : null, registry);
            final List<CraftingDataStorage> recipes = recipes(row.getAsJsonArray("recipes"), 1);
            final List<String> allIds = recipes.stream().map(data -> data.recipe().getUniqueId()).toList();
            tracker.updateCraftingDataList(recipes, true);
            tracker.updateUnlockedRecipes(1, strings(row.getAsJsonArray("unlockedIds")));
            final BedrockItem query = item(row.getAsJsonObject("query"));
            final List<String> contexts = strings(row.getAsJsonArray("tags"));
            assertEquals(row.get("unlocked").getAsBoolean(), tracker.isOutputUnlocked(query, contexts), row::toString);
            assertEquals(row.get("unlocked").getAsBoolean(), tracker.isOutputUnlocked(query, contexts), row::toString);
            tracker.updateUnlockedRecipes(4, List.of());
            assertEquals(row.getAsJsonObject("cleared").get("unlocked").getAsBoolean(), tracker.isOutputUnlocked(query, contexts), row::toString);
            tracker.updateUnlockedRecipes(1, allIds);
            assertEquals(row.getAsJsonObject("granted").get("unlocked").getAsBoolean(), tracker.isOutputUnlocked(query, contexts), row::toString);
            controls += 3;
        }
        for (final var flow : fixture.getAsJsonArray("flows")) {
            final var tracker = tracker(true, registry);
            int nextNetworkId = 1;
            for (final var element : flow.getAsJsonArray()) {
                final var step = element.getAsJsonObject();
                final var recipes = recipes(step.getAsJsonArray("recipes"), nextNetworkId);
                nextNetworkId += recipes.size();
                tracker.updateCraftingDataList(recipes, step.get("clear").getAsBoolean());
                tracker.updateUnlockedRecipes(1, strings(step.getAsJsonArray("unlockedIds")));
                assertEquals(step.get("unlocked").getAsBoolean(), tracker.isOutputUnlocked(
                        item(step.getAsJsonObject("query")), strings(step.getAsJsonArray("tags"))), step::toString);
                controls++;
            }
        }
        return controls;
    }

    private static ItemRegistry registry() {
        final var registry = Mockito.mock(ItemRegistry.class, Mockito.withSettings().spiedInstance(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:ordinary_1", 1, false, ItemVersion.Legacy, null),
            new ItemEntry("test:ordinary_2", 2, false, ItemVersion.Legacy, null),
            new ItemEntry("test:ordinary_3", 3, false, ItemVersion.Legacy, null),
            new ItemEntry("test:ordinary_4", 4, false, ItemVersion.Legacy, null)
        })).defaultAnswer(Mockito.CALLS_REAL_METHODS).stubOnly());
        // This original output-index control supplies stable ordinary definitions and empty alias tables.
        Mockito.doReturn(null).when(registry).associatedBlock(Mockito.any());
        Mockito.doAnswer(call -> {
            final var name = (NativeItemName) call.getArgument(0);
            return new NativeItemDefinitions.Lookup<>(registry.definition(name.identifier()), name.auxiliary());
        }).when(registry).lookup(Mockito.any(NativeItemName.class));
        return registry;
    }

    private static CraftingDataTracker tracker(final Boolean enabled, final ItemRegistry registry) throws Exception {
        final var user = Mockito.mock(UserConnection.class, Mockito.withSettings().stubOnly());
        final var items = Mockito.mock(ItemRewriter.class, Mockito.withSettings().defaultAnswer(Mockito.CALLS_REAL_METHODS).stubOnly());
        final var blocks = Mockito.mock(BlockStateRewriter.class, Mockito.withSettings().stubOnly());
        final var rules = Mockito.mock(GameRulesStorage.class, Mockito.withSettings().stubOnly());
        for (final var fieldValue : Map.of("registry", registry, "items", registry.ids()).entrySet()) {
            final var field = ItemRewriter.class.getDeclaredField(fieldValue.getKey());
            field.setAccessible(true);
            field.set(items, fieldValue.getValue());
        }
        Mockito.doReturn(user).when(items).user();
        Mockito.when(user.get(ItemRewriter.class)).thenReturn(items);
        Mockito.when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        Mockito.when(user.get(GameRulesStorage.class)).thenReturn(rules);
        Mockito.when(rules.getGameRule("recipesUnlock")).thenReturn(enabled);
        final Map<Integer, BlockState> states = new HashMap<>();
        Mockito.when(blocks.blockState(Mockito.anyInt())).thenAnswer(call -> states.computeIfAbsent(call.getArgument(0), ignored -> Mockito.mock(BlockState.class, Mockito.withSettings().stubOnly())));
        Mockito.when(blocks.blockItemRecipeDescriptor(Mockito.anyInt())).thenAnswer(call -> new BlockItemDescriptor(1, (short) ((int) call.getArgument(0) - 1000)));
        Mockito.when(blocks.restrictionBlocks(Mockito.any(String[].class))).thenReturn(Set.of());
        return new CraftingDataTracker(user);
    }

    private static List<CraftingDataStorage> recipes(final JsonArray data, final int firstNetworkId) {
        final List<CraftingDataStorage> recipes = new ArrayList<>();
        for (final var recipeElement : data) {
            final var entry = recipeElement.getAsJsonObject();
            final String name = entry.get("name").getAsString();
            final String tag = entry.get("tag").getAsString();
            final List<BedrockItem> outputs = new ArrayList<>();
            entry.getAsJsonArray("outputs").forEach(output -> outputs.add(item(output.getAsJsonObject())));
            final int id = firstNetworkId + recipes.size();
            final UUID uuid = new UUID(0, id);
            final Recipe recipe;
            final RecipeType type;
            if (outputs.size() == 1 && id % 3 == 0) {
                recipe = new SmithingRecipe(name, uuid, tag, 0, new ItemDescriptor.InvalidDescriptor(),
                    new ItemDescriptor.InvalidDescriptor(), new ItemDescriptor.InvalidDescriptor(), outputs.getFirst());
                type = RecipeType.SMITHING_TRANSFORM;
            } else if (id % 3 == 1) {
                recipe = new ShapedRecipe(name, uuid, tag, 0,
                    new ItemDescriptor[][]{{new ItemDescriptor.InvalidDescriptor()}}, outputs, false);
                type = RecipeType.SHAPED;
            } else {
                recipe = new ShapelessRecipe(name, uuid, tag, 0, List.of(), outputs);
                type = RecipeType.SHAPELESS;
            }
            recipes.add(new CraftingDataStorage(type, id, recipe, entry.get("always").getAsBoolean()));
        }
        return recipes;
    }

    private static BedrockItem item(final JsonObject value) {
        final var item = new BedrockItem(value.has("id") ? value.get("id").getAsInt() : 1,
                value.has("meta") ? value.get("meta").getAsShort() : 0,
                value.has("count") ? value.get("count").getAsByte() : 1);
        if (value.has("block")) {
            item.setBlockRuntimeId(1000 + value.get("block").getAsInt());
        }
        if (value.has("blockingTicks")) {
            item.setBlockingTicks(value.get("blockingTicks").getAsLong());
        }
        return item;
    }

    private static List<String> strings(final JsonArray array) {
        final List<String> strings = new ArrayList<>();
        array.forEach(value -> strings.add(value.getAsString()));
        return strings;
    }

}
