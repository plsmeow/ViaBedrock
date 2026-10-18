/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.item;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static net.raphimc.viabedrock.protocol.types.item.NetworkItemStackFixtures.decode;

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
        return List.of(new BedrockItemType(0, false, NetworkItemStackFixtures.CONTEXT),
                new NetworkItemStackDescriptorType(0, true, NetworkItemStackFixtures.CONTEXT));
    }

}
