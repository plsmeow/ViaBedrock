/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameRulesStorage;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.Recipe;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.model.recipe.SmithingRecipe;
import net.raphimc.viabedrock.protocol.storage.CraftingDataStorage;
import net.raphimc.viabedrock.protocol.storage.CraftingDataTracker;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RegisteredPlayerRecipeAvailabilityTest {

    private static final int IDENTIFIER_BASE = 30000;

    @Test
    void emptyRegisteredTemplatesDoNotAbortAvailabilityOrReadRetiredSources() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        final var output = item(1);
        final var placeholders = List.of(recipe(RecipeType.SHAPELESS, 1, 0, 0, List.of()),
                recipe(RecipeType.SHAPED, 2, 1, 1, List.of(new ItemDescriptor.InvalidDescriptor())));
        tracker.updateCraftingDataList(placeholders, true);
        assertEquals(3, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner(), false, true));
        assertEquals(3, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner().copy(), false, true));
        assertEquals(2, tracker.playerRecipeAvailability(output, output, context.owner().copy(), false, true));
        tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPED, 3, 1, 1, List.of(name(1, 1)))), false);
        context.inventory().getInventoryContainer().setItem(9, output.copy());
        assertEquals(1, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner(), false, true));
        assertEquals(0, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner(), true, true));
    }

    @Test
    void retainedOwnersKeepFirstNameResolutionAndTagAdmission() throws Exception {
        for (final ItemDescriptor late : List.of(new ItemDescriptor.ItemNameDescriptor("test:late", 0),
                new ItemDescriptor.ItemTagDescriptor("test:late"))) {
            final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
            final var tracker = new CraftingDataTracker(context.items().user());
            final var ingredients = List.of(name(1, 1), late);
            final var original = recipe(RecipeType.SHAPED, 1, 2, 1, ingredients);
            tracker.updateCraftingDataList(List.of(original), true);
            context.inventory().getInventoryContainer().setItem(9, item(1));
            assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));

            final var components = new CompoundTag();
            components.put("item_tags", new ListTag<>(List.of(new StringTag("test:late"))));
            final var data = new CompoundTag();
            data.put("components", components);
            final var registry = new ItemRegistry(new ItemEntry[]{
                new ItemEntry("test:ordinary_1", IDENTIFIER_BASE + 1, false, ItemVersion.Legacy, null),
                new ItemEntry("test:late", IDENTIFIER_BASE + 2, true, ItemVersion.DataDriven, data)
            });
            final var field = ItemRewriter.class.getDeclaredField("registry");
            field.setAccessible(true);
            field.set(context.items(), registry);
            tracker.updateCraftingDataList(List.of(original), false);
            assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
            tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPED, 2, 2, 1, ingredients)), true);
            assertEquals(2, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
            context.inventory().getInventoryContainer().setItem(10, item(2));
            assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        }
    }

    @Test
    void countsPositionsAndRetainsFirstSourceEligibility() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPED, 1, 2, 1, List.of(name(1, 64), name(1, 0)))), true);
        final var source = item(1);
        context.inventory().getInventoryContainer().setItem(9, source);
        assertEquals(2, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        source.setAmount(2);
        context.inventory().getInventoryContainer().setItem(9, source);
        assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        final var tag = new CompoundTag();
        tag.put("ench", new ListTag<>(CompoundTag.class));
        source.setTag(tag);
        context.inventory().getInventoryContainer().setItem(9, source);
        assertEquals(3, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        context.inventory().getHudContainer().setItem(0, new BedrockItem(IDENTIFIER_BASE + 1, (short) 0, (byte) 2));
        assertEquals(3, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, false));
        assertEquals(3, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        context.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
        assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
    }

    @Test
    void skipsCandidateLookupForInvalidOutputAndSourceCaptureForSkippedRecipes() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var tracker = new CraftingDataTracker(context.items().user());
        final var output = item(1);
        assertEquals(3, tracker.playerRecipeAvailability(BedrockItem.empty(), output, (Container) null, false, true));
        assertEquals(3, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner().copy(), false, true));
        tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPED, 1, 3, 1,
                List.of(name(1, 1), new ItemDescriptor.InvalidDescriptor(), new ItemDescriptor.InvalidDescriptor()))), true);
        assertEquals(3, tracker.playerRecipeAvailability(output, BedrockItem.empty(), context.owner().copy(), false, true));
        assertEquals(2, tracker.playerRecipeAvailability(output, output, context.owner().copy(), false, true));
        tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPED, 2, 1, 1, List.of(name(1, 1)))), true);
        assertThrows(IllegalStateException.class, () -> tracker.playerRecipeAvailability(
                output, BedrockItem.empty(), context.owner().copy(), false, true));
    }

    @Test
    void readsChangingWorkbenchContextsBeforeCountingRegisteredRecipes() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(true, IDENTIFIER_BASE);
        final var user = context.items().user();
        final var tracker = new CraftingDataTracker(user);
        final var chunks = mock(ChunkTracker.class);
        when(user.get(ChunkTracker.class)).thenReturn(chunks);
        final var position = new BlockPosition(10, 64, -3);
        final var owner = new CraftingTableContainer(user, (byte) 6, null, position);
        context.inventory().setCurrentContainerClosed(false);
        context.inventory().setCurrentContainer(owner);
        final var custom = new CompoundTag();
        custom.put("crafting_tags", new ListTag<>(List.of(new StringTag("test:custom"))));
        final var customComponents = new CompoundTag();
        customComponents.put("minecraft:crafting_table", custom);
        final var emptyComponents = new CompoundTag();
        emptyComponents.put("minecraft:crafting_table", new CompoundTag());
        final var blocks = user.get(BlockStateRewriter.class);
        when(blocks.blockComponents(7)).thenReturn(customComponents);
        when(blocks.blockComponents(8)).thenReturn(emptyComponents);
        final var customRecipe = new CraftingDataStorage(RecipeType.SHAPELESS, 2,
                new ShapelessRecipe("test:custom", new UUID(0, 2), "test:custom", 0,
                        List.of(name(2, 1)), List.of(item(1))), true);
        tracker.updateCraftingDataList(List.of(recipe(RecipeType.SHAPELESS, 1, 1, 1, List.of(name(1, 1))), customRecipe), true);
        context.inventory().getInventoryContainer().setItem(9, item(1));
        when(chunks.getBlockState(position)).thenReturn(7);
        assertEquals(3, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), owner, false, true));
        context.inventory().getInventoryContainer().setItem(10, item(2));
        assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), owner, false, true));
        when(chunks.getBlockState(position)).thenReturn(8);
        assertEquals(3, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), owner, false, true));
        when(chunks.getBlockState(position)).thenReturn(9);
        assertEquals(1, tracker.playerRecipeAvailability(item(1), BedrockItem.empty(), owner, false, true));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RETAINED_AVAILABILITY", matches = ".+")
    void matchesOriginalConcreteFamiliesThroughRegisteredOwners() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_RETAINED_AVAILABILITY")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) throws Exception {
        final var player = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var table = PlayerRecipeAvailabilityTest.context(true, IDENTIFIER_BASE);
        final var playerTracker = new CraftingDataTracker(player.items().user());
        final var tableTracker = new CraftingDataTracker(table.items().user());
        int count = 0;
        for (final var element : fixture.getAsJsonArray("rows")) {
            final var row = element.getAsJsonObject();
            final boolean workbench = row.get("workbench").getAsBoolean();
            final var context = workbench ? table : player;
            final var tracker = workbench ? tableTracker : playerTracker;
            for (int slot = 0; slot < 36; slot++) {
                context.inventory().getInventoryContainer().setItem(slot, BedrockItem.empty());
            }
            context.inventory().getHudContainer().setItem(0, BedrockItem.empty());
            for (int slot = 28; slot <= 31; slot++) {
                context.inventory().getHudContainer().setItem(slot, BedrockItem.empty());
            }
            if (workbench) {
                for (int slot = 32; slot <= 40; slot++) {
                    context.owner().setItem(slot, BedrockItem.empty());
                }
            }
            final var declaration = row.getAsJsonObject("recipe");
            final List<ItemDescriptor> ingredients = new ArrayList<>();
            for (final var input : declaration.getAsJsonArray("ingredients")) {
                final var descriptor = input.getAsJsonObject();
                ingredients.add(descriptor.has("empty") && descriptor.get("empty").getAsBoolean()
                        ? new ItemDescriptor.InvalidDescriptor() : name(descriptor.get("id").getAsInt(), 1));
            }
            tracker.updateCraftingDataList(List.of(recipe(RecipeType.getByValue(declaration.get("family").getAsInt()),
                    1, declaration.get("width").getAsInt(), declaration.get("height").getAsInt(), ingredients)), true);
            final var sources = row.getAsJsonArray("sources");
            for (int collection = 0; collection < sources.size(); collection++) {
                final var slots = sources.get(collection).getAsJsonArray();
                for (int slot = 0; slot < slots.size(); slot++) {
                    final var item = item(slots.get(slot).getAsJsonObject());
                    switch (collection) {
                        case 0 -> {
                            if (workbench) {
                                context.owner().setItem(32 + slot, item);
                            } else {
                                context.inventory().getHudContainer().setItem(28 + slot, item);
                            }
                        }
                        case 1 -> context.inventory().getInventoryContainer().setItem(slot, item);
                        case 2 -> context.inventory().getInventoryContainer().setItem(9 + slot, item);
                        case 3 -> context.inventory().getHudContainer().setItem(0, item);
                        default -> throw new AssertionError("Unexpected fixture collection");
                    }
                }
            }
            assertEquals(row.get("state").getAsInt(), tracker.playerRecipeAvailability(item(row.getAsJsonObject("query")),
                    item(row.getAsJsonObject("selected")), context.owner(), row.get("filtering").getAsBoolean(),
                    row.get("includeCursor").getAsBoolean()), row::toString);
            clearInvocations(context.items(), context.items().user(), context.items().user().get(InventoryRequestTracker.class),
                    context.items().user().get(BlockStateRewriter.class));
            count++;
        }
        assertTrue(count > 0);
        return count;
    }

    @Test
    void categoriesReadCurrentAbilitiesUnlocksAndEveryCandidateGridRequirement() throws Exception {
        final var context = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var user = context.items().user();
        final var tracker = new CraftingDataTracker(user);
        final var abilities = playerAbilities(context);
        final var rules = mock(GameRulesStorage.class);
        when(user.get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        final var small = recipe(RecipeType.SHAPED, 1, 2, 1, List.of(name(1, 1), name(2, 1)));
        final var large = recipe(RecipeType.SHAPED, 2, 3, 1,
                List.of(name(1, 1), name(2, 1), new ItemDescriptor.InvalidDescriptor()));
        tracker.updateCraftingDataList(List.of(new CraftingDataStorage(small.type(), small.networkId(), small.recipe(), false),
                new CraftingDataStorage(large.type(), large.networkId(), large.recipe(), false)), true);
        context.inventory().getInventoryContainer().setItem(9, item(1));
        context.inventory().getInventoryContainer().setItem(10, item(2));
        assertEquals(3, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner().copy(), true, true));
        tracker.updateUnlockedRecipes(2, List.of("test:recipe_1"));
        assertEquals(3, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        assertEquals(0, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner(), true, true));
        abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, true);
        tracker.updateUnlockedRecipes(4, List.of());
        assertEquals(1, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        context.inventory().getInventoryContainer().setItem(9, BedrockItem.empty());
        context.inventory().getInventoryContainer().setItem(10, BedrockItem.empty());
        assertEquals(2, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner(), false, true));
        assertEquals(3, tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(), context.owner(), true, true));
        abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, false);
        when(rules.getGameRule("recipesUnlock")).thenReturn(false);
        // The disabled rule skips context production and the invalid output skips source capture.
        assertEquals(3, tracker.playerRecipeCategoryAvailability(BedrockItem.empty(), item(1), (Container) null, true, true));
        tracker.updateCraftingDataList(List.of(), true);
        assertEquals(3, tracker.playerRecipeCategoryAvailability(item(1), item(1), context.owner(), false, true));
        abilities.getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Instabuild, true);
        assertEquals(2, tracker.playerRecipeCategoryAvailability(item(1), item(1), context.owner(), false, true));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_PLAYER_CATEGORIES", matches = ".+")
    void matchesCategoriesStoredByOriginalInstaller() throws Exception {
        try (var input = Files.newBufferedReader(Path.of(System.getenv("STACKANVIL_NATIVE_PLAYER_CATEGORIES")), StandardCharsets.UTF_8)) {
            verifyCategories(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verifyCategories(final JsonObject fixture) throws Exception {
        final var player = PlayerRecipeAvailabilityTest.context(false, IDENTIFIER_BASE);
        final var table = PlayerRecipeAvailabilityTest.context(true, IDENTIFIER_BASE);
        final var playerAbilities = playerAbilities(player);
        final var tableAbilities = playerAbilities(table);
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
                            ? new ItemDescriptor.InvalidDescriptor() : name(descriptor.get("id").getAsInt(), 1));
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
                context.inventory().getInventoryContainer().setItem(slot++, item(input.getAsJsonObject()));
            }
            assertEquals(row.get("state").getAsInt(), tracker.playerRecipeCategoryAvailability(item(1), BedrockItem.empty(),
                    context.owner(), row.get("filtering").getAsBoolean(), true), row::toString);
            clearInvocations(context.items(), context.items().user(), context.items().user().get(InventoryRequestTracker.class),
                    context.items().user().get(BlockStateRewriter.class));
            count++;
        }
        assertTrue(count > 0);
        return count;
    }

    static PlayerAbilities playerAbilities(final PlayerRecipeAvailabilityTest.Context context) {
        final var entities = mock(EntityTracker.class);
        final var player = mock(ClientPlayerEntity.class);
        final var abilities = new PlayerAbilities(1, (byte) 0, (byte) 0);
        when(context.items().user().get(EntityTracker.class)).thenReturn(entities);
        when(entities.getClientPlayer()).thenReturn(player);
        when(player.abilities()).thenReturn(abilities);
        return abilities;
    }

    private static ItemDescriptor name(final int id, final int amount) {
        return new ItemDescriptor.ItemNameDescriptor("test:ordinary_" + id, 0, amount);
    }

    private static CraftingDataStorage recipe(final RecipeType type, final int id, final int width,
                                              final int height, final List<ItemDescriptor> ingredients) {
        final String name = "test:recipe_" + id;
        final Recipe recipe = switch (type) {
            case SHAPED, SHAPED_CHEMISTRY -> new ShapedRecipe(name, new UUID(0, id), "crafting_table", 0,
                    width, height, ingredients, List.of(item(1)), false);
            case SMITHING_TRANSFORM -> new SmithingRecipe(name, new UUID(0, id), "crafting_table", 0,
                    ingredients.get(0), ingredients.get(1), ingredients.get(2), item(1));
            default -> new ShapelessRecipe(name, new UUID(0, id), "crafting_table", 0, ingredients, List.of(item(1)));
        };
        return new CraftingDataStorage(type, id, recipe, true);
    }

    private static BedrockItem item(final int id) {
        return id == 0 ? BedrockItem.empty() : new BedrockItem(IDENTIFIER_BASE + id);
    }

    private static BedrockItem item(final JsonObject value) {
        final var item = item(value.get("id").getAsInt());
        if (!item.isEmpty() && value.has("count")) {
            item.setAmount(value.get("count").getAsInt());
        }
        return item;
    }

}
