/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import net.raphimc.viabedrock.api.io.NbtUtf8;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegisteredPlayerRecipeSearchTest {

    private static final int IDENTIFIER_BASE = 30000;

    @Test
    void retainsInstalledModeAndReadsCurrentUnlockAndCountState() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        final var abilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(context);
        final var layer = abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
        final var rules = mock(GameRulesStorage.class);
        when(context.items().user().get(GameRulesStorage.class)).thenReturn(rules);
        tracker.updateCraftingDataList(List.of(recipe(1, 1, List.of(name(1)))), true);
        context.inventory().getInventoryContainer().setItem(9, item(1));
        final var word = tracker.playerRecipeSearch("on");
        layer.setAbility(AbilitiesIndex.Instabuild, true);
        assertEquals(3, word.availability(item(1), BedrockItem.empty(), context.owner(), false, true, () -> bytes("stone"), () -> bytes("")));
        assertThrows(IllegalStateException.class, () -> word.availability(item(1), BedrockItem.empty(), context.owner().copy(),
                false, true, () -> bytes("stone"), () -> bytes("")));
        final var substring = tracker.playerRecipeSearch("on");
        assertEquals(1, substring.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> fail("Unexpected secondary description")));
        layer.setAbility(AbilitiesIndex.Instabuild, false);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        when(rules.getGameRule("doLimitedCrafting")).thenReturn(true);
        assertEquals(1, substring.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> fail("Unexpected secondary description")));
        final var locked = tracker.playerRecipeSearch("sto");
        assertEquals(3, locked.availability(item(1), BedrockItem.empty(), context.owner().copy(), false, true,
                () -> fail("Unexpected locked name"), () -> fail("Unexpected locked description")));
        when(rules.getGameRule("doLimitedCrafting")).thenReturn(false);
        tracker.updateUnlockedRecipes(2, List.of("test:recipe_1"));
        assertEquals(0, locked.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> fail("Unexpected secondary description")));
        // The native matching branch asks for unlock state again after name production.
        assertEquals(1, locked.availability(item(1), BedrockItem.empty(), context.owner(), false, true, () -> {
            tracker.updateUnlockedRecipes(4, List.of());
            return bytes("stone");
        }, () -> fail("Unexpected secondary description")));
        when(rules.getGameRule("recipesUnlock")).thenReturn(false);
        assertEquals(2, locked.availability(item(1), BedrockItem.empty(), context.owner(), false, true, () -> {
            context.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
            return bytes("stone");
        }, () -> fail("Unexpected secondary description")));
        layer.setAbility(AbilitiesIndex.Instabuild, true);
        final var empty = tracker.playerRecipeSearch("\0ignored");
        assertEquals(2, empty.availability(BedrockItem.empty(), BedrockItem.empty(), (Container) null, false, true,
                () -> fail("Unexpected empty-query name"), () -> fail("Unexpected empty-query description")));
    }

    @Test
    void queryEditsPreserveInstalledModeUntilExplicitReinstallation() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        final var abilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(context);
        final var layer = abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
        tracker.updateCraftingDataList(List.of(recipe(1, 1, List.of(name(1)))), true);
        context.inventory().getInventoryContainer().setItem(9, item(1));
        final var search = tracker.playerRecipeSearch("sto");
        layer.setAbility(AbilitiesIndex.Instabuild, true);
        search.updateQuery("on");
        assertEquals(3, search.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> bytes("other")));
        search.updateQuery(bytes("oth"));
        assertEquals(0, search.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> bytes("other")));
        search.updateQuery("\0ignored");
        assertEquals(1, search.availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> fail("Unexpected empty-query name"), () -> fail("Unexpected empty-query description")));
        assertEquals(1, tracker.playerRecipeSearch("on").availability(item(1), BedrockItem.empty(), context.owner(), false, true,
                () -> bytes("stone"), () -> bytes("other")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RETAINED_QUERY", matches = ".+")
    void matchesOriginalRetainedQueryAndReinstallationControls() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_RETAINED_QUERY")))), StandardCharsets.UTF_8)) {
            verifyRetainedQuery(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verifyRetainedQuery(final JsonObject fixture) throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        final var abilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(context);
        final var layer = abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base);
        tracker.updateCraftingDataList(List.of(recipe(1, 2, List.of(name(1), name(2)))), true);
        context.inventory().getInventoryContainer().setItem(9, item(1));
        context.inventory().getInventoryContainer().setItem(10, item(2));
        final var rules = mock(GameRulesStorage.class);
        when(context.items().user().get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        tracker.updateUnlockedRecipes(1, List.of("test:recipe_1"));
        int count = 0;
        for (final var value : fixture.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            layer.setAbility(AbilitiesIndex.Instabuild, row.get("installed").getAsBoolean());
            var search = tracker.playerRecipeSearch("initial");
            layer.setAbility(AbilitiesIndex.Instabuild, row.get("current").getAsBoolean());
            final byte[] query = HexFormat.of().parseHex(row.get("query").getAsString());
            final boolean stringQuery = (count >>> 1 & 1) != 0 || query.length > 0 && query[0] < 0;
            if (row.get("reinstall").getAsBoolean()) {
                search = stringQuery ? tracker.playerRecipeSearch(NbtUtf8.decode(query)) : tracker.playerRecipeSearch(query);
            } else if (!stringQuery) {
                search.updateQuery(query);
            } else {
                search.updateQuery(NbtUtf8.decode(query));
            }
            final var primary = new AtomicInteger();
            final var secondary = new AtomicInteger();
            final int state = search.availability(item(1), BedrockItem.empty(), context.owner(), row.get("filtering").getAsBoolean(), true,
                    () -> {
                        primary.incrementAndGet();
                        return HexFormat.of().parseHex(row.get("primary").getAsString());
                    }, () -> {
                        secondary.incrementAndGet();
                        return bytes("other");
                    });
            assertEquals(row.get("state").getAsInt(), state, row::toString);
            assertEquals(row.get("primaryCalls").getAsInt(), primary.get(), row::toString);
            assertEquals(row.get("secondaryCalls").getAsInt(), secondary.get(), row::toString);
            clearInvocations(context.items(), context.items().user());
            count++;
        }
        assertTrue(count > 0);
        return count;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_PLAYER_SEARCH_POLICY", matches = ".+")
    void matchesSearchCallbacksStoredByOriginalInstaller() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_PLAYER_SEARCH_POLICY")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) throws Exception {
        final var player = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var table = PlayerRecipeAvailabilityTest.context(true, IDENTIFIER_BASE);
        final var playerAbilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(player);
        final var tableAbilities = RegisteredPlayerRecipeAvailabilityTest.playerAbilities(table);
        final var playerTracker = new CraftingDataTracker(player.items().user());
        final var tableTracker = new CraftingDataTracker(table.items().user());
        int count = 0;
        for (final var element : fixture.getAsJsonArray("rows")) {
            final var row = element.getAsJsonObject();
            final boolean workbench = row.get("workbench").getAsBoolean();
            final var context = workbench ? table : player;
            final var tracker = workbench ? tableTracker : playerTracker;
            final var abilities = workbench ? tableAbilities : playerAbilities;
            abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base)
                    .setAbility(AbilitiesIndex.Instabuild, row.get("instabuild").getAsBoolean());
            final var rules = mock(GameRulesStorage.class);
            when(context.items().user().get(GameRulesStorage.class)).thenReturn(rules);
            when(rules.getGameRule("recipesUnlock")).thenReturn(true);
            when(rules.getGameRule("doLimitedCrafting")).thenReturn(row.get("limited").getAsBoolean());
            final List<CraftingDataStorage> declarations = new ArrayList<>();
            int id = 0;
            for (final var value : row.getAsJsonArray("recipes")) {
                final var declaration = value.getAsJsonObject();
                final List<ItemDescriptor> ingredients = new ArrayList<>();
                for (final var input : declaration.getAsJsonArray("ingredients")) {
                    final var descriptor = input.getAsJsonObject();
                    ingredients.add(descriptor.has("empty") && descriptor.get("empty").getAsBoolean()
                            ? new ItemDescriptor.InvalidDescriptor() : name(descriptor.get("id").getAsInt()));
                }
                final var recipe = new ShapedRecipe(declaration.get("name").getAsString(), new UUID(0, ++id), "crafting_table", 0,
                        declaration.get("width").getAsInt(), declaration.get("height").getAsInt(), ingredients, List.of(item(1)), false);
                declarations.add(new CraftingDataStorage(RecipeType.SHAPED, id, recipe, false));
            }
            tracker.updateCraftingDataList(declarations, true);
            tracker.updateUnlockedRecipes(1, row.get("unlocked").getAsBoolean()
                    ? declarations.stream().map(data -> data.recipe().getUniqueId()).toList() : List.of());
            for (int slot = 0; slot < 36; slot++) {
                context.inventory().getInventoryContainer().setItem(slot, BedrockItem.empty());
            }
            int slot = 9;
            for (final var input : row.getAsJsonArray("inputs")) {
                context.inventory().getInventoryContainer().setItem(slot++, item(input.getAsJsonObject().get("id").getAsInt()));
            }
            final var output = row.get("valid").getAsBoolean() || row.get("retainedZero").getAsBoolean() ? item(1) : BedrockItem.empty();
            if (row.get("retainedZero").getAsBoolean()) {
                output.setAmount(0);
            }
            final var primaryCalls = new AtomicInteger();
            final var secondaryCalls = new AtomicInteger();
            final var search = tracker.playerRecipeSearch(Base64.getDecoder().decode(row.get("query").getAsString()));
            if (row.has("evaluationInstabuild")) {
                abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base)
                        .setAbility(AbilitiesIndex.Instabuild, row.get("evaluationInstabuild").getAsBoolean());
            }
            final int state = search.availability(output, row.get("selected").getAsBoolean() ? item(1) : BedrockItem.empty(),
                    context.owner(), row.get("filtering").getAsBoolean(), true, () -> {
                        primaryCalls.incrementAndGet();
                        return Base64.getDecoder().decode(row.get("primary").getAsString());
                    }, () -> {
                        secondaryCalls.incrementAndGet();
                        return Base64.getDecoder().decode(row.get("secondary").getAsString());
                    });
            assertEquals(row.get("state").getAsInt(), state, row::toString);
            assertEquals(row.get("primaryCalls").getAsInt(), primaryCalls.get(), row::toString);
            assertEquals(row.get("secondaryCalls").getAsInt(), secondaryCalls.get(), row::toString);
            clearInvocations(context.items(), context.items().user(), context.items().user().get(InventoryRequestTracker.class),
                    context.items().user().get(BlockStateRewriter.class));
            count++;
        }
        assertTrue(count > 0);
        return count;
    }

    private static ItemDescriptor name(final int id) {
        return new ItemDescriptor.ItemNameDescriptor("test:ordinary_" + id, 0, 1);
    }

    private static CraftingDataStorage recipe(final int id, final int width, final List<ItemDescriptor> ingredients) {
        return new CraftingDataStorage(RecipeType.SHAPED, id, new ShapedRecipe("test:recipe_" + id, new UUID(0, id), "crafting_table", 0,
                width, 1, ingredients, List.of(item(1)), false), false);
    }

    private static BedrockItem item(final int id) {
        return id == 0 ? BedrockItem.empty() : new BedrockItem(IDENTIFIER_BASE + id);
    }

    private static byte[] bytes(final String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

}
