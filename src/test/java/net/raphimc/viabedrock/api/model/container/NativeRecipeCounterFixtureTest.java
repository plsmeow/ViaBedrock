/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class NativeRecipeCounterFixtureTest {

    private static final List<ContainerEnumName> COLLECTIONS = List.of(ContainerEnumName.CraftingInputContainer,
            ContainerEnumName.HotbarContainer, ContainerEnumName.InventoryContainer, ContainerEnumName.CursorContainer);
    private static final List<String> NAMES = List.of("crafting_input_items", "hotbar_items", "inventory_items", "cursor_items");

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RECIPE_COUNTER", matches = ".+")
    void matchesCompleteNativeCounterExecutions() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_RECIPE_COUNTER")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) {
        final var definitions = new ItemEntry[4];
        for (int index = 0; index < definitions.length; index++) {
            definitions[index] = new ItemEntry("test:ordinary_" + (index + 1), index + 1, false, ItemVersion.Legacy, null);
        }
        final var registry = new ItemRegistry(definitions);
        final var cases = fixture.getAsJsonArray("cases");
        assertFalse(cases.isEmpty());
        for (final var element : cases) {
            final var row = element.getAsJsonObject();
            final var ingredients = row.getAsJsonArray("ingredients");
            final var rawSources = row.getAsJsonArray("sources");
            final List<NativeRecipeCounter.Source> sources = new ArrayList<>();
            for (int source = 0; source < rawSources.size(); source++) {
                final List<BedrockItem> items = new ArrayList<>();
                if (!rawSources.get(source).isJsonNull()) {
                    final var slots = rawSources.get(source).getAsJsonArray();
                    for (int slot = 0; slot < slots.size(); slot++) {
                        final var value = slots.get(slot).getAsJsonObject();
                        final var item = new BedrockItem(integer(value, "id", 1), (short) integer(value, "meta", 0), (byte) integer(value, "count", 1));
                        item.setNetId(source * 1000 + slot); // Tracks the supplied concrete matcher interface, not count eligibility.
                        items.add(item);
                    }
                }
                sources.add(new NativeRecipeCounter.Source(COLLECTIONS.get(source), items));
            }
            final List<Match> matches = new ArrayList<>();
            final var recipe = new NativeRecipeCounter.Recipe() {
                @Override
                public int ingredientCount() {
                    return ingredients.size();
                }

                @Override
                public boolean emptyIngredient(final int index) {
                    final var value = ingredients.get(index).getAsJsonObject();
                    return value.has("empty") && value.get("empty").getAsBoolean();
                }

                @Override
                public boolean matchesIngredient(final int index, final BedrockItem item) {
                    final int source = item.netId() / 1000;
                    final int slot = item.netId() % 1000;
                    final var value = rawSources.get(source).getAsJsonArray().get(slot).getAsJsonObject();
                    boolean result = false;
                    for (final var candidate : value.getAsJsonArray("matches")) {
                        result |= candidate.getAsInt() == index;
                    }
                    matches.add(new Match(index, source, slot, result));
                    return result;
                }
            };
            final var actual = NativeRecipeCounter.count(recipe, sources, item -> {
                final var key = registry.recipeKey(item, null);
                return key != null ? key.descriptorHash() : 0;
            });
            final List<List<NativeRecipeCounter.IngredientCount>> rounds = new ArrayList<>();
            for (final var batch : row.getAsJsonArray("batches")) {
                final List<NativeRecipeCounter.IngredientCount> round = new ArrayList<>();
                for (final var ingredient : batch.getAsJsonArray()) {
                    final var value = ingredient.getAsJsonObject();
                    final List<NativeRecipeCounter.Location> locations = new ArrayList<>();
                    for (final var ref : value.getAsJsonArray("sources")) {
                        final var location = ref.getAsJsonObject();
                        locations.add(new NativeRecipeCounter.Location(COLLECTIONS.get(NAMES.indexOf(location.get("collection").getAsString())), location.get("slot").getAsInt()));
                    }
                    round.add(new NativeRecipeCounter.IngredientCount(value.get("amount").getAsInt(), locations));
                }
                rounds.add(round);
            }
            assertEquals(new NativeRecipeCounter.Result(row.get("count").getAsInt(), rounds), actual, row::toString);
            final List<Match> expectedMatches = new ArrayList<>();
            for (final var match : row.getAsJsonArray("matches")) {
                final var value = match.getAsJsonObject();
                expectedMatches.add(new Match(value.get("ingredient").getAsInt(), value.getAsJsonArray("source").get(0).getAsInt(),
                        value.getAsJsonArray("source").get(1).getAsInt(), value.get("result").getAsBoolean()));
            }
            assertEquals(expectedMatches, matches, row::toString);
        }
        return cases.size();
    }

    private static int integer(final JsonObject value, final String name, final int fallback) {
        return value.has(name) ? value.get(name).getAsInt() : fallback;
    }

    private record Match(int ingredient, int source, int slot, boolean result) { }

}
