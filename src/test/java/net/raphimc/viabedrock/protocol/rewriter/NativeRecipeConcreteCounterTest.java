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
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.NativeRecipeCounter;
import net.raphimc.viabedrock.api.model.container.NativeRecipeDescriptor;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.NativeRecipeRegistry;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ShapedRecipe;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeRecipeConcreteCounterTest {

    private static final List<ContainerEnumName> COLLECTIONS = List.of(ContainerEnumName.CraftingInputContainer,
            ContainerEnumName.HotbarContainer, ContainerEnumName.InventoryContainer, ContainerEnumName.CursorContainer);
    private static final List<String> NAMES = List.of("crafting_input_items", "hotbar_items", "inventory_items", "cursor_items");

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_CONCRETE_RECIPE_COUNTER", matches = ".+")
    void matchesPacketCreatedNativeRecipesWithoutSuppliedMatcherAnswers() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_CONCRETE_RECIPE_COUNTER")))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final var registry = registry(fixture);
        final var user = mock(UserConnection.class, withSettings().stubOnly());
        final var blocks = mock(BlockStateRewriter.class, withSettings().stubOnly());
        final var items = mock(ItemRewriter.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).stubOnly());
        field(items, ItemRewriter.class, "registry", registry);
        doReturn(user).when(items).user();
        when(user.get(ItemRewriter.class)).thenReturn(items);
        when(user.get(BlockStateRewriter.class)).thenReturn(blocks);
        when(user.getProtocolInfo()).thenReturn(new ProtocolInfoImpl());
        doReturn(new ArrayType<>(new BedrockRecipeResultType(0, items::createRecipeResult), BedrockTypes.UNSIGNED_VAR_INT))
                .when(items).recipeResultArrayType();
        final var inventory = mock(InventoryTracker.class, withSettings().stubOnly());
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var owner = mock(Container.class, withSettings().stubOnly());
        final var context = new NativeRecipeRegistry(registry, blocks);
        final var rows = fixture.getAsJsonArray("concreteCounterControls");
        assertFalse(rows.isEmpty());
        for (final var entry : rows) {
            final var row = entry.getAsJsonObject();
            final var input = row.getAsJsonObject("input");
            final var buffer = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("wire").getAsString()));
            try {
                final var data = CraftingDataReader.read(new PacketWrapperImpl(0, buffer, user));
                assertEquals(row.get("consumed").getAsInt(), buffer.readerIndex());
                assertFalse(buffer.isReadable());
                assertTrue(row.get("registered").getAsBoolean());
                final var recipe = assertInstanceOf(ShapedRecipe.class, data.recipes().getFirst().recipe());
                assertEquals(row.get("priority").getAsInt(), recipe.getPriority());
                assertEquals(input.get("width").getAsInt(), recipe.getWidth());
                assertEquals(input.get("height").getAsInt(), recipe.getHeight());
                final List<NativeRecipeDescriptor> ingredients = new ArrayList<>();
                for (int index = 0; index < recipe.getIngredients().size(); index++) {
                    final var descriptor = recipe.getIngredients().get(index);
                    if (descriptor instanceof ItemDescriptor.ItemNameDescriptor name) {
                        assertEquals(row.getAsJsonArray("amounts").get(index).getAsInt(), name.amount());
                        ingredients.add(new NativeRecipeDescriptor.Deferred(name.fullName(), name.auxValue()));
                    } else {
                        assertInstanceOf(ItemDescriptor.InvalidDescriptor.class, descriptor);
                        ingredients.add(NativeRecipeDescriptor.Empty.INSTANCE);
                    }
                    assertEquals(row.getAsJsonArray("emptyIngredients").get(index).getAsBoolean(),
                            ingredients.get(index).isEmpty(context));
                }
                if (!row.get("counted").getAsBoolean()) {
                    assertTrue(ingredients.stream().allMatch(ingredient -> ingredient.isEmpty(context)));
                    continue;
                }
                final List<NativeRecipeCounter.Source> sources = new ArrayList<>();
                final var rawSources = input.getAsJsonArray("sources");
                for (int source = 0; source < rawSources.size(); source++) {
                    final List<BedrockItem> stacks = new ArrayList<>();
                    for (final var count : rawSources.get(source).getAsJsonArray()) {
                        stacks.add(items.createDefinitionItem(registry.definition("minecraft:apple"), 0, count.getAsInt()));
                    }
                    sources.add(new NativeRecipeCounter.Source(COLLECTIONS.get(source), stacks));
                }
                when(inventory.craftingSources(owner, true)).thenReturn(sources);
                // Ingredient quantity is retained by the wire codec. Availability counts
                // descriptor positions, independently of placement quantities.
                final var actual = items.countResolvedRecipeInputs(ingredients, context, owner, true);
                assertEquals(expected(row), actual, row::toString);
            } finally {
                buffer.release();
            }
        }
    }

    private static NativeRecipeCounter.Result expected(final JsonObject row) {
        final List<List<NativeRecipeCounter.IngredientCount>> rounds = new ArrayList<>();
        for (final var batch : row.getAsJsonArray("batches")) {
            final List<NativeRecipeCounter.IngredientCount> round = new ArrayList<>();
            for (final var ingredient : batch.getAsJsonArray()) {
                final var value = ingredient.getAsJsonObject();
                final List<NativeRecipeCounter.Location> sources = new ArrayList<>();
                for (final var ref : value.getAsJsonArray("sources")) {
                    final var location = ref.getAsJsonObject();
                    sources.add(new NativeRecipeCounter.Location(COLLECTIONS.get(NAMES.indexOf(
                            location.get("collection").getAsString())), location.get("slot").getAsInt()));
                }
                round.add(new NativeRecipeCounter.IngredientCount(value.get("amount").getAsInt(), sources));
            }
            rounds.add(round);
        }
        return new NativeRecipeCounter.Result(row.get("count").getAsInt(), rounds);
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
