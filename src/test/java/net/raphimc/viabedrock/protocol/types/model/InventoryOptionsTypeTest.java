/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.types.model;

import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.model.InventoryOptions;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InventoryOptionsTypeTest {

    @Test
    void signedEnumsAndIndependentLayoutsUseTheirNativeWireOrder() {
        final var buffer = Unpooled.buffer();
        try {
            final var value = new InventoryOptions(6, 3, true, 3, 2);
            BedrockTypes.INVENTORY_OPTIONS.write(buffer, value);
            final byte[] expected = {12, 6, 1, 6, 4};
            final byte[] actual = new byte[buffer.readableBytes()];
            buffer.getBytes(0, actual);
            assertArrayEquals(expected, actual);
            assertEquals(value, BedrockTypes.INVENTORY_OPTIONS.read(buffer));
            assertFalse(buffer.isReadable());

            final byte[] extremes = {1, (byte) 254, 1, 1, (byte) 255, (byte) 255, (byte) 255,
                (byte) 255, 15, (byte) 254, (byte) 255, (byte) 255, (byte) 255, 15};
            buffer.clear().writeBytes(extremes);
            final var unknown = new InventoryOptions(-1, 127, true, Integer.MIN_VALUE, Integer.MAX_VALUE);
            assertEquals(unknown, BedrockTypes.INVENTORY_OPTIONS.read(buffer));
            assertFalse(buffer.isReadable());
            buffer.clear();
            BedrockTypes.INVENTORY_OPTIONS.write(buffer, unknown);
            final byte[] encoded = new byte[buffer.readableBytes()];
            buffer.readBytes(encoded);
            assertArrayEquals(extremes, encoded);
        } finally {
            buffer.release();
        }
    }

}
