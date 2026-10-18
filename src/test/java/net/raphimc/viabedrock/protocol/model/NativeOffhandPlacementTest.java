/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.player.OffhandContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class NativeOffhandPlacementTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_OFFHAND_PLACEMENT", matches = ".+")
    void matchesSelectedDefinitionFlagsAndCompleteOffhandDestinationAdmission() throws Exception {
        try (var stream = new GZIPInputStream(Files.newInputStream(Path.of(System.getenv("STACKANVIL_NATIVE_OFFHAND_PLACEMENT"))));
             var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            for (final var element : JsonParser.parseReader(reader).getAsJsonArray()) {
                this.checkControl(element.getAsJsonObject());
            }
        }
    }

    private void checkControl(final JsonObject reference) {
        assertTrue(reference.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(reference.getAsJsonObject("heldLocks").isEmpty());
        assertTrue(reference.get("backingCleanupCompleted").getAsBoolean());
        final var entries = new ArrayList<ItemEntry>();
        for (final var element : reference.getAsJsonObject("fixture").getAsJsonArray("items")) {
            final var row = element.getAsJsonObject();
            entries.add(new ItemEntry(row.get("name").getAsString(), row.get("id").getAsInt(),
                    row.get("componentBased").getAsBoolean(), ItemVersion.getByValue(row.get("version").getAsInt()),
                    decode(row.get("nbtHex").getAsString())));
        }
        final var registry = new ItemRegistry(entries.toArray(ItemEntry[]::new));
        for (final var element : reference.getAsJsonArray("definitionRows")) {
            final var row = element.getAsJsonObject();
            final var selected = row.getAsJsonObject("requestedDefinition");
            final var definition = registry.definition(selected.get("storedName").getAsString());
            assertNotNull(definition, row::toString);
            assertEquals(row.get("offhandBits").getAsInt() == 1,
                    registry.allowsOffhand(new BedrockItem(definition, (short) 0, (byte) 1)), row::toString);
        }
        final var inputs = new ArrayList<BedrockItem>();
        for (final var element : reference.getAsJsonArray("inputs")) {
            final var row = element.getAsJsonObject();
            // These controls compare admission for the receiver already selected by native construction.
            final var definition = row.get("storedName").isJsonNull() ? null : registry.definition(row.get("storedName").getAsString());
            if (!row.get("item").isJsonNull()) {
                assertNotNull(definition, row::toString);
                assertEquals(row.get("id").getAsInt(), definition.id(), row::toString);
            }
            final var item = definition != null
                    ? new BedrockItem(definition, row.get("aux").getAsShort(), (byte) row.get("count").getAsInt())
                    : new BedrockItem(0, row.get("aux").getAsShort(), (byte) row.get("count").getAsInt());
            if (row.get("kind").getAsString().equals("saved")) {
                final var userdata = decode(row.get("nbtHex").getAsString()).getCompoundTag("tag");
                item.setTag(userdata != null ? userdata.copy() : null);
            }
            inputs.add(item);
        }
        for (final var element : reference.getAsJsonArray("callbackRows")) {
            final var row = element.getAsJsonObject();
            final var item = inputs.get(row.get("input").getAsInt());
            assertEquals(row.get("allowed").getAsBoolean(), item.isEmpty() || registry.allowsOffhand(item), row::toString);
        }
        final var user = mock(UserConnection.class);
        final var rewriter = mock(ItemRewriter.class);
        when(user.get(ItemRewriter.class)).thenReturn(rewriter);
        when(rewriter.getItemRegistry()).thenReturn(registry);
        when(rewriter.maxStackSize(any())).thenAnswer(invocation -> registry.stackingProperties(invocation.getArgument(0)).maximum());
        final var offhand = new OffhandContainer(user);
        for (final var element : reference.getAsJsonArray("destinationRows")) {
            final var row = element.getAsJsonObject();
            // Native hand storage uses index one; the Java offhand container has one physical slot.
            final int slot = row.get("slot").getAsInt() - 1;
            assertEquals(row.get("result").getAsInt() != 3,
                    offhand.canPlaceItem(slot, inputs.get(row.get("input").getAsInt()), row.get("quantity").getAsInt()), row::toString);
        }
    }

    private static CompoundTag decode(final String hex) {
        final var bytes = Unpooled.wrappedBuffer(HexFormat.of().parseHex(hex));
        try {
            final var tag = (CompoundTag) BedrockTypes.TAG_LE.read(bytes);
            assertFalse(bytes.isReadable());
            return tag;
        } finally {
            bytes.release();
        }
    }

}
