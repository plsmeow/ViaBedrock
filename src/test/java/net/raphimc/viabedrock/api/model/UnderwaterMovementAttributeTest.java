/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UnderwaterMovementAttributeTest {

    @Test
    void preservesAuthoritativeZeroAndFloatBoundariesAcrossTransport() {
        for (int entityId : new int[]{0, 1, Integer.MAX_VALUE}) {
            for (float speed : new float[]{0F, Float.MIN_VALUE, 0.02F, 0.15F, Float.MAX_VALUE}) {
                final var buffer = Unpooled.buffer();
                try {
                    final UnderwaterMovementAttribute attribute = new UnderwaterMovementAttribute(entityId, speed);
                    UnderwaterMovementAttribute.TYPE.write(buffer, attribute);
                    assertEquals(attribute, UnderwaterMovementAttribute.TYPE.read(buffer));
                    assertFalse(buffer.isReadable());
                } finally {
                    buffer.release();
                }
            }
        }
        for (float invalid : new float[]{-1F, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new UnderwaterMovementAttribute(1, invalid));
        }
    }

}
