/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UiPreparedLayerTest {

    @TempDir
    Path directory;

    @Test
    void restoredLayersKeepDefinitionAndImageBytesIndependentOfEachJoin() {
        final var store = new UiPreparedLayer.Store(4096, 16384, 4);
        final String key = key("first");
        final var initial = store.get(key, this.directory, () -> layer(7)).copy();
        initial.documents().get("ui/example.json")[0] = 0;
        initial.textures().get("textures/ui/example.png")[0] = 99;

        final var cached = store.get(key, this.directory, () -> {
            throw new AssertionError("Reprepared a memory hit");
        });
        assertArrayEquals(layer(7).documents().get("ui/example.json"), cached.documents().get("ui/example.json"));
        assertArrayEquals(new byte[]{7}, cached.textures().get("textures/ui/example.png"));

        final var reopened = new UiPreparedLayer.Store(4096, 16384, 4)
                .get(key, this.directory, () -> {
                    throw new AssertionError("Reprepared a disk hit");
                });
        assertArrayEquals(cached.documents().get("ui/example.json"), reopened.documents().get("ui/example.json"));
        assertArrayEquals(new byte[]{7}, reopened.textures().get("textures/ui/example.png"));
    }

    @Test
    void corruptOrUnavailableDiskCacheFallsBackToSourcePreparation() throws Exception {
        final String key = key("corrupt");
        new UiPreparedLayer.Store(4096, 16384, 4).get(key, this.directory, () -> layer(1));
        Files.write(this.directory.resolve(key + ".bin"), new byte[]{1, 2, 3});
        final var recovered = new UiPreparedLayer.Store(4096, 16384, 4).get(key, this.directory, () -> layer(2));
        assertArrayEquals(new byte[]{2}, recovered.textures().get("textures/ui/example.png"));
        final Path file = this.directory.resolve("not-a-directory");
        Files.write(file, new byte[]{1});
        final var unavailable = new UiPreparedLayer.Store(4096, 16384, 4).get(key, file, () -> layer(3));
        assertArrayEquals(new byte[]{3}, unavailable.textures().get("textures/ui/example.png"));
    }

    @Test
    void budgetsEvictPreparedResourcesAndEvictedEntriesCanBePreparedAgain() throws Exception {
        final long budget = layer(1).weight() + 1;
        final var store = new UiPreparedLayer.Store(budget, 16384, 1);
        final String first = key("first");
        final String second = key("second");
        store.get(first, this.directory, () -> layer(1));
        store.get(second, this.directory, () -> layer(2));
        assertFalse(Files.exists(this.directory.resolve(first + ".bin")));
        final var builds = new AtomicInteger();
        final var result = store.get(first, this.directory, () -> {
            builds.incrementAndGet();
            return layer(4);
        });
        assertEquals(1, builds.get());
        assertArrayEquals(new byte[]{4}, result.textures().get("textures/ui/example.png"));
    }

    @Test
    void reorderedFilesReusePreparationButChangedBytesCannotRestoreOldResources() {
        final var store = new UiPreparedLayer.Store(16384, 0, 8);
        final var original = new LinkedHashMap<String, byte[]>();
        original.put("ui/first.json", new byte[]{1});
        original.put("ui/second.json", new byte[]{2});
        final var reversed = new LinkedHashMap<String, byte[]>();
        reversed.put("ui/second.json", new byte[]{2});
        reversed.put("ui/first.json", new byte[]{1});
        final var changed = new LinkedHashMap<>(original);
        changed.put("ui/first.json", new byte[]{3});
        store.get(UiPreparedLayer.fingerprint(original, Map.of()), null, () -> layer(1));
        final var reordered = store.get(UiPreparedLayer.fingerprint(reversed, Map.of()), null, () -> layer(2));
        final var updated = store.get(UiPreparedLayer.fingerprint(changed, Map.of()), null, () -> layer(3));
        assertArrayEquals(new byte[]{1}, reordered.textures().get("textures/ui/example.png"));
        assertArrayEquals(new byte[]{3}, updated.textures().get("textures/ui/example.png"));
    }

    @Test
    void normalizedLayerPreservesOverridesAcrossImageFormatsAndMetadata() {
        final var lower = new LinkedHashMap<String, byte[]>();
        lower.put("textures/ui/photo.jpg", new byte[]{1});
        lower.put("textures/ui/photo.json", new byte[]{2});
        UiTextures.merge(Map.of("textures/ui/photo.png", new byte[]{3}), Map.of("textures/ui/photo.png", new byte[]{3}), lower);
        assertFalse(lower.containsKey("textures/ui/photo.jpg"));
        assertArrayEquals(new byte[]{3}, lower.get("textures/ui/photo.png"));
        assertArrayEquals(new byte[]{2}, lower.get("textures/ui/photo.json"));

        final var source = new LinkedHashMap<String, byte[]>();
        source.put("textures/ui/b.png", new byte[]{4});
        source.put("textures/ui/a.png", new byte[]{5});
        final var prepared = new LinkedHashMap<String, byte[]>();
        prepared.put("textures/ui/a.png", new byte[]{5});
        prepared.put("textures/ui/b.png", new byte[]{4});
        final var ordered = new LinkedHashMap<String, byte[]>();
        UiTextures.merge(source, prepared, ordered);
        assertEquals(List.of("textures/ui/b.png", "textures/ui/a.png"), List.copyOf(ordered.keySet()));
    }

    private static UiPreparedLayer.Prepared layer(final int marker) {
        return new UiPreparedLayer.Prepared(Map.of("ui/example.json",
                "{\"namespace\":\"example\",\"root\":{\"type\":\"label\",\"text\":\"Caption\"}}".getBytes(StandardCharsets.UTF_8)),
                Map.of("textures/ui/example.png", new byte[]{(byte) marker}));
    }

    private static String key(final String value) {
        return UiPreparedLayer.fingerprint(Map.of("ui/example.json", value.getBytes(StandardCharsets.UTF_8)), Map.of());
    }

}
