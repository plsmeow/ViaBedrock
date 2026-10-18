/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.PreparedUiImages;

/** Normalizes a pack layer using the same image format priority as Bedrock content lookups, retaining JPEG encoding. */
final class UiTextures {

    private UiTextures() {
    }

    /**
     * Selects one accepted pack's UI texture files in sorted order, so the backend and a client reading the same pack
     * admit the same files regardless of how either one iterates the pack. Native Bedrock has no texture count limit.
     */
    static Map<String, byte[]> layer(final Collection<String> paths, final Function<String, byte[]> reader) {
        final List<String> sorted = new ArrayList<>(paths);
        Collections.sort(sorted);
        final Map<String, byte[]> result = new LinkedHashMap<>();
        for (final String path : sorted) {
            if (path.startsWith("textures/") && JsonUiProgram.safePath(path)) {
                final byte[] bytes = reader.apply(path);
                if (bytes != null && bytes.length <= UiTextureLimits.MAX_ENCODED_BYTES) {
                    result.put(path, bytes);
                }
            }
        }
        return result;
    }

    /** Applies a normalized layer with the same cross-format replacement as a source layer. */
    static void merge(final Map<String, byte[]> source, final Map<String, byte[]> prepared, final Map<String, byte[]> result) {
        final Set<String> images = new LinkedHashSet<>();
        for (final var entry : source.entrySet()) {
            final String path = entry.getKey();
            if (!path.startsWith("textures/") || !JsonUiProgram.safePath(path) || entry.getValue().length > UiTextureLimits.MAX_ENCODED_BYTES) {
                continue;
            }
            if (path.endsWith(".json")) {
                final byte[] metadata = prepared.get(path);
                if (metadata != null) {
                    result.put(path, metadata);
                }
            } else if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".tga")) {
                images.add(path.substring(0, path.length() - 4));
            }
        }
        for (final String basename : images) {
            final String path = prepared.containsKey(basename + ".jpg") ? basename + ".jpg" : basename + ".png";
            final byte[] image = prepared.get(path);
            if (image != null) {
                result.remove(basename + ".png");
                result.remove(basename + ".jpg");
                result.put(path, image);
            }
        }
    }

    static void load(final Map<String, byte[]> files, final Map<String, byte[]> result) {
        final Set<String> images = new LinkedHashSet<>();
        for (final var entry : files.entrySet()) {
            final String path = entry.getKey();
            if (!path.startsWith("textures/") || !JsonUiProgram.safePath(path)
                    || entry.getValue().length > UiTextureLimits.MAX_ENCODED_BYTES) {
                continue;
            }
            if (path.endsWith(".json")) {
                result.put(path, entry.getValue());
            } else if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".tga")) {
                images.add(path.substring(0, path.length() - 4));
            }
        }
        for (final String path : images) {
            for (final String format : List.of("png", "jpg", "tga")) {
                final byte[] bytes = files.get(path + "." + format);
                if (bytes == null || bytes.length > UiTextureLimits.MAX_ENCODED_BYTES) {
                    continue;
                }
                final byte[] encoded = encode(bytes, format);
                if (encoded != null) {
                    result.remove(path + ".png");
                    result.remove(path + ".jpg");
                    result.put(path + (format.equals("jpg") ? ".jpg" : ".png"), encoded);
                }
                break;
            }
        }
    }

    /**
     * Converts one native image as a UI texture, or returns null when the image is unusable. An unusable image cannot
     * prevent unrelated controls or textures from loading, and it never falls back to another format in the same layer.
     */
    static byte[] encode(final byte[] bytes, final String format) {
        try {
            validateDimensions(bytes, format);
            final Content.LazyImage image = new Content.LazyImage(bytes, format);
            final boolean jpeg = format.equals("jpg");
            if (jpeg && image.getImage() == null) {
                throw new IOException("Invalid UI JPEG");
            }
            final byte[] prepared = format.equals("tga") ? PreparedUiImages.find(bytes) : null;
            final byte[] encoded = prepared != null ? prepared : jpeg ? bytes : image.getPngBytes();
            return encoded.length <= UiTextureLimits.MAX_ENCODED_BYTES ? encoded : null;
        } catch (final IOException | RuntimeException malformed) {
            return null;
        }
    }

    private static void validateDimensions(final byte[] bytes, final String format) throws IOException {
        if (format.equals("tga")) {
            if (bytes.length < 18) {
                throw new IOException("Truncated UI texture");
            }
            validateDimensions(Byte.toUnsignedInt(bytes[12]) | Byte.toUnsignedInt(bytes[13]) << 8,
                    Byte.toUnsignedInt(bytes[14]) | Byte.toUnsignedInt(bytes[15]) << 8);
            return;
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            final var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IOException("Unsupported UI texture");
            }
            final var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                validateDimensions(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        }
    }

    private static void validateDimensions(final int width, final int height) throws IOException {
        if (!UiTextureLimits.supportsDimensions(width, height)) {
            throw new IOException("UI texture exceeds dimension limits");
        }
    }

}
