/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class PreparedUiImagesTest {

    @TempDir
    Path directory;

    @Test
    void generatedImagesMatchTheDecoderAndCannotBeMutatedOrReusedForChangedSources() throws Exception {
        final byte[] tga = image();
        final Path source = this.directory.resolve("native.zip");
        Files.write(source, zip(Map.of("library/vanilla/textures/test.tga", tga,
                "library/vanilla_1.20/textures/test.tga", tga.clone())));
        final Path first = this.directory.resolve("first.zip");
        final Path second = this.directory.resolve("second.zip");
        UiImageGenerator.generate(source, first);
        UiImageGenerator.generate(source, second);
        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(second));
        assertEquals(2, files(Files.readAllBytes(first)).size());
        final var catalog = PreparedUiImages.read(Files.newInputStream(first));
        final byte[] expected = new Content.LazyImage(tga, "tga").getPngBytes();
        assertArrayEquals(expected, catalog.find(tga));
        final byte[] exposed = catalog.find(tga);
        exposed[0] = 0;
        assertArrayEquals(expected, catalog.find(tga));
        final byte[] changed = tga.clone();
        changed[changed.length - 1] = 0;
        assertNull(catalog.find(changed));
        assertFalse(Arrays.equals(expected, new Content.LazyImage(changed, "tga").getPngBytes()));
    }

    @Test
    void missingCorruptOrOversizedOptionalCatalogsRequestOrdinaryConversion() throws Exception {
        final byte[] tga = image();
        final Path source = this.directory.resolve("native.zip");
        final Path prepared = this.directory.resolve("prepared.zip");
        Files.write(source, zip(Map.of("textures/test.tga", tga)));
        UiImageGenerator.generate(source, prepared);
        final Map<String, byte[]> files = files(Files.readAllBytes(prepared));
        final String imagePath = files.keySet().stream().filter(path -> path.endsWith(".png")).findFirst().orElseThrow();
        assertNull(PreparedUiImages.read(null).find(tga));
        final byte[] corrupt = files.get(imagePath).clone();
        corrupt[corrupt.length - 1] ^= 1;
        assertNull(PreparedUiImages.read(new ByteArrayInputStream(zip(Map.of("0-index", files.get("0-index"), imagePath, corrupt)))).find(tga));
        assertNull(PreparedUiImages.read(new ByteArrayInputStream(zip(Map.of("0-index", files.get("0-index"))))).find(tga));
        final byte[] tooMany = files.get("0-index").clone();
        ByteBuffer.wrap(tooMany).putInt(40, PreparedUiImages.MAX_IMAGES + 1);
        assertNull(PreparedUiImages.read(new ByteArrayInputStream(zip(Map.of("0-index", tooMany)))).find(tga));
        final byte[] oversized = files.get("0-index").clone();
        ByteBuffer.wrap(oversized).putInt(108, Integer.MAX_VALUE);
        assertNull(PreparedUiImages.read(new ByteArrayInputStream(zip(Map.of("0-index", oversized)))).find(tga));
    }

    @Test
    void unsupportedNativeImagesDoNotPreventPreparingUnrelatedTextures() throws Exception {
        final byte[] valid = image();
        final byte[] unsupported = valid.clone();
        unsupported[2] = 1;
        final Path source = this.directory.resolve("native.zip");
        final Path prepared = this.directory.resolve("prepared.zip");
        Files.write(source, zip(Map.of("textures/valid.tga", valid, "textures/unsupported.tga", unsupported)));
        UiImageGenerator.generate(source, prepared);
        final var catalog = PreparedUiImages.read(Files.newInputStream(prepared));
        assertNotNull(catalog.find(valid));
        assertNull(catalog.find(unsupported));
    }

    private static byte[] image() {
        final byte[] tga = new byte[26];
        tga[2] = 2;
        tga[12] = 2;
        tga[14] = 1;
        tga[16] = 32;
        tga[17] = 0x30;
        for (int i = 18; i < tga.length; i++) {
            tga[i] = (byte) (i * 7);
        }
        return tga;
    }

    private static byte[] zip(final Map<String, byte[]> files) throws Exception {
        final var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            if (files.containsKey("0-index")) {
                zip.putNextEntry(new ZipEntry("0-index"));
                zip.write(files.get("0-index"));
                zip.closeEntry();
            }
            for (final var entry : files.entrySet()) {
                if (entry.getKey().equals("0-index")) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Map<String, byte[]> files(final byte[] bytes) throws Exception {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                files.put(entry.getName(), zip.readAllBytes());
            }
        }
        return files;
    }

}
