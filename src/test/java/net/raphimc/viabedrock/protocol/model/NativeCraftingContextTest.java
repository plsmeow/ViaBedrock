/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.*;
import net.raphimc.viabedrock.api.resourcepack.definition.CustomBlockDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeCraftingContextTest {

    @Test
    void readsStrictTypedFieldsAndKeepsEmptyDuplicateAndOwnedTags() {
        final var data = new CompoundTag();
        assertEquals(new NativeCraftingContext(0, "", List.of()), NativeCraftingContext.read(data));
        data.putLong("grid_size", 3);
        data.putInt("table_name", 3);
        data.put("crafting_tags", new ListTag<>(List.of(new IntTag(1), new IntTag(2))));
        assertEquals(new NativeCraftingContext(0, "", List.of("", "")), NativeCraftingContext.read(data));
        data.putInt("grid_size", -1);
        data.putString("table_name", "table");
        final var tags = new ListTag<>(List.of(new StringTag("one"), new StringTag("one"), new StringTag("")));
        data.put("crafting_tags", tags);
        final var value = NativeCraftingContext.read(data);
        tags.getValue().clear();
        assertEquals(new NativeCraftingContext(-1, "table", List.of("one", "one", "")), value);
        assertThrows(UnsupportedOperationException.class, () -> value.tags().clear());
    }

    @Test
    void statePermutationCanReplaceTheBaseContextWithAnExplicitlyEmptyComponent() throws Exception {
        final var data = new CompoundTag();
        final var components = new CompoundTag();
        final var base = new CompoundTag();
        base.put("crafting_tags", new ListTag<>(List.of(new StringTag("base"))));
        components.put("minecraft:crafting_table", base);
        data.put("components", components);
        final var permutation = new CompoundTag();
        permutation.putString("condition", "q.block_state('test:mode') == 1");
        final var overlay = new CompoundTag();
        overlay.put("minecraft:crafting_table", new CompoundTag());
        permutation.put("components", overlay);
        data.put("permutations", new ListTag<>(List.of(permutation)));
        final var definition = new CustomBlockDefinition(data);
        final var state = new CompoundTag();
        state.putInt("test:mode", 0);
        assertEquals(List.of("base"), NativeCraftingContext.read(definition.resolve(state).getCompoundTag("minecraft:crafting_table")).tags());
        state.putInt("test:mode", 1);
        assertTrue(NativeCraftingContext.read(definition.resolve(state).getCompoundTag("minecraft:crafting_table")).tags().isEmpty());
        state.putInt("test:mode", 0);
        assertEquals(List.of("base"), NativeCraftingContext.read(definition.resolve(state).getCompoundTag("minecraft:crafting_table")).tags());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_CRAFTING_CONTEXT", matches = ".+")
    void matchesOriginalTypedComponentFieldAdapter() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_CRAFTING_CONTEXT")))).getAsJsonObject();
        assertEquals(0, fixture.get("remainingAllocations").getAsInt());
        int count = 0;
        for (final var entry : fixture.getAsJsonArray("rows")) {
            final var row = entry.getAsJsonObject();
            final var input = new CompoundTag();
            for (final var field : row.getAsJsonObject("input").entrySet()) {
                input.put(field.getKey(), tag(field.getValue()));
            }
            final var expected = row.getAsJsonObject("result");
            assertEquals(new NativeCraftingContext(expected.get("grid").getAsInt(), expected.get("tableName").getAsString(),
                    expected.getAsJsonArray("tags").asList().stream().map(JsonElement::getAsString).toList()), NativeCraftingContext.read(input), row::toString);
            count++;
        }
        assertEquals(12, count);
    }

    private static Tag tag(final JsonElement declaration) {
        final var parts = declaration.getAsJsonArray();
        final var value = parts.get(1);
        return switch (parts.get(0).getAsInt()) {
            case 1 -> new ByteTag(value.getAsByte());
            case 2 -> new ShortTag(value.getAsShort());
            case 3 -> new IntTag(value.getAsInt());
            case 4 -> new LongTag(value.getAsLong());
            case 5 -> new FloatTag(value.getAsFloat());
            case 6 -> new DoubleTag(value.getAsDouble());
            case 8 -> new StringTag(value.getAsString());
            case 9 -> {
                final var list = new ListTag<Tag>();
                // The native control declares typed backing, including a heterogeneous list outside normal wire NBT.
                value.getAsJsonArray().forEach(element -> list.getValue().add(tag(element)));
                yield list;
            }
            default -> throw new IllegalArgumentException("Unsupported native fixture tag type");
        };
    }

}
