/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.BaseGameVersion;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.NativeRecipeRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeDescriptorCounterTest {

    private static final List<ContainerEnumName> COLLECTIONS = List.of(ContainerEnumName.CraftingInputContainer,
            ContainerEnumName.HotbarContainer, ContainerEnumName.InventoryContainer, ContainerEnumName.CursorContainer);
    private static final List<String> NAMES = List.of("crafting_input_items", "hotbar_items", "inventory_items", "cursor_items");

    @Test
    void wireTagsUseTheActiveVersionIndexBeforeMatchingOwnedTags() throws Exception {
        for (final String version : List.of("1.20.0", "1.26.50")) {
            final var context = NativeRecipeOutputIndexTest.context(new ItemRegistry(new ItemEntry[0], BaseGameVersion.parse(version)));
            final var definition = context.registry().definition("minecraft:green_harness");
            final var source = context.items().createDefinitionItem(definition, 0, 1);
            assertTrue(context.registry().tags(source).contains("minecraft:harness"));
            assertEquals(version.equals("1.26.50"), new ItemDescriptor.ItemTagDescriptor("minecraft:harness")
                    .matchesItem(context.user(), source));
        }
    }

    @Test
    void readsTagsFromTheConvertedReceiverWhenDefinitionIdsCollide() throws Exception {
        final var components = new CompoundTag();
        components.put("item_tags", new ListTag<>(List.of(new StringTag("test:custom"))));
        final var data = new CompoundTag();
        data.put("components", components);
        final var context = NativeRecipeOutputIndexTest.context(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("minecraft:apple", 257, false, ItemVersion.Legacy, null),
            new ItemEntry("test:collision", 257, true, ItemVersion.DataDriven, data)
        }));
        final var registry = new NativeRecipeRegistry(context.registry(), context.user().get(BlockStateRewriter.class));
        final var original = context.registry().definition("minecraft:apple");
        final var converted = context.registry().definition(257);
        assertNotSame(original, converted);
        assertEquals(original.id(), converted.id());
        final var source = spy(context.items().createDefinitionItem(original, 0, 1));
        // A retained source header can hold a different receiver from the current numeric owner.
        doReturn(original).when(source).definition();
        final var descriptor = NativeRecipeDescriptor.resolveMolang("q.any_tag('test:custom')");
        assertTrue(descriptor.matchesSource(source, registry, context.items()::recipeDescriptor));
        assertTrue(new ItemDescriptor.MolangDescriptor("q.any_tag('test:custom')", 13).matchesItem(context.user(), source));
        assertTrue(new ItemDescriptor.ItemTagDescriptor("test:custom").matchesItem(context.user(), source));
        assertFalse(descriptor.matchesSource(source, registry, item -> new ItemRecipeDescriptor(original, (short) 0)));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_CONVERTED_RECIPE_SOURCES", matches = ".+")
    void matchesNativeConvertedReceiversAndMolangPredicates() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_CONVERTED_RECIPE_SOURCES")))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final var context = NativeRecipeOutputIndexTest.context(NativeRecipeOutputIndexTest.registry(fixture));
        final var registry = new NativeRecipeRegistry(context.registry(), context.user().get(BlockStateRewriter.class));
        final var rows = fixture.getAsJsonArray("convertedMolangControls");
        assertEquals(6, rows.size());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var definition = context.registry().definition(row.get("source").getAsString());
            // Match the native control's borrowed header inputs, without mocking conversion or matching.
            final var source = spy(context.registry().createDefinitionItem(definition, 0, 1, (item, auxiliary) -> null));
            doReturn(definition).when(source).definition();
            final var converted = context.items().recipeDescriptor(source);
            assertEquals(row.get("selectedName").getAsString(), converted.definition().identifier(), row::toString);
            assertEquals(row.get("auxiliary").getAsShort(), converted.metadata(), row::toString);
            final String expression = row.get("expression").getAsString();
            assertEquals(row.get("matched").getAsBoolean(), new ItemDescriptor.MolangDescriptor(expression, 13)
                    .matchesItem(context.user(), source), row::toString);
            assertEquals(row.get("matched").getAsBoolean(), NativeRecipeDescriptor.resolveMolang(expression)
                    .matchesSource(source, registry, context.items()::recipeDescriptor), row::toString);
        }
    }

    @Test
    void emptyRepresentativeStillMatchesButDoesNotLimitOrdinaryIngredients() throws Exception {
        final var context = NativeRecipeOutputIndexTest.context(new ItemRegistry(new ItemEntry[]{
            new ItemEntry("test:ordinary", 30000, false, ItemVersion.Legacy, null)
        }));
        final var registry = new NativeRecipeRegistry(context.registry(), context.user().get(BlockStateRewriter.class));
        final var source = context.items().createDefinitionItem(context.registry().definition(30000), 0, 7);
        final var descriptor = NativeRecipeDescriptor.resolveMolang("1");
        assertInstanceOf(NativeRecipeDescriptor.Molang.class, descriptor);
        assertTrue(descriptor.isEmpty(registry));
        assertTrue(descriptor.matchesSource(source, registry, context.items()::recipeDescriptor));
        assertFalse(descriptor.matchesSource(BedrockItem.empty(), registry, context.items()::recipeDescriptor));
        assertSame(NativeRecipeDescriptor.Empty.INSTANCE, NativeRecipeDescriptor.resolveMolang("q.is_alive"));
        final var ingredients = List.of(NativeRecipeDescriptor.resolveName("test:ordinary", 32767, registry), descriptor);
        final var tracker = mock(InventoryTracker.class);
        when(context.user().get(InventoryTracker.class)).thenReturn(tracker);
        when(tracker.craftingSources(null, false)).thenReturn(List.of(new NativeRecipeCounter.Source(COLLECTIONS.get(2), List.of(source))));
        assertEquals(7, context.items().countResolvedRecipeInputs(ingredients, registry, null, false).count());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_MIXED_DESCRIPTOR_COUNTER", matches = ".+")
    void matchesAllPacketCreatedNativeDescriptorsAndEveryCounterRound() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_MIXED_DESCRIPTOR_COUNTER")))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final var context = NativeRecipeOutputIndexTest.context(NativeRecipeOutputIndexTest.registry(fixture));
        final var registry = new NativeRecipeRegistry(context.registry(), context.user().get(BlockStateRewriter.class));
        final var recipes = new CraftingDataTracker(context.user());
        final var tracker = mock(InventoryTracker.class);
        when(context.user().get(InventoryTracker.class)).thenReturn(tracker);
        int cases = 0;
        for (final var entry : fixture.getAsJsonArray("mixedCounterControls")) {
            final var row = entry.getAsJsonObject();
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, context.user()));
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
                assertFalse(buffer.isReadable());
                assertInstanceOf(ShapedRecipe.class, data.recipes().getFirst().recipe());
                recipes.updateCraftingDataList(data.recipes(), data.clearRecipes());
                final List<NativeRecipeDescriptor> ingredients = recipes.recipeIngredients(data.recipes().getFirst());
                for (int index = 0; index < ingredients.size(); index++) {
                    assertEquals(row.getAsJsonArray("emptyIngredients").get(index).getAsBoolean(), ingredients.get(index).isEmpty(registry));
                }
                for (final var candidate : row.getAsJsonArray("matches")) {
                    final var expected = candidate.getAsJsonObject();
                    final var source = context.items().createDefinitionItem(context.registry().definition(expected.get("name").getAsString()), 0, 1);
                    for (int index = 0; index < ingredients.size(); index++) {
                        assertEquals(expected.getAsJsonArray("ingredients").get(index).getAsBoolean(),
                                ingredients.get(index).matchesSource(source, registry, context.items()::recipeDescriptor), row::toString);
                    }
                }
                final List<NativeRecipeCounter.Source> sources = new ArrayList<>();
                final var declaredSources = row.getAsJsonObject("input").getAsJsonArray("sources");
                for (int index = 0; index < declaredSources.size(); index++) {
                    final List<BedrockItem> stacks = new ArrayList<>();
                    for (final var stack : declaredSources.get(index).getAsJsonArray()) {
                        final var value = stack.getAsJsonObject();
                        stacks.add(context.items().createDefinitionItem(context.registry().definition(value.get("name").getAsString()),
                                0, value.get("amount").getAsInt()));
                    }
                    sources.add(new NativeRecipeCounter.Source(COLLECTIONS.get(index), stacks));
                }
                when(tracker.craftingSources(null, false)).thenReturn(sources);
                assertEquals(expected(row), context.items().countResolvedRecipeInputs(ingredients, registry, null, false), row::toString);
                cases++;
            } finally {
                buffer.release();
            }
        }
        assertEquals(608, cases);
    }

    private static NativeRecipeCounter.Result expected(final JsonObject row) {
        final List<List<NativeRecipeCounter.IngredientCount>> rounds = new ArrayList<>();
        for (final var batch : row.getAsJsonArray("batches")) {
            final List<NativeRecipeCounter.IngredientCount> inputs = new ArrayList<>();
            for (final var ingredient : batch.getAsJsonArray()) {
                final var value = ingredient.getAsJsonObject();
                final List<NativeRecipeCounter.Location> locations = new ArrayList<>();
                for (final var reference : value.getAsJsonArray("sources")) {
                    final var location = reference.getAsJsonObject();
                    locations.add(new NativeRecipeCounter.Location(COLLECTIONS.get(NAMES.indexOf(location.get("collection").getAsString())),
                            location.get("slot").getAsInt()));
                }
                inputs.add(new NativeRecipeCounter.IngredientCount(value.get("amount").getAsInt(), locations));
            }
            rounds.add(inputs);
        }
        return new NativeRecipeCounter.Result(row.get("count").getAsInt(), rounds);
    }

}
