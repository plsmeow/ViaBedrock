/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.RecipeType;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemPrimarySearchTest {

    @Test
    void bindsRawCustomNameBytesAndSkipsPrimaryForEmptyQueries() throws Exception {
        final var context = context(ItemPrimaryNameTest.context(ItemPrimaryNameTest.registry("ordinary", null), java.util.Map.of()));
        final var output = new BedrockItem(30001);
        final var display = new CompoundTag();
        final byte[] raw = {(byte) 0xFF, 'b', 'a', 'd'};
        display.putString("Name", NbtUtf8.decode(raw));
        final var data = new CompoundTag();
        data.put("display", display);
        output.setTag(data);
        register(context, output);
        clearInvocations(context.names().items(), context.names().user());
        assertEquals(0, context.tracker().playerRecipeSearch(raw).availability(output, BedrockItem.empty(),
                context.inventory().getInventoryContainer(), false, true, () -> fail("Unexpected secondary description")));
        verify(context.names().items()).itemPrimaryName(output);
        verify(context.names().user(), never()).get(ResourcePackStorage.class);
        clearInvocations(context.names().items(), context.names().user());
        assertEquals(1, context.tracker().playerRecipeSearch("\0ignored").availability(output, BedrockItem.empty(),
                context.inventory().getInventoryContainer(), false, true, () -> fail("Unexpected secondary description")));
        verify(context.names().items(), never()).itemPrimaryName(any());
        verify(context.names().user(), never()).get(ResourcePackStorage.class);
    }

    @Test
    void bindsSecondaryDescriptionsAndReadsLiveRawGameType() throws Exception {
        final var context = context(ItemPrimaryNameTest.context(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("minecraft:suspicious_stew", 30001, false, ItemVersion.None, null),
            new ItemEntry("minecraft:probe_input", 30002, false, ItemVersion.Legacy, null)
        }), java.util.Map.of("potion.nightVision", "Night Sight")));
        final var player = context.names().user().get(EntityTracker.class).getClientPlayer();
        when(player.gameType()).thenReturn(GameType.Survival);
        final var output = new BedrockItem(30001);
        final var display = new CompoundTag();
        display.putString("Name", "Plain");
        final var data = new CompoundTag();
        data.put("display", display);
        output.setTag(data);
        register(context, output);
        final var query = context.tracker().playerRecipeSearch("night");
        final var owner = context.inventory().getInventoryContainer();
        assertEquals(3, query.availability(output, BedrockItem.empty(), owner, false, true));
        when(player.gameType()).thenReturn(GameType.Creative);
        assertEquals(0, query.availability(output, BedrockItem.empty(), owner, false, true));
        clearInvocations(context.names().items());
        assertEquals(0, context.tracker().playerRecipeSearch("plain").availability(output, BedrockItem.empty(), owner, false, true));
        verify(context.names().items(), never()).itemSecondaryDescription(any());
        clearInvocations(context.names().items());
        context.tracker().playerRecipeSearch("").availability(output, BedrockItem.empty(), owner, false, true);
        verify(context.names().items(), never()).itemPrimaryName(any());
        verify(context.names().items(), never()).itemSecondaryDescription(any());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_PRIMARY_SEARCH_TEXT", matches = ".+")
    void matchesOriginalSearchUsingBoundPrimaryProduction() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_PRIMARY_SEARCH_TEXT")))), StandardCharsets.UTF_8)) {
            verifySearch(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verifySearch(final JsonObject fixture) throws Exception {
        final var contexts = new HashMap<String, Context>();
        final var translations = ItemPrimaryNameTest.translations(fixture);
        int count = 0;
        for (final var value : fixture.getAsJsonArray("rows")) {
            final var row = value.getAsJsonObject();
            final String kind = row.get("kind").getAsString();
            final String description = row.get("description").isJsonNull() ? null : row.get("description").getAsString();
            final String identity = kind + ':' + description;
            Context context = contexts.get(identity);
            if (context == null) {
                context = context(ItemPrimaryNameTest.context(ItemPrimaryNameTest.registry(kind, description), translations));
                contexts.put(identity, context);
            }
            context.abilities().getOrCreateLayer(SerializedAbilitiesData_SerializedAbilitiesLayer.Base)
                    .setAbility(AbilitiesIndex.Instabuild, row.get("instabuild").getAsBoolean());
            final var output = ItemPrimaryNameTest.item(row);
            register(context, output);
            clearInvocations(context.names().items(), context.names().user());
            final var secondaryCalls = new AtomicInteger();
            final int state = context.tracker().playerRecipeSearch(HexFormat.of().parseHex(row.get("query").getAsString())).availability(
                    output, BedrockItem.empty(), context.inventory().getInventoryContainer(), row.get("filtering").getAsBoolean(), true, () -> {
                        secondaryCalls.incrementAndGet();
                        // These native rows execute the common description with no enchantment list.
                        return new byte[0];
                    });
            final var expected = row.getAsJsonObject("search");
            assertEquals(expected.get("state").getAsInt(), state, row::toString);
            verify(context.names().items(), times(expected.get("primaryCalls").getAsInt())).itemPrimaryName(output);
            assertEquals(expected.get("secondaryCalls").getAsInt(), secondaryCalls.get(), row::toString);
            count++;
        }
        assertTrue(count > 0);
        return count;
    }

    private static void register(final Context context, final BedrockItem output) {
        final var registered = output.copy();
        registered.setAmount(1);
        context.tracker().updateCraftingDataList(List.of(new CraftingDataStorage(RecipeType.SHAPED, 1,
                new ShapedRecipe("test:recipe_1", new UUID(0, 1), "crafting_table", 0, 1, 1,
                        List.of(new ItemDescriptor.ItemNameDescriptor("minecraft:probe_input", 0)), List.of(registered), false), false)), true);
        context.tracker().updateUnlockedRecipes(1, List.of("test:recipe_1"));
    }

    private static Context context(final ItemPrimaryNameTest.Context names) {
        final var user = names.user();
        final var inventory = new InventoryTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var requests = mock(InventoryRequestTracker.class);
        when(requests.isPredictingClick()).thenReturn(true);
        when(user.get(InventoryRequestTracker.class)).thenReturn(requests);
        inventory.setCurrentContainer(inventory.getInventoryContainer());
        inventory.getInventoryContainer().setItem(9, new BedrockItem(30002));
        when(user.get(BlockStateRewriter.class).restrictionBlocks(any())).thenReturn(Set.of());
        final var entities = mock(EntityTracker.class);
        final var player = mock(ClientPlayerEntity.class);
        final var abilities = new PlayerAbilities(1, (byte) 0, (byte) 0);
        when(user.get(EntityTracker.class)).thenReturn(entities);
        when(entities.getClientPlayer()).thenReturn(player);
        when(player.abilities()).thenReturn(abilities);
        final var rules = mock(GameRulesStorage.class);
        when(user.get(GameRulesStorage.class)).thenReturn(rules);
        when(rules.getGameRule("recipesUnlock")).thenReturn(true);
        return new Context(names, inventory, abilities, new CraftingDataTracker(user));
    }

    private record Context(ItemPrimaryNameTest.Context names, InventoryTracker inventory,
                           PlayerAbilities abilities, CraftingDataTracker tracker) { }

}
