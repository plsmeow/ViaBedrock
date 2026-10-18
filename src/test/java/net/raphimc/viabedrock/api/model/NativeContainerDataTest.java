/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class NativeContainerDataTest {

    @Test
    void retainsFullCounterBitsAndRejectsTruncationAndUnrelatedDataShapes() {
        final var value = new NativeContainerData(255, Long.MAX_VALUE, ContainerUi.Kind.BREWING_STAND,
                List.of(Integer.MIN_VALUE, 65536, Integer.MAX_VALUE));
        final var buffer = Unpooled.buffer();
        try {
            NativeContainerData.TYPE.write(buffer, value);
            for (int length = 0; length < buffer.readableBytes(); length++) {
                final var truncated = buffer.copy(0, length);
                try {
                    assertThrows(RuntimeException.class, () -> NativeContainerData.TYPE.read(truncated));
                } finally {
                    truncated.release();
                }
            }
            assertEquals(value, NativeContainerData.TYPE.read(buffer));
            assertFalse(buffer.isReadable());
            buffer.readerIndex(0);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeContainerData.TYPE.read(buffer));
            assertThrows(IllegalArgumentException.class, () -> new NativeContainerData(7, 1,
                    ContainerUi.Kind.CHEST_3_ROWS, List.of()));
            assertThrows(IllegalArgumentException.class, () -> new NativeContainerData(7, 1,
                    ContainerUi.Kind.BREWING_STAND, List.of(0, 0)));
        } finally {
            buffer.release();
        }
    }

}
