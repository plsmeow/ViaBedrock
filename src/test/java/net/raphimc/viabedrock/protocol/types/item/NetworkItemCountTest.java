/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.item;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.libs.fastutil.ints.Int2ObjectOpenHashMap;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetworkItemCountTest {

    @Test
    void clampsSignedShortCountsBeforeNarrowingToUnsignedBytes() {
        final int[] wire = {0, 1, 127, 128, 255, 256, 257, 32767, 32768, 32769, 65535};
        final int[] counts = {0, 1, 127, 128, 255, 0, 1, 255, 0, 0, 0};
        for (final Type<BedrockItem> codec : codecs()) {
            for (int index = 0; index < wire.length; index++) {
                final BedrockItem item = decode(codec, 1, wire[index], 0, 0);
                assertEquals(counts[index], item.amount());
                assertEquals(counts[index] == 0, item.isEmpty());
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_NETWORK_ITEM_COUNTS", matches = ".+")
    void matchesExecutedNetworkStackCountConstruction() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_NETWORK_ITEM_COUNTS")))).getAsJsonObject();
        final var rows = reference.getAsJsonArray("rows");
        assertFalse(rows.isEmpty());
        for (final Type<BedrockItem> codec : codecs()) {
            for (final var entry : rows) {
                final var row = entry.getAsJsonObject();
                final BedrockItem item = decode(codec, row.get("inputId").getAsInt(), row.get("count").getAsInt(),
                        row.get("inputAux").getAsInt(), row.get("runtimeId").getAsInt());
                assertEquals(row.get("stackCount").getAsInt(), item.amount(), row::toString);
            }
        }
    }

    private static List<Type<BedrockItem>> codecs() {
        return List.of(new BedrockItemType(0, new Int2ObjectOpenHashMap<>(), false),
                new NetworkItemStackDescriptorType(0, new Int2ObjectOpenHashMap<>(), true));
    }

    private static BedrockItem decode(final Type<BedrockItem> codec, final int id, final int count,
                                      final int auxiliary, final int runtimeId) {
        final var buffer = Unpooled.buffer();
        try {
            if (codec instanceof BedrockItemType) {
                BedrockTypes.VAR_INT.write(buffer, id);
            } else {
                buffer.writeShortLE(id);
            }
            buffer.writeShortLE(count);
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, auxiliary);
            if (codec instanceof BedrockItemType) {
                BedrockTypes.VAR_INT.write(buffer, runtimeId);
            } else {
                buffer.writeBoolean(false);
                BedrockTypes.UNSIGNED_VAR_INT.write(buffer, runtimeId);
            }
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, 2);
            buffer.writeShortLE(0);
            final BedrockItem item = codec.read(buffer);
            assertFalse(buffer.isReadable());
            return item;
        } finally {
            buffer.release();
        }
    }

}
