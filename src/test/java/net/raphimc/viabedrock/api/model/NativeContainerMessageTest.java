/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeContainerMessageTest {

    @Test
    void roundTripsNegotiatedMenuFamiliesAndUnicodeWithoutInventorySnapshots() {
        for (final var kind : ContainerUi.Kind.values()) {
            final var message = new NativeContainerMessage(3, 7, Long.MAX_VALUE, kind, "§aTitle 😀", true, kind.logical(), kind.logical(), kind.initialData(),
                    slots(kind));
            final var buffer = Unpooled.buffer();
            try {
                NativeContainerMessage.WORKSTATIONS_TYPE.write(buffer, message);
                assertEquals(message, NativeContainerMessage.WORKSTATIONS_TYPE.read(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void rejectsAdditionalFamiliesBeforeWritingToOlderChannels() {
        for (final var kind : ContainerUi.Kind.values()) {
            final var message = message(7, 1, kind, "", kind.initialData(), slots(kind));
            for (final var entry : Map.of(1, NativeContainerMessage.TYPE, 2, NativeContainerMessage.CURRENT_TYPE,
                    3, NativeContainerMessage.FAMILIES_TYPE).entrySet()) {
                final var codec = entry.getValue();
                final var buffer = Unpooled.buffer();
                try {
                    if (kind.minimumFormat() <= entry.getKey()) {
                        codec.write(buffer, message);
                        assertEquals(message, codec.read(buffer));
                    } else {
                        assertThrows(IllegalArgumentException.class, () -> codec.write(buffer, message));
                        assertEquals(0, buffer.readableBytes());
                    }
                } finally {
                    buffer.release();
                }
            }
        }
    }

    @Test
    void logicalFamilyCarriesItsMetadataSizeWithinBounds() {
        for (final int size : new int[] {36, 549}) {
            final var message = message(6, 3, ContainerUi.Kind.LOGICAL_CHEST, "cc_custom*menu", List.of(), size);
            final var buffer = Unpooled.buffer();
            try {
                NativeContainerMessage.FAMILIES_TYPE.write(buffer, message);
                final var read = NativeContainerMessage.FAMILIES_TYPE.read(buffer);
                assertEquals(size, read.containerSlots());
                assertEquals(ContainerUi.Kind.LOGICAL_CHEST, read.kind());
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
        for (final int size : new int[] {-1, 0, ContainerUi.Kind.MAX_LOGICAL_SLOTS + 1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> message(6, 3, ContainerUi.Kind.LOGICAL_CHEST, "", List.of(), size));
        }
        assertThrows(IllegalArgumentException.class,
                () -> message(6, 3, ContainerUi.Kind.CHEST_3_ROWS, "", List.of(), 549));
    }

    private static NativeContainerMessage message(final int menuId, final long sequence, final ContainerUi.Kind kind, final String title,
                                                  final List<Integer> data, final int slots) {
        return new NativeContainerMessage(1, menuId, sequence, kind, title, false, kind.logical(), false, data, slots);
    }

    private static int slots(final ContainerUi.Kind kind) {
        return kind.logical() ? 126 : kind.containerSlots();
    }

    @Test
    void rejectsEveryTruncationTrailingBytesAndWrongProtocol() {
        final var source = Unpooled.buffer();
        try {
            NativeContainerMessage.TYPE.write(source, message(7, 1, ContainerUi.Kind.CHEST_3_ROWS, "Title", List.of(), 27));
            for (int length = 0; length < source.readableBytes(); length++) {
                final var truncated = source.copy(0, length);
                try {
                    assertThrows(RuntimeException.class, () -> NativeContainerMessage.TYPE.read(truncated));
                } finally {
                    truncated.release();
                }
            }
            source.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeContainerMessage.TYPE.read(source));
            source.readerIndex(0);
            source.setByte(0, 2);
            assertThrows(IllegalArgumentException.class, () -> NativeContainerMessage.TYPE.read(source));
            source.readerIndex(0);
            source.setByte(0, 1);
            source.setByte(1, 0);
            assertThrows(IllegalArgumentException.class, () -> NativeContainerMessage.TYPE.read(source));
        } finally {
            source.release();
        }
    }

    @Test
    void invalidIdentitiesAndTitleBudgetFailBeforeWriting() {
        final var buffer = Unpooled.buffer();
        try {
            assertThrows(IllegalArgumentException.class, () -> message(-1, 1, ContainerUi.Kind.CHEST_3_ROWS, "", List.of(), 27));
            assertThrows(IllegalArgumentException.class, () -> message(7, 0, ContainerUi.Kind.CHEST_3_ROWS, "", List.of(), 27));
            assertThrows(IllegalArgumentException.class, () -> NativeContainerMessage.TYPE.write(buffer,
                    message(7, 1, ContainerUi.Kind.CHEST_3_ROWS, "é".repeat(4097), List.of(), 27)));
            // A message without a confirmed UI program generation cannot exist.
            assertThrows(IllegalArgumentException.class, () -> new NativeContainerMessage(0, 7, 1, ContainerUi.Kind.CHEST_3_ROWS, "Title",
                    false, false, false, List.of(), 27));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

}
