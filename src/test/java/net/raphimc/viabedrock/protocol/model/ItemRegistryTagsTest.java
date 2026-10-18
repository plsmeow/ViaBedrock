/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

final class ItemRegistryTagsTest {

    @Test
    void componentUpdatesAppendExactNonemptyTagsAndRetainEarlierValues() {
        final var wrong = new CompoundTag();
        wrong.putInt("item_tags", 7);
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("test:item", 30011, ItemVersion.DataDriven, tags("test:first", "TEST:First", "test:first", "")),
                entry("test:item", 30011, ItemVersion.None, new CompoundTag()),
                entry("test:item", 30011, ItemVersion.None, tags()),
                entry("test:item", 30011, ItemVersion.None, wrong),
                entry("test:item", 30011, ItemVersion.None, tags("test:last", "test:first"))});
        final var actual = registry.tags(new BedrockItem(30011));
        assertEquals(List.of("test:first", "TEST:First", "test:last"), actual);
        assertThrows(UnsupportedOperationException.class, () -> actual.clear());
    }

    @Test
    void selectedDefinitionsKeepTagsIndependentlyOfNamesAndNumericOwners() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("minecraft:apple", 257, ItemVersion.Legacy, tags("test:ignored")),
                entry("test:collision", 257, ItemVersion.DataDriven, tags("test:custom")),
                entry("minecraft:stick", 30011, ItemVersion.DataDriven, tags("test:replacement")),
                entry("test:legacy", 30012, ItemVersion.Legacy, tags("test:ignored")),
                entry("test:legacy", 30012, ItemVersion.None, tags("test:still_ignored"))});
        final var selected = new BedrockItem(registry.definition("minecraft:apple"), (short) 0, (byte) 1);
        assertEquals(List.of("minecraft:is_food"), registry.tags(selected));
        assertEquals(List.of("minecraft:is_food"), registry.tags(selected.copy()));
        assertEquals(List.of("test:custom"), registry.tags(new BedrockItem(257)));
        selected.setIdentifier(257);
        assertEquals(List.of("test:custom"), registry.tags(selected));
        assertEquals(List.of("test:replacement"), registry.tags(registry.definition("minecraft:stick")));
        assertTrue(registry.tags(new BedrockItem(30012)).isEmpty());
    }

    @Test
    void blockAndNamedRegistrationAppendAfterComponentsWithoutCopyingReplacedFactories() {
        final var registry = new ItemRegistry(new ItemEntry[]{
                entry("minecraft:acacia_planks", 30011, ItemVersion.DataDriven, tags("test:first")),
                entry("minecraft:acacia_door", 30012, ItemVersion.DataDriven, tags("test:first")),
                entry("minecraft:apple", 30013, ItemVersion.DataDriven, tags("test:first"))});
        assertEquals(List.of("test:first", "minecraft:planks", "minecraft:sulfur_cube_archetype_bouncy"),
                registry.tags(registry.definition("minecraft:acacia_planks")));
        assertEquals(List.of("test:first", "one_way_collidable", "minecraft:is_axe_item_destructible", "wood"),
                registry.tags(registry.definition("minecraft:acacia_door")));
        assertEquals(List.of("test:first"), registry.tags(registry.definition("minecraft:apple")));
        assertTrue(registry.tags(registry.definition("minecraft:item.acacia_planks")).isEmpty());
    }

    @Test
    void matchesCompleteOriginalRegistryTagVectorsAfterTypedInputUpdates() throws Exception {
        final String path = System.getenv("STACKANVIL_NATIVE_ITEM_TAGS");
        assumeTrue(path != null && !path.isBlank(), "Native item tag corpus is optional");
        try (var reader = new InputStreamReader(new GZIPInputStream(Files.newInputStream(Path.of(path))), StandardCharsets.UTF_8)) {
            final var reference = JsonParser.parseReader(reader).getAsJsonObject();
            assertEquals(ProtocolConstants.BEDROCK_PROTOCOL_VERSION, reference.get("protocol").getAsInt());
            for (final var value : reference.getAsJsonArray("controls")) {
                final var control = value.getAsJsonObject();
                final var registry = registry(control);
                final var ordinary = control.getAsJsonArray("ordinary");
                assertEquals(ordinary.size(), registry.definitions().size());
                for (final var definition : ordinary) {
                    final var row = definition.getAsJsonObject();
                    final String name = row.get("storedName").getAsString();
                    final var selected = registry.definition(name);
                    assertNotNull(selected, name);
                    assertEquals(row.getAsJsonArray("tags").asList().stream().map(tag -> tag.getAsString()).toList(),
                            registry.tags(selected), name);
                }
            }
        }
    }

    @Test
    void matchesOriginalNativePredicateThroughSelectedRecipeItems() throws Exception {
        final String path = System.getenv("STACKANVIL_NATIVE_TAG_MATCHES");
        assumeTrue(path != null && !path.isBlank(), "Native tag predicate corpus is optional");
        try (var reader = new InputStreamReader(new GZIPInputStream(Files.newInputStream(Path.of(path))), StandardCharsets.UTF_8)) {
            final var reference = JsonParser.parseReader(reader).getAsJsonObject();
            assertEquals(ProtocolConstants.BEDROCK_PROTOCOL_VERSION, reference.get("protocol").getAsInt());
            final var user = mock(UserConnection.class);
            final var items = mock(ItemRewriter.class);
            when(user.get(ItemRewriter.class)).thenReturn(items);
            for (final var value : reference.getAsJsonArray("controls")) {
                final var control = value.getAsJsonObject();
                final var registry = registry(control);
                when(items.getItemRegistry()).thenReturn(registry);
                for (final var definition : control.getAsJsonArray("ordinary")) {
                    final var row = definition.getAsJsonObject();
                    final String name = row.get("name").getAsString();
                    final var selected = registry.definition(name);
                    assertNotNull(selected, name);
                    final var item = new BedrockItem(selected, (short) 0, (byte) 1);
                    for (final var query : row.getAsJsonArray("matches")) {
                        final var expected = query.getAsJsonObject();
                        final var descriptor = new ItemDescriptor.ItemTagDescriptor(expected.get("tag").getAsString());
                        assertEquals(expected.get("matched").getAsBoolean(), descriptor.matchesItem(user, item),
                                () -> name + " " + descriptor.itemTag());
                    }
                }
                clearInvocations(user, items);
            }
        }
    }

    private static ItemRegistry registry(final JsonObject control) throws Exception {
        final List<ItemEntry> entries = new ArrayList<>();
        for (final var input : control.getAsJsonObject("input").getAsJsonArray("items")) {
            final var row = input.getAsJsonObject();
            final var bytes = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("nbtHex").getAsString()));
            try {
                entries.add(new ItemEntry(row.get("name").getAsString(), row.get("id").getAsInt(),
                        row.get("componentBased").getAsBoolean(), ItemVersion.getByValue(row.get("version").getAsInt()),
                        (CompoundTag) BedrockTypes.TAG_LE.read(bytes)));
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }
        return new ItemRegistry(entries.toArray(ItemEntry[]::new));
    }

    private static ItemEntry entry(final String name, final int id, final ItemVersion version, final CompoundTag components) {
        final var data = new CompoundTag();
        data.put("components", components);
        return new ItemEntry(name, id, true, version, data);
    }

    private static CompoundTag tags(final String... values) {
        final var data = new CompoundTag();
        final var tags = new ListTag<>(StringTag.class);
        for (final String value : values) {
            tags.add(new StringTag(value));
        }
        data.put("item_tags", tags);
        return data;
    }

}
