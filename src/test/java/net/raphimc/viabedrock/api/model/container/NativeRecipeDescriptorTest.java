/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model.container;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.IntTag;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.recipe.ItemRecipeDescriptor;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.NativeItemDefinitions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import java.util.stream.IntStream;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class NativeRecipeDescriptorTest {

    @Test
    void taggedAndAliasedPreviewsPreferTheSourceFamilyWithoutRetainingSourceCounts() {
        final NativeItemDefinitions.Definition<?> oak = Mockito.mock(NativeItemDefinitions.Definition.class);
        final NativeItemDefinitions.Definition<?> birch = Mockito.mock(NativeItemDefinitions.Definition.class);
        Mockito.when(oak.identifier()).thenReturn("minecraft:oak_planks");
        Mockito.when(birch.identifier()).thenReturn("minecraft:birch_planks");
        final var registry = Mockito.mock(NativeRecipeDescriptor.Registry.class);
        Mockito.when(registry.tagMembers("test:planks")).thenReturn(new LinkedHashSet<>(List.of(birch, oak)));
        final var tag = NativeRecipeDescriptor.resolveTag("test:planks", registry);
        assertSame(oak, tag.preview(registry, "oak", 64).descriptor().definition());
        assertEquals(1, tag.preview(registry, "oak", 64).amount());
        assertSame(birch, tag.preview(registry, "missing", 64).descriptor().definition());
        Mockito.when(registry.aliasMembers("test:alias")).thenReturn(List.of("birch", "oak"));
        Mockito.doReturn(birch).when(registry).aliasMember("birch");
        Mockito.doReturn(oak).when(registry).aliasMember("oak");
        final var alias = new NativeRecipeDescriptor.ComplexAlias("test:alias", oak);
        assertSame(birch, alias.preview(registry, "birch", 64).descriptor().definition());
        final var ordinary = new NativeRecipeDescriptor.Ordinary(oak, (short) 7).preview(registry, "birch", 4);
        assertSame(oak, ordinary.descriptor().definition());
        assertEquals(7, ordinary.descriptor().metadata());
        assertEquals(4, ordinary.amount());
    }

    @Test
    void admittedTagsKeepMatchingIndependentlyOfLaterIndexEmptiness() {
        final var backing = new Registry(new JsonObject());
        final var item = backing.definitions.get(1);
        final var members = new AtomicReference<Set<NativeItemDefinitions.Definition<?>>>(Set.of(item));
        final var registry = Mockito.mock(NativeRecipeDescriptor.Registry.class);
        Mockito.when(registry.tagMembers("test:live")).thenAnswer(ignored -> members.get());
        Mockito.when(registry.tags(item)).thenReturn(List.of("test:live"));
        final var retained = NativeRecipeDescriptor.resolveTag("test:live", registry);
        assertInstanceOf(NativeRecipeDescriptor.Tag.class, retained);
        assertFalse(retained.isEmpty(registry));
        members.set(Set.of());
        assertTrue(retained.isEmpty(registry));
        assertSame(NativeRecipeDescriptor.Empty.INSTANCE, NativeRecipeDescriptor.resolveTag("test:live", registry));
        assertTrue(retained.matchesSource(new BedrockItem(1), registry, value -> new ItemRecipeDescriptor(item, (short) 0)));
        assertSame(NativeRecipeDescriptor.Empty.INSTANCE, NativeRecipeDescriptor.resolveTag("", registry));
    }

    @Test
    void airOnlyIndexKeepsAnEmptyRepresentative() {
        final var options = new JsonObject();
        options.addProperty("airId", 1);
        final var backing = new Registry(options);
        final var air = backing.definitions.get(1);
        final var registry = Mockito.mock(NativeRecipeDescriptor.Registry.class);
        Mockito.when(registry.tagMembers("test:air")).thenReturn(Set.of(air));
        Mockito.when(registry.tags(air)).thenReturn(List.of("test:air"));
        final var retained = NativeRecipeDescriptor.resolveTag("test:air", registry);
        assertInstanceOf(NativeRecipeDescriptor.Tag.class, retained);
        assertTrue(retained.isEmpty(registry));
        assertTrue(retained.matchesSource(new BedrockItem(1), registry, value -> new ItemRecipeDescriptor(air, (short) 0)));
    }

    @Test
    void aliasEmptinessAndMatchingRemainIndependentOfTheRepresentative() {
        final var options = new JsonObject();
        options.addProperty("alias", true);
        options.addProperty("aliasItem", 3);
        options.addProperty("airId", 1);
        options.add("members", JsonParser.parseString("[0,1]"));
        final var registry = new Registry(options);
        final var alias = NativeRecipeDescriptor.resolveName("test:alias", 32767, registry);
        assertEquals(registry.definitions.get(3), ((NativeRecipeDescriptor.ComplexAlias) alias).representative());
        assertTrue(alias.isEmpty(registry));
        assertTrue(alias.matchesSource(new BedrockItem(1), registry, item -> registry.items.recipeDescriptor(item, null)));
        assertFalse(alias.matchesSource(new BedrockItem(3), registry, item -> registry.items.recipeDescriptor(item, null)));
        options.add("members", JsonParser.parseString("[2]"));
        assertFalse(alias.isEmpty(registry));
        assertTrue(alias.matchesSource(new BedrockItem(2), registry, item -> registry.items.recipeDescriptor(item, null)));
        assertFalse(alias.matchesSource(new BedrockItem(1), registry, item -> registry.items.recipeDescriptor(item, null)));
    }

    @Test
    void deferredValuesResolveLazilyAndRetainTheFirstResult() {
        final var options = new JsonObject();
        options.addProperty("item", 1);
        final var registry = new Registry(options);
        final var descriptor = new NativeRecipeDescriptor.Deferred("test:item", 0);
        final var source = new BedrockItem(1);
        final var tag = new CompoundTag();
        tag.put("ench", new ListTag<>(IntTag.class));
        source.setTag(tag);
        assertFalse(descriptor.matchesSource(source, registry, item -> registry.items.recipeDescriptor(item, null)));
        assertTrue(registry.calls.isEmpty());
        source.setTag(null);
        assertTrue(descriptor.matchesSource(source, registry, item -> registry.items.recipeDescriptor(item, null)));
        options.addProperty("item", 2);
        registry.calls.clear();
        assertFalse(descriptor.isEmpty(registry));
        assertTrue(descriptor.matchesSource(source, registry, item -> registry.items.recipeDescriptor(item, null)));
        assertTrue(registry.calls.isEmpty());
        final var missing = new NativeRecipeDescriptor.Deferred("test:missing", 0);
        options.addProperty("item", 0);
        assertTrue(missing.isEmpty(registry));
        options.addProperty("item", 1);
        registry.calls.clear();
        assertTrue(missing.isEmpty(registry));
        assertTrue(registry.calls.isEmpty());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_MIXED_RECIPE_COUNTER", matches = ".+")
    void matchesNativeLazyResolutionAndRepeatedEmptinessDuringCounterRounds() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_MIXED_RECIPE_COUNTER")))), StandardCharsets.UTF_8)) {
            verifyCounter(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_DEFERRED_INGREDIENTS", matches = ".+")
    void matchesCompleteNativeNameResolutionEmptinessAndDescriptorComparisons() throws Exception {
        try (var input = new InputStreamReader(new GZIPInputStream(Files.newInputStream(
                Path.of(System.getenv("STACKANVIL_NATIVE_DEFERRED_INGREDIENTS")))), StandardCharsets.UTF_8)) {
            verify(JsonParser.parseReader(input).getAsJsonObject());
        }
    }

    static int verify(final JsonObject fixture) {
        final var rows = fixture.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            final var registry = new Registry(row.getAsJsonObject("options"));
            final var descriptor = NativeRecipeDescriptor.resolveName(row.get("inputName").getAsString(), row.get("inputAux").getAsInt(), registry);
            final String kind = switch (descriptor) {
                case NativeRecipeDescriptor.Molang _, NativeRecipeDescriptor.Tag _, NativeRecipeDescriptor.Deferred _ ->
                        throw new AssertionError("Unexpected descriptor from name resolution");
                case NativeRecipeDescriptor.Empty _ -> "empty";
                case NativeRecipeDescriptor.Ordinary _ -> "ordinary";
                case NativeRecipeDescriptor.ComplexAlias _ -> "alternate";
            };
            assertEquals(row.get("kind").getAsString(), kind, row::toString);
            assertEquals(lookups(row.getAsJsonArray("calls")), registry.calls, row::toString);
            if (descriptor instanceof NativeRecipeDescriptor.Ordinary ordinary) {
                assertEquals(row.get("id").getAsInt(), ordinary.key().identifier(), row::toString);
                assertEquals(row.get("aux").getAsShort(), ordinary.auxiliary(), row::toString);
            } else if (descriptor instanceof NativeRecipeDescriptor.ComplexAlias alias) {
                assertEquals(row.get("name").getAsString(), alias.name(), row::toString);
                assertEquals(row.get("id").isJsonNull() ? null : row.get("id").getAsInt(),
                        alias.representative() == null ? null : alias.representative().id(), row::toString);
            }
            registry.calls.clear();
            assertEquals(row.get("empty").getAsBoolean(), descriptor.isEmpty(registry), row::toString);
            assertEquals(row.has("emptyCalls") ? lookups(row.getAsJsonArray("emptyCalls")) : List.of(), registry.calls, row::toString);
            if (row.has("matches")) {
                for (final var match : row.getAsJsonArray("matches")) {
                    final var value = match.getAsJsonObject();
                    registry.calls.clear();
                    final var source = new BedrockItem(value.get("id").getAsInt(), (short) 3, (byte) 1);
                    assertEquals(value.get("matched").getAsBoolean(), descriptor.matchesSource(source, registry,
                            item -> registry.items.recipeDescriptor(item, null)), row::toString);
                    assertEquals(lookups(value.getAsJsonArray("calls")), registry.calls, row::toString);
                }
            }
        }
        return rows.size();
    }

    static int verifyCounter(final JsonObject fixture) {
        final var collections = List.of(
                ContainerEnumName.CraftingInputContainer,
                ContainerEnumName.HotbarContainer,
                ContainerEnumName.InventoryContainer,
                ContainerEnumName.CursorContainer);
        final var names = List.of("crafting_input_items", "hotbar_items", "inventory_items", "cursor_items");
        final var rows = fixture.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final var element : rows) {
            final var row = element.getAsJsonObject();
            final var registry = new Registry(row.getAsJsonObject("options"));
            final List<NativeRecipeDescriptor> ingredients = new ArrayList<>();
            for (final var input : row.getAsJsonArray("ingredients")) {
                final var value = input.getAsJsonObject();
                ingredients.add(switch (value.get("kind").getAsString()) {
                    case "empty" -> NativeRecipeDescriptor.Empty.INSTANCE;
                    case "ordinary" -> new NativeRecipeDescriptor.Ordinary(registry.definitions.get(value.get("id").getAsInt()),
                            value.has("aux") ? value.get("aux").getAsShort() : 0);
                    case "deferred" -> new NativeRecipeDescriptor.Deferred(value.get("name").getAsString(), value.get("aux").getAsInt());
                    default -> throw new AssertionError("Unsupported native ingredient type");
                });
            }
            final List<NativeRecipeCounter.Source> sources = new ArrayList<>();
            final var rawSources = row.getAsJsonArray("sources");
            for (int index = 0; index < rawSources.size(); index++) {
                final List<BedrockItem> stacks = new ArrayList<>();
                for (final var item : rawSources.get(index).getAsJsonArray()) {
                    final var value = item.getAsJsonObject();
                    stacks.add(new BedrockItem(value.get("id").getAsInt(), value.get("meta").getAsShort(), (byte) value.get("count").getAsInt()));
                }
                sources.add(new NativeRecipeCounter.Source(collections.get(index), stacks));
            }
            final var recipe = new NativeRecipeCounter.Recipe() {
                @Override
                public int ingredientCount() {
                    return ingredients.size();
                }

                @Override
                public boolean emptyIngredient(final int index) {
                    return ingredients.get(index).isEmpty(registry);
                }

                @Override
                public boolean matchesIngredient(final int index, final BedrockItem source) {
                    return ingredients.get(index).matchesSource(source, registry, item -> registry.items.recipeDescriptor(item, null));
                }
            };
            final var actual = NativeRecipeCounter.count(recipe, sources, item -> {
                final var key = registry.items.recipeKey(item, null);
                return key == null ? 0 : key.descriptorHash();
            });
            final List<List<NativeRecipeCounter.IngredientCount>> rounds = new ArrayList<>();
            for (final var batch : row.getAsJsonArray("batches")) {
                final List<NativeRecipeCounter.IngredientCount> round = new ArrayList<>();
                for (final var input : batch.getAsJsonArray()) {
                    final var value = input.getAsJsonObject();
                    final List<NativeRecipeCounter.Location> locations = new ArrayList<>();
                    for (final var location : value.getAsJsonArray("sources")) {
                        final var ref = location.getAsJsonObject();
                        locations.add(new NativeRecipeCounter.Location(collections.get(names.indexOf(ref.get("collection").getAsString())), ref.get("slot").getAsInt()));
                    }
                    round.add(new NativeRecipeCounter.IngredientCount(value.get("amount").getAsInt(), locations));
                }
                rounds.add(round);
            }
            assertEquals(new NativeRecipeCounter.Result(row.get("count").getAsInt(), rounds), actual, row::toString);
            assertEquals(lookups(row.getAsJsonArray("calls")), registry.calls, row::toString);
        }
        return rows.size();
    }

    private static List<JsonObject> lookups(final JsonArray calls) {
        return calls.asList().stream().map(value -> value.getAsJsonObject())
                .filter(value -> !value.get("kind").getAsString().equals("diagnostic")).toList();
    }

    private static final class Registry implements NativeRecipeDescriptor.Registry {
        private final JsonObject options;
        private final Map<Integer, NativeItemDefinitions.Definition<?>> definitions;
        private final ItemRegistry items;
        private final Object block = new Object();
        private final List<JsonObject> calls = new ArrayList<>();

        @Override
        public Set<NativeItemDefinitions.Definition<?>> tagMembers(final String name) {
            return this.items.tagMembers(name);
        }

        @Override
        public List<String> tags(final NativeItemDefinitions.Definition<?> item) {
            return this.items.tags(item);
        }

        private Registry(final JsonObject options) {
            this.options = options;
            final var values = new HashMap<Integer, ItemEntry>();
            for (int id = 1; id <= 4; id++) {
                values.put(id, new ItemEntry(id == this.integer("airId", 0) ? "minecraft:air" : "test:ordinary_" + id,
                        id, false, ItemVersion.Legacy, null));
            }
            this.items = new ItemRegistry(values.values().toArray(ItemEntry[]::new));
            final var definitions = new HashMap<Integer, NativeItemDefinitions.Definition<?>>();
            values.forEach((id, entry) -> definitions.put(id, this.items.definition(entry.identifier())));
            this.definitions = Map.copyOf(definitions);
        }

        @Override
        public boolean hasComplexAlias(final String name) {
            this.record("aliasTest").addProperty("name", name);
            return this.flag("alias");
        }

        @Override
        public NativeRecipeDescriptor.Lookup lookupItem(final String name, final short auxiliary) {
            final var call = this.record("nameLookup");
            call.addProperty("name", name);
            call.addProperty("aux", auxiliary);
            return new NativeRecipeDescriptor.Lookup(this.definitions.get(this.integer("item", 0)), this.integer("lookupAux", auxiliary));
        }

        @Override
        public NativeItemDefinitions.Definition<?> fallbackBlockItem(final String name) {
            this.record("blockFallback");
            return this.flag("fallback") ? this.definitions.get(this.integer("legacyId", 1)) : null;
        }

        @Override
        public boolean hasAssociatedBlock(final NativeItemDefinitions.Definition<?> item) {
            return this.flag("associated");
        }

        @Override
        public Object blockState(final NativeItemDefinitions.Definition<?> item, final short auxiliary) {
            this.record("blockState").addProperty("aux", auxiliary & 0xFFFF);
            return !this.options.has("validState") || this.flag("validState") ? this.block : null;
        }

        @Override
        public NativeItemDefinitions.Definition<?> aliasRepresentative(final String name) {
            this.record("aliasBase").addProperty("name", name);
            return this.definitions.get(this.integer("aliasItem", 0));
        }

        @Override
        public List<String> aliasMembers(final String name) {
            this.record("aliasMembers");
            return this.options.has("members") ? IntStream.range(0, this.options.getAsJsonArray("members").size())
                    .mapToObj(Integer::toString).toList() : List.of();
        }

        @Override
        public NativeItemDefinitions.Definition<?> aliasMember(final String name) {
            final int id = this.options.getAsJsonArray("members").get(Integer.parseInt(name)).getAsInt();
            this.record("memberLookup").addProperty("id", id);
            return this.definitions.get(id);
        }

        private boolean flag(final String name) {
            return this.options.has(name) && this.options.get(name).getAsBoolean();
        }

        private int integer(final String name, final int fallback) {
            return this.options.has(name) ? this.options.get(name).getAsInt() : fallback;
        }

        private JsonObject record(final String kind) {
            final var result = new JsonObject();
            result.addProperty("kind", kind);
            this.calls.add(result);
            return result;
        }
    }

}
