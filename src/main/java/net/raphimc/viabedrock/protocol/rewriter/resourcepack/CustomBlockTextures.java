/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Reuses decoded images and alpha summaries for one block compilation or conversion pass. */
public final class CustomBlockTextures {

    private final ResourcePackStorage storage;
    private final Map<String, Content.LazyImage> images = new HashMap<>();
    private final Map<Content.LazyImage, Transparency> transparency = new IdentityHashMap<>();

    public CustomBlockTextures(final ResourcePackStorage storage) {
        this.storage = storage;
    }

    public Content.LazyImage get(final String texture) {
        final String path = this.storage.getTextures().terrainTextures().get(texture);
        if (path == null) {
            return null;
        }
        if (!this.images.containsKey(path)) {
            this.images.put(path, this.find(path));
        }
        return this.images.get(path);
    }

    public boolean hasOpaquePixels(final Content.LazyImage texture) {
        return texture != null && this.transparency.computeIfAbsent(texture, CustomBlockTextures::analyze).opaque();
    }

    public boolean hasVisiblePixels(final Content.LazyImage texture, final String method) {
        return texture == null || method.equals("opaque")
                || this.transparency.computeIfAbsent(texture, CustomBlockTextures::analyze).visible(method);
    }

    private Content.LazyImage find(final String path) {
        for (ResourcePack pack : this.storage.getPackStackTopToBottom()) {
            final Content.LazyImage image = pack.content().getShortnameImage(path);
            if (image != null) {
                return image;
            }
        }
        return null;
    }

    static Transparency analyze(final Content.LazyImage texture) {
        final BufferedImage image;
        try {
            image = texture.getImage();
        } catch (final RuntimeException e) {
            return new Transparency(false, -1);
        }
        if (image == null) {
            return new Transparency(false, -1);
        }
        if (!image.getColorModel().hasAlpha()) {
            return new Transparency(true, 255);
        }
        boolean opaque = true;
        int maximumAlpha = 0;
        final int[] row = new int[image.getWidth()];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getRGB(0, y, row.length, 1, row, 0, row.length);
            for (int pixel : row) {
                final int alpha = pixel >>> 24;
                opaque &= alpha == 255;
                maximumAlpha = Math.max(maximumAlpha, alpha);
            }
            if (!opaque && maximumAlpha == 255) {
                break;
            }
        }
        return new Transparency(opaque, maximumAlpha);
    }

    record Transparency(boolean opaque, int maximumAlpha) {

        boolean visible(final String method) {
            return this.maximumAlpha == -1 || this.maximumAlpha >= (method.startsWith("alpha_test") ? 128 : 1);
        }
    }

}
