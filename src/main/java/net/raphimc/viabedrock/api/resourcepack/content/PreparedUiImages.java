/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.content;

import net.raphimc.viabedrock.api.resourcepack.ui.UiTextureLimits;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.ZipInputStream;

/** Optional, content-addressed build output. Runtime pack selection and source admission remain with the caller. */
public final class PreparedUiImages {

    public static final String RESOURCE = "/assets/viabedrock/builtin_ui_images.zip";
    public static final int MAGIC = 0x5549504E;
    public static final int FORMAT = 1;
    public static final int MAX_IMAGES = 32768;
    public static final int MAX_TOTAL_BYTES = 64 << 20;
    private static final int INDEX_HEADER_BYTES = 44;
    private static final int INDEX_ENTRY_BYTES = 68;
    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    private PreparedUiImages() {
    }

    /** Returns independently owned PNG bytes, or null when ordinary conversion is needed. */
    public static byte[] find(final byte[] source) {
        return Builtin.CATALOG.find(source);
    }

    /** An absent or damaged optional catalog must not prevent normal image conversion. Closes the supplied input. */
    public static Catalog read(final InputStream source) {
        if (source == null) {
            return Catalog.EMPTY;
        }
        try (ZipInputStream zip = new ZipInputStream(source)) {
            final var indexEntry = zip.getNextEntry();
            if (indexEntry == null || !indexEntry.getName().equals("0-index") || indexEntry.isDirectory()) {
                return Catalog.EMPTY;
            }
            final byte[] indexBytes = zip.readNBytes(INDEX_HEADER_BYTES + MAX_IMAGES * INDEX_ENTRY_BYTES + 1);
            final Map<String, Expected> expected = new HashMap<>();
            try (var index = new DataInputStream(new ByteArrayInputStream(indexBytes))) {
                if (index.readInt() != MAGIC || index.readInt() != FORMAT) {
                    return Catalog.EMPTY;
                }
                // Packaging checks this source-bundle digest. Runtime lookup matches each complete source image.
                index.skipNBytes(32);
                final int count = index.readInt();
                if (count < 0 || count > MAX_IMAGES || index.available() != count * INDEX_ENTRY_BYTES) {
                    return Catalog.EMPTY;
                }
                long total = 0;
                for (int i = 0; i < count; i++) {
                    final String key = HexFormat.of().formatHex(index.readNBytes(32));
                    final byte[] hash = index.readNBytes(32);
                    final int length = index.readInt();
                    total += length;
                    if (length < 33 || length > UiTextureLimits.MAX_ENCODED_BYTES || total > MAX_TOTAL_BYTES
                            || expected.putIfAbsent(key + ".png", new Expected(hash, length)) != null) {
                        return Catalog.EMPTY;
                    }
                }
            }
            final Map<String, byte[]> images = new HashMap<>();
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                final Expected image = expected.remove(entry.getName());
                if (image == null || entry.isDirectory()) {
                    return Catalog.EMPTY;
                }
                final byte[] png = zip.readNBytes(image.length() + 1);
                if (png.length != image.length() || !Arrays.equals(digest(png), image.hash()) || !validPng(png)) {
                    return Catalog.EMPTY;
                }
                images.put(entry.getName().substring(0, 64), png);
            }
            return expected.isEmpty() ? new Catalog(images) : Catalog.EMPTY;
        } catch (final IOException | RuntimeException malformed) {
            return Catalog.EMPTY;
        }
    }

    private static boolean validPng(final byte[] png) {
        return png.length >= 33 && Arrays.equals(PNG_SIGNATURE, Arrays.copyOf(png, 8))
                && ByteBuffer.wrap(png).getInt(8) == 13 && ByteBuffer.wrap(png).getInt(12) == 0x49484452
                && UiTextureLimits.supportsDimensions(ByteBuffer.wrap(png).getInt(16), ByteBuffer.wrap(png).getInt(20));
    }

    static byte[] digest(final byte[] source) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(source);
        } catch (final NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    private record Expected(byte[] hash, int length) {
    }

    private static final class Builtin {
        private static final Catalog CATALOG = read(PreparedUiImages.class.getResourceAsStream(RESOURCE));
    }

    public static final class Catalog {
        private static final Catalog EMPTY = new Catalog(Map.of());
        private final Map<String, byte[]> images;

        private Catalog(final Map<String, byte[]> images) {
            this.images = Map.copyOf(images);
        }

        public byte[] find(final byte[] source) {
            if (this.images.isEmpty() || source.length < 18 || source.length > UiTextureLimits.MAX_ENCODED_BYTES) {
                return null;
            }
            final byte[] png = this.images.get(HexFormat.of().formatHex(digest(source)));
            if (png == null || ByteBuffer.wrap(png).getInt(16) != (Byte.toUnsignedInt(source[12]) | Byte.toUnsignedInt(source[13]) << 8)
                    || ByteBuffer.wrap(png).getInt(20) != (Byte.toUnsignedInt(source[14]) | Byte.toUnsignedInt(source[15]) << 8)) {
                return null;
            }
            return png.clone();
        }
    }

}
