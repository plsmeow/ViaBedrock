/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NativeCookingQueryTest {

    @Test
    void roundTripPreservesOpeningRevisionsAndRawSearchText() {
        final var source = new NativeCookingControl(255, 11, 12, 13, 14, 15, NativeCookingControl.Mode.ACTIVATE);
        for (final String text : new String[]{"", "STONE  ", "é\0猫", "猫".repeat(NativeCookingQuery.MAX_TEXT_LENGTH)}) {
            final var result = new NativeCookingQueryResult(new NativeCookingQuery(source, 27, text), true);
            final var buffer = Unpooled.buffer();
            try {
                NativeCookingQueryResult.TYPE.write(buffer, result);
                assertEquals(result, NativeCookingQueryResult.TYPE.read(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void malformedSourceAndTrailingFieldsCannotBecomeAnEdit() {
        final var source = new NativeCookingControl(5, 1, 2, 3, 4, 5, NativeCookingControl.Mode.ACTIVATE);
        assertThrows(IllegalArgumentException.class, () -> new NativeCookingQuery(source, 0, ""));
        assertThrows(IllegalArgumentException.class, () -> new NativeCookingQuery(source, 1, "x".repeat(NativeCookingQuery.MAX_TEXT_LENGTH + 1)));
        final var buffer = Unpooled.buffer();
        try {
            NativeCookingQuery.TYPE.write(buffer, new NativeCookingQuery(source, 1, "stone"));
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingQuery.TYPE.read(buffer));
            buffer.clear().writeByte(65).writeZero(65);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingQuery.TYPE.read(buffer));
            buffer.clear();
            NativeCookingQueryResult.TYPE.write(buffer, new NativeCookingQueryResult(new NativeCookingQuery(source, 1, ""), true));
            buffer.setByte(buffer.writerIndex() - 1, 2);
            assertThrows(IllegalArgumentException.class, () -> NativeCookingQueryResult.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
