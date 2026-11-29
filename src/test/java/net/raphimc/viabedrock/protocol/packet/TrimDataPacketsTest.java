/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.storage.TrimDataStorage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrimDataPacketsTest {

    @Test
    void readsPatternsBeforeMaterialsAndResolvesTheFirstMaterialEntry() {
        final var buffer = Unpooled.buffer();
        buffer.writeByte(1);
        string(buffer, "minecraft:coast_armor_trim_smithing_template");
        string(buffer, "coast");
        buffer.writeByte(2);
        string(buffer, "iron");
        string(buffer, "§i");
        string(buffer, "minecraft:iron_ingot");
        string(buffer, "iron");
        string(buffer, "§f");
        string(buffer, "minecraft:iron_block");

        final TrimDataStorage data = TrimDataPackets.read(buffer);
        assertEquals(List.of(new TrimDataStorage.Pattern("minecraft:coast_armor_trim_smithing_template", "coast")), data.patterns());
        assertEquals(2, data.materials().size());
        assertEquals("minecraft:iron_ingot", data.material("iron").orElseThrow().itemName());
        assertEquals(0, buffer.readableBytes());
    }

    private static void string(final ByteBuf buffer, final String value) {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        buffer.writeByte(bytes.length);
        buffer.writeBytes(bytes);
    }

}
