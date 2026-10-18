/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.content;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.*;

class TgaContentTest {

    @Test
    void decodesTopOriginTrueColorWithAlphaAndConvertsToPng() throws Exception {
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/example.tga", tga(2, 2, 32, 0x28, 2,
            0, 0, 255, 128, 0, 255, 0, 255,
            255, 0, 0, 64, 255, 255, 255, 0));

        final Content.LazyImage texture = content.getShortnameImage("textures/entity/example");
        assertNotNull(texture);
        final BufferedImage image = texture.getImage();
        assertEquals(0x80FF0000, image.getRGB(0, 0));
        assertEquals(0xFF00FF00, image.getRGB(1, 0));
        assertEquals(0x400000FF, image.getRGB(0, 1));
        assertEquals(0x00FFFFFF, image.getRGB(1, 1));
        assertEquals(0x80FF0000, ImageIO.read(new ByteArrayInputStream(texture.getPngBytes())).getRGB(0, 0));
    }

    @Test
    void decodesBottomOriginRunLengthPackets() {
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/example.tga", tga(2, 2, 24, 0, 10,
            0x81, 255, 0, 0,           // two blue pixels on the bottom row
            0x01, 0, 255, 0, 0, 0, 255)); // green and red on the top row

        final BufferedImage image = content.getShortnameImage("textures/entity/example").getImage();
        assertEquals(0xFF00FF00, image.getRGB(0, 0));
        assertEquals(0xFFFF0000, image.getRGB(1, 0));
        assertEquals(0xFF0000FF, image.getRGB(0, 1));
        assertEquals(0xFF0000FF, image.getRGB(1, 1));
    }

    @Test
    void decodesRunLengthColorMappedPixelsThroughTheirPalette() {
        // Lifeboat's vehicle textures: image type 9, 8-bit indices into a 24-bit palette.
        final byte[] header = tga(2, 2, 8, 0x20, 9,
            0, 0, 255, 0, 255, 0, // palette: red, green (BGR)
            0x81, 1,             // two green pixels on the top row
            0x01, 0, 7);         // red, then an out-of-range index that falls back to entry zero
        header[1] = 1;
        header[5] = 2;
        header[7] = 24;
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/example.tga", header);

        final BufferedImage image = content.getShortnameImage("textures/entity/example").getImage();
        assertEquals(0xFF00FF00, image.getRGB(0, 0));
        assertEquals(0xFF00FF00, image.getRGB(1, 0));
        assertEquals(0xFFFF0000, image.getRGB(0, 1));
        assertEquals(0xFFFF0000, image.getRGB(1, 1));
    }

    @Test
    void decodesGreyscaleWithAndWithoutAlpha() {
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/grey.tga", tga(2, 1, 8, 0x20, 3, 0x40, 0xFF));
        content.put("textures/entity/grey_alpha.tga", tga(1, 1, 16, 0x20, 3, 0x80, 0x10));

        final BufferedImage grey = content.getShortnameImage("textures/entity/grey").getImage();
        assertEquals(0xFF404040, grey.getRGB(0, 0));
        assertEquals(0xFFFFFFFF, grey.getRGB(1, 0));
        assertEquals(0x10808080, content.getShortnameImage("textures/entity/grey_alpha").getImage().getRGB(0, 0));
    }

    @Test
    void rejectsTruncatedPixelData() {
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/example.tga", tga(2, 2, 32, 0x28, 2, 0, 0, 255, 255));

        final Content.LazyImage texture = content.getShortnameImage("textures/entity/example");
        assertNotNull(texture);
        assertThrows(IllegalArgumentException.class, texture::getImage);
    }

    @Test
    void rejectsTheLargestTgaDimensionsBeforeAllocatingPixels() {
        final InMemoryContent content = new InMemoryContent();
        content.put("textures/entity/example.tga", tga(65535, 65535, 32, 0x28, 10, 0xFF, 0, 0, 255, 255));

        final IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                content.getShortnameImage("textures/entity/example")::getImage);
        assertEquals("Image dimensions 65535x65535 exceed the decoding limit", rejected.getMessage());
    }

    private static byte[] tga(final int width, final int height, final int bitsPerPixel,
                              final int imageDescriptor, final int imageType, final int... pixels) {
        final byte[] bytes = new byte[18 + pixels.length];
        bytes[2] = (byte) imageType;
        bytes[12] = (byte) width;
        bytes[13] = (byte) (width >>> 8);
        bytes[14] = (byte) height;
        bytes[15] = (byte) (height >>> 8);
        bytes[16] = (byte) bitsPerPixel;
        bytes[17] = (byte) imageDescriptor;
        for (int i = 0; i < pixels.length; i++) {
            bytes[18 + i] = (byte) pixels[i];
        }
        return bytes;
    }

}
