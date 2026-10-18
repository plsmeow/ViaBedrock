/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.DeflaterOutputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class UiFontGlyphsTest {

    @Test
    void rejectsMissingGlyphsBeforeAndAfterSegmentDeltaAndBoundsTheGlyphArray() {
        final ByteBuffer table = ByteBuffer.allocate(38);
        table.putShort(0, (short) 4).putShort(2, (short) 38).putShort(6, (short) 4);
        table.putShort(8, (short) 4).putShort(10, (short) 1);
        table.putShort(14, (short) 'Y').putShort(16, (short) 65535);
        table.putShort(20, (short) 'W').putShort(22, (short) 65535);
        table.putShort(24, (short) -1).putShort(26, (short) 1);
        table.putShort(28, (short) 4);
        table.putShort(32, (short) 1).putShort(34, (short) 0).putShort(36, (short) 3);
        final var glyphs = UiFontGlyphs.read(UiFontsTest.faceWithCmap(UiFontsTest.cmap(table.array(), 1)));
        assertFalse(glyphs.supports("W")); // Nonzero glyph plus delta wraps to the missing glyph.
        assertFalse(glyphs.supports("X")); // A zero glyph must not receive the delta.
        assertTrue(glyphs.supports("Y"));
        table.putShort(28, (short) 65534);
        assertFalse(UiFontGlyphs.read(UiFontsTest.faceWithCmap(UiFontsTest.cmap(table.array(), 1))).supports("Y"));
    }

    @Test
    void transportsSupplementaryCoverageAndKeepsMissingSequentialGlyphsAbsent() {
        final ByteBuffer table = ByteBuffer.allocate(28);
        table.putShort(0, (short) 12).putInt(4, 28).putInt(12, 1);
        table.putInt(16, 0x1F600).putInt(20, 0x1F601).putInt(24, 0);
        final var glyphs = UiFontGlyphs.read(UiFontsTest.faceWithCmap(UiFontsTest.cmap(table.array(), 10)));
        final var decoded = UiFontGlyphs.decode(glyphs.encode());
        assertFalse(decoded.supports("😀"));
        assertTrue(decoded.supports("😁"));
        assertFalse(decoded.supports("😁W"));
        table.putShort(0, (short) 13);
        assertFalse(UiFontGlyphs.read(UiFontsTest.faceWithCmap(UiFontsTest.cmap(table.array(), 10))).supports("😁"));
    }

    @Test
    void rejectsTruncatedAndOversizedTransportCoverage() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> UiFontGlyphs.decode("not base64"));
        assertThrows(IllegalArgumentException.class, () -> UiFontGlyphs.decode("eJw="));
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (var stream = new DeflaterOutputStream(bytes)) {
            stream.write(new byte[139265]);
        }
        assertThrows(IllegalArgumentException.class, () -> UiFontGlyphs.decode(Base64.getEncoder().encodeToString(bytes.toByteArray())));
    }

}
