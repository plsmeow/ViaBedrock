/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.MapDecorationsMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class MapDecorationPacketsTest {

    @Test
    void nativeIconsSelectJavaDecorationsWithTheSameArtwork() {
        assertEquals(26, MapPackets.javaDecorationType(4, false)); // red X cell -> red_x
        assertEquals(5, MapPackets.javaDecorationType(5, false)); // red triangle -> target_point
        assertEquals(6, MapPackets.javaDecorationType(6, false)); // player_off_map
        assertEquals(7, MapPackets.javaDecorationType(13, false)); // player_off_limits
        assertEquals(35, MapPackets.javaDecorationType(25, false)); // abandoned_camp
        assertEquals(38, MapPackets.javaDecorationType(27, false)); // buried mineshaft -> mineshaft
        assertEquals(37, MapPackets.javaDecorationType(28, false)); // desert_pyramid
        assertEquals(39, MapPackets.javaDecorationType(29, false)); // warm ocean ruins
        assertEquals(-1, MapPackets.javaDecorationType(16, true)); // NoDraw
    }

    @Test
    void markersWithoutJavaArtworkKeepTheirShapeUntilNativeIconsReplaceThem() {
        assertEquals(0, MapPackets.javaDecorationType(8, false)); // pink marker drawn as a white marker
        assertEquals(5, MapPackets.javaDecorationType(12, false)); // green triangle drawn as the red one
        assertEquals(-1, MapPackets.javaDecorationType(7, false)); // sign marker has no Java shape
        assertEquals(0, MapPackets.javaDecorationType(7, true)); // the native icon replaces the placeholder sprite
    }

    @Test
    void decorationMessagesKeepTheNativeTypeAndColor() {
        final MapDecorationsMessage message = new MapDecorationsMessage(-7, List.of(
                new MapDecorationsMessage.Decoration(8, 0xFFF38BAA), new MapDecorationsMessage.Decoration(29, -1)));
        final ByteBuf buffer = Unpooled.buffer();
        try {
            MapDecorationsMessage.TYPE.write(buffer, message);
            assertEquals(message, MapDecorationsMessage.TYPE.read(buffer));
            buffer.clear();
            MapDecorationsMessage.TYPE.write(buffer, message);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> MapDecorationsMessage.TYPE.read(buffer));
        } finally {
            buffer.release();
        }
    }

}
