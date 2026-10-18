/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingUi;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NativeCookingProgressTest {

    @Test
    void rawSignedProgressAndLongOwnershipSurviveWithoutTrailingOrPartialFields() {
        final var message = new NativeCookingProgress(255, Long.MAX_VALUE, 123, Long.MAX_VALUE,
                new CookingUi.Progress(Integer.MIN_VALUE, Integer.MAX_VALUE, -1, 0));
        final var buffer = Unpooled.buffer();
        try {
            NativeCookingProgress.TYPE.write(buffer, message);
            final int length = buffer.readableBytes();
            assertEquals(message, NativeCookingProgress.TYPE.read(buffer));
            assertFalse(buffer.isReadable());
            for (int size = 0; size < length; size++) {
                final var truncated = buffer.slice(0, size);
                assertThrows(RuntimeException.class, () -> NativeCookingProgress.TYPE.read(truncated));
            }
            buffer.readerIndex(0);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingProgress.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
