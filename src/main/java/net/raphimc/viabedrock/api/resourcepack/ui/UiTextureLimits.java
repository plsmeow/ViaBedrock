/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

/** Shared bounds for converted pack textures and their decoded client images. */
public final class UiTextureLimits {

    public static final int MAX_ENCODED_BYTES = 16 * 1024 * 1024;

    private static final int MAX_DIMENSION = 16384;
    private static final long MAX_PIXELS = 16L * 1024 * 1024;

    public static boolean supportsDimensions(final int width, final int height) {
        return width > 0 && height > 0 && width <= MAX_DIMENSION && height <= MAX_DIMENSION
                && (long) width * height <= MAX_PIXELS;
    }

    private UiTextureLimits() {
    }

}
