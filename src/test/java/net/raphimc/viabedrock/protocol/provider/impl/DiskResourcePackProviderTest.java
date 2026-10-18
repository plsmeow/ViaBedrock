/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.provider.impl;

import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DiskResourcePackProviderTest {

    @TempDir
    Path directory;

    @Test
    void savingAboveTheDiskBudgetEvictsLeastRecentlyUsedArchivesAndKeepsRecentlyLoadedOnes() throws Exception {
        final DiskResourcePackProvider provider = new DiskResourcePackProvider(() -> this.directory);
        final ResourcePack first = pack((byte) 1);
        final ResourcePack second = pack((byte) 2);
        final ResourcePack third = pack((byte) 3);
        provider.save(first, "first");
        provider.save(second, "second");
        this.age(2);
        provider.load(first.key(), "first");

        // Room for the new archive in both layouts and one more archive.
        provider.maxDiskBytes = 2L * third.content().toZip().length + first.content().toZip().length;
        provider.save(third, "third");

        assertTrue(provider.has(first.key(), "first"), "a source archive loaded since the older saves stays");
        assertFalse(provider.has(second.key(), "second"));
        assertThrows(Exception.class, () -> provider.loadAny(second.key()));
        assertThrows(Exception.class, () -> provider.loadAny(first.key()), "the unused key archive of the loaded pack is older");
        assertTrue(provider.has(third.key(), "third"));
        assertEquals(third.key(), provider.loadAny(third.key()).key());
    }

    private void age(final int hours) throws Exception {
        final FileTime old = FileTime.fromMillis(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(hours));
        try (var paths = Files.walk(this.directory)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                Files.setLastModifiedTime(path, old);
            }
        }
    }

    private static ResourcePack pack(final byte data) {
        final InMemoryContent content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID() + "\",\"version\":[1,0,0],\"name\":\"test\"}}");
        content.put("assets/example", new byte[]{data});
        return new ResourcePack(content);
    }

}
