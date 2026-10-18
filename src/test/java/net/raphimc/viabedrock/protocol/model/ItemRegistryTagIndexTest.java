/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ItemRegistryTagIndexTest {

    @Test
    void versionFilteringControlsIndexAdmissionWithoutRemovingOwnedTags() {
        final var legacy = new ItemRegistry(new ItemEntry[0], BaseGameVersion.parse("1.20.0"));
        final var modern = new ItemRegistry(new ItemEntry[0], BaseGameVersion.parse("1.26.50"));
        final var wildcard = new ItemRegistry(new ItemEntry[0], BaseGameVersion.parse("*"));
        final var oldHarness = legacy.definition("minecraft:green_harness");
        assertTrue(legacy.tags(oldHarness).contains("minecraft:harness"));
        assertTrue(legacy.tagMembers("minecraft:harness").isEmpty());
        assertTrue(modern.tagMembers("minecraft:harness").contains(modern.definition("minecraft:green_harness")));
        assertTrue(wildcard.tagMembers("minecraft:harness").contains(wildcard.definition("minecraft:green_harness")));
        assertEquals(legacy.tags(oldHarness), modern.tags(modern.definition("minecraft:green_harness")));
        assertThrows(UnsupportedOperationException.class, () -> modern.tagMembers("minecraft:harness").clear());
        assertThrows(UnsupportedOperationException.class, () -> modern.tagIndex().clear());
    }

    @Test
    void replacementComponentsUseTheirOwnMinimumAndKeepCollidingIndexedReceivers() {
        final var components = new CompoundTag();
        components.put("item_tags", new ListTag<>(List.of(new StringTag("minecraft:harness"))));
        final var data = new CompoundTag();
        data.put("components", components);
        final var registry = new ItemRegistry(new ItemEntry[]{
            new ItemEntry("minecraft:green_harness", 30000, true, ItemVersion.DataDriven, data),
            new ItemEntry("test:collision", 30000, true, ItemVersion.DataDriven, null)
        }, BaseGameVersion.parse("1.20.0"));
        final var harness = registry.definition("minecraft:green_harness");
        assertFalse(registry.minimumBaseGameVersion(harness).valid());
        assertNotSame(harness, registry.definition(30000));
        assertEquals(Set.of(harness), registry.tagMembers("minecraft:harness"));
        assertTrue(registry.tagMembers("").isEmpty());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_TAG_INDEX", matches = ".+")
    void matchesNativeOwnedMinimaAndExactIndexMembershipAcrossVersions() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_TAG_INDEX")))).getAsJsonObject();
        verify(fixture);
    }

    static void verify(final JsonObject fixture) throws Exception {
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        final List<ItemEntry> entries = new ArrayList<>();
        for (final var input : fixture.getAsJsonArray("resultInputDeclarations")) {
            final var row = input.getAsJsonObject();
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
        final var controls = fixture.getAsJsonArray("tagIndexVersionControls");
        assertEquals(8, controls.size());
        for (final var input : controls) {
            final var control = input.getAsJsonObject();
            final var registry = new ItemRegistry(entries.toArray(ItemEntry[]::new), BaseGameVersion.parse(control.get("input").getAsString()));
            final Map<String, NativeItemDefinitions.Definition<?>> owners = new HashMap<>();
            final var definitions = control.getAsJsonObject("definitions").getAsJsonArray("owned");
            assertEquals(definitions.size(), registry.definitions().size());
            for (final var value : definitions) {
                final var definition = value.getAsJsonObject();
                final var selected = registry.definition(definition.get("storedName").getAsString());
                assertNotNull(selected);
                assertEquals(definition.get("id").getAsInt(), selected.id());
                owners.put(definition.get("item").getAsString(), selected);
                final var version = ByteBuffer.wrap(HexFormat.of().parseHex(definition.get("minimumVersion").getAsString()))
                        .order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(0, version.get(24));
                final var expected = new BaseGameVersion(Short.toUnsignedInt(version.getShort(0)), Short.toUnsignedInt(version.getShort(2)),
                        Short.toUnsignedInt(version.getShort(4)), (version.get(6) & 1) != 0, version.get(7) != 0);
                assertEquals(expected, registry.minimumBaseGameVersion(selected), definition::toString);
            }
            final Map<String, Set<NativeItemDefinitions.Definition<?>>> expected = new HashMap<>();
            for (final var value : control.getAsJsonArray("index")) {
                final var row = value.getAsJsonObject();
                final Set<NativeItemDefinitions.Definition<?>> members = new HashSet<>();
                for (final var member : row.getAsJsonArray("members")) {
                    final var selected = owners.get(member.getAsJsonObject().get("item").getAsString());
                    assertNotNull(selected);
                    members.add(selected);
                }
                expected.put(row.get("tag").getAsString(), members);
            }
            assertEquals(expected, registry.tagIndex(), control.get("input")::toString);
        }
    }

}
