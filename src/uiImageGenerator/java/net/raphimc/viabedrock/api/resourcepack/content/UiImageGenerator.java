/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.content;

import net.raphimc.viabedrock.api.resourcepack.ui.UiTextureLimits;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Prepares only fixed bundled images, using the same TGA decoder and PNG writer as ordinary conversion. */
public final class UiImageGenerator {

    private UiImageGenerator() {
    }

    public static void main(final String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Expected native image bundle and output catalog paths");
        }
        generate(Path.of(args[0]), Path.of(args[1]));
    }

    public static void generate(final Path source, final Path destination) throws Exception {
        final Map<String, byte[]> images = new TreeMap<>();
        long total = 0;
        try (var zip = new ZipInputStream(Files.newInputStream(source))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.isDirectory() || !entry.getName().endsWith(".tga")) {
                    continue;
                }
                final byte[] tga = zip.readNBytes(UiTextureLimits.MAX_ENCODED_BYTES + 1);
                if (tga.length > UiTextureLimits.MAX_ENCODED_BYTES) {
                    continue;
                }
                final String key = HexFormat.of().formatHex(PreparedUiImages.digest(tga));
                if (images.containsKey(key)) {
                    continue;
                }
                final byte[] png;
                try {
                    final var decoded = TgaImage.read(tga);
                    if (!UiTextureLimits.supportsDimensions(decoded.getWidth(), decoded.getHeight())) {
                        continue;
                    }
                    final var bytes = new ByteArrayOutputStream();
                    try (var output = new MemoryCacheImageOutputStream(bytes)) {
                        if (!ImageIO.write(decoded, "png", output)) {
                            throw new IOException("Missing PNG writer");
                        }
                    }
                    png = bytes.toByteArray();
                } catch (final IllegalArgumentException unsupported) {
                    // Unsupported native TGA forms remain on the ordinary runtime fallback path.
                    continue;
                }
                if (png.length > UiTextureLimits.MAX_ENCODED_BYTES) {
                    continue;
                }
                total += png.length;
                if (images.size() == PreparedUiImages.MAX_IMAGES || total > PreparedUiImages.MAX_TOTAL_BYTES) {
                    throw new IOException("Prepared UI images exceed catalog limits");
                }
                images.put(key, png);
            }
        }
        final MessageDigest sourceDigest = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(source), sourceDigest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        final var indexBytes = new ByteArrayOutputStream();
        try (var index = new DataOutputStream(indexBytes)) {
            index.writeInt(PreparedUiImages.MAGIC);
            index.writeInt(PreparedUiImages.FORMAT);
            index.write(sourceDigest.digest());
            index.writeInt(images.size());
            for (final var entry : images.entrySet()) {
                index.write(HexFormat.of().parseHex(entry.getKey()));
                index.write(PreparedUiImages.digest(entry.getValue()));
                index.writeInt(entry.getValue().length);
            }
        }
        Files.createDirectories(destination.toAbsolutePath().getParent());
        try (var zip = new ZipOutputStream(Files.newOutputStream(destination))) {
            put(zip, "0-index", indexBytes.toByteArray());
            for (final var entry : images.entrySet()) {
                put(zip, entry.getKey() + ".png", entry.getValue());
            }
        }
    }

    private static void put(final ZipOutputStream zip, final String name, final byte[] bytes) throws IOException {
        final var entry = new ZipEntry(name);
        entry.setTime(0);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        final var crc = new CRC32();
        crc.update(bytes);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

}
