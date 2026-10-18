/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Isolated("Changes ImageIO's disk-cache configuration")
class UiTextureImageCacheTest {

    @TempDir
    Path directory;

    @Test
    void acceptsValidUiPixelsWhenTheConfiguredImageCacheDisappears() throws Exception {
        final byte[] png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAABCAYAAAD0In+KAAAAEUlEQVR4nGMUWm3yP2XlvwYAEYkEfZ7zExIAAAAASUVORK5CYII=");
        final Path cache = Files.createDirectory(this.directory.resolve("image-cache"));
        final boolean previousPolicy = ImageIO.getUseCache();
        final var previousDirectory = ImageIO.getCacheDirectory();
        try {
            ImageIO.setCacheDirectory(cache.toFile());
            ImageIO.setUseCache(true);
            Files.delete(cache);
            final Map<String, byte[]> textures = new HashMap<>();
            UiTextures.load(Map.of("textures/ui/test.png", png), textures);
            assertArrayEquals(png, textures.get("textures/ui/test.png"));
            assertTrue(ImageIO.getUseCache());
            assertEquals(cache.toFile(), ImageIO.getCacheDirectory());
        } finally {
            ImageIO.setCacheDirectory(previousDirectory);
            ImageIO.setUseCache(previousPolicy);
        }
    }

}
