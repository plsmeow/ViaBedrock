/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.api.model.CustomBlockOffset;
import net.raphimc.viabedrock.api.model.CustomBlockCulling;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.storage.VoxelShapeRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockVisualCacheTest {

    @TempDir
    Path directory;

    @Test
    void changedServerVoxelGridsRecompileCullingAfterReopeningTheCache() throws Exception {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"name\":\"grid\",\"uuid\":\"20bf2796-63a5-405d-9c62-ef01507c580a\",\"version\":[1,0,0]}}");
        content.putString("textures/terrain_texture.json", "{\"texture_data\":{\"skin\":{\"textures\":\"textures/blocks/skin\"}}}");
        content.putPngImage("textures/blocks/skin.png", new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
        content.putString("models/blocks/probe.json", """
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.probe","texture_width":16,"texture_height":16},
                "bones":[{"name":"body","cubes":[{"origin":[-8,0,-8],"size":[16,16,16],"uv":[0,0]}]}]}]}
                """);
        final var storage = new ResourcePackStorage(List.of(new ResourcePack(content)));
        final var geometry = new CompoundTag();
        geometry.putString("identifier", "geometry.probe");
        geometry.putString("culling_shape", "probe:shape");
        final var material = new CompoundTag();
        material.putString("texture", "skin");
        final var materials = new CompoundTag();
        materials.put("*", material);
        final var components = new CompoundTag();
        components.put("minecraft:geometry", geometry);
        components.put("minecraft:material_instances", materials);
        final var properties = new BlockProperties[]{new BlockProperties("probe:block", components)};
        final var half = shape((byte) 1, .5F);
        final var empty = shape((byte) 0, .5F);
        final var original = new VoxelShapeRegistry.Snapshot(List.of(half, empty), Map.of("probe:shape", 0, "probe:alias", 1), 1);
        storage.setVoxelShapes(original);
        final String key = CustomBlockVisualCache.fingerprint(storage, properties, List.of(3));
        final var first = new CustomBlockVisualCache.Store(0, 1 << 20, 8).get(key, this.directory, () -> compile(storage, components));
        final var halfSlice = List.of(new CustomBlockCulling.Rectangle(0, 0, .5, 1));
        assertEquals(halfSlice, culling(first).slice(CustomBlockCulling.Direction.DOWN));
        final var reordered = new LinkedHashMap<String, Integer>();
        reordered.put("probe:alias", 1);
        reordered.put("probe:shape", 0);
        storage.setVoxelShapes(new VoxelShapeRegistry.Snapshot(original.shapes(), reordered, 1));
        final var reopened = new CustomBlockVisualCache.Store(0, 1 << 20, 8);
        assertEquals(first, reopened.get(CustomBlockVisualCache.fingerprint(storage, properties, List.of(3)), this.directory, () -> {
            throw new AssertionError("Recompiled an identical grid with reordered names");
        }));
        final var changes = List.of(
                new VoxelShapeRegistry.Snapshot(List.of(empty, empty), original.names(), 1),
                new VoxelShapeRegistry.Snapshot(List.of(shape((byte) 1, 1F), empty), original.names(), 1),
                new VoxelShapeRegistry.Snapshot(original.shapes(), Map.of("probe:shape", 1, "probe:alias", 0), 1));
        for (int index = 0; index < changes.size(); index++) {
            storage.setVoxelShapes(changes.get(index));
            final var current = reopened.get(CustomBlockVisualCache.fingerprint(storage, properties, List.of(3)), this.directory,
                    () -> compile(storage, components));
            assertEquals(index == 1 ? List.of(new CustomBlockCulling.Rectangle(0, 0, 1, 1)) : List.of(),
                    culling(current).slice(CustomBlockCulling.Direction.DOWN));
        }
    }

    private static VoxelShapeRegistry.Shape shape(final byte cells, final float width) {
        return new VoxelShapeRegistry.Shape(1, 1, 1, new byte[]{cells}, List.of(0F, width), List.of(0F, 1F), List.of(0F, 1F));
    }

    private static CustomBlockVisualCache.Snapshot compile(final ResourcePackStorage storage, final CompoundTag components) {
        return new CustomBlockVisualCache.Snapshot(Map.of(3, CustomBlockModel.compile(storage, "probe:block", 3, components)), Map.of("probe:block", 3));
    }

    private static CustomBlockCulling.Definition culling(final CustomBlockVisualCache.Snapshot snapshot) {
        return CustomBlockCulling.decode(CustomBlockCulling.encode(snapshot.visuals())).get(3);
    }

    @Test
    void memoryAndReopenedDiskReuseCompleteImmutableVisuals() {
        final var original = snapshot("probe:block");
        final String key = "a".repeat(64);
        final var store = new CustomBlockVisualCache.Store(1 << 20, 1 << 20, 2);
        assertEquals(original, store.get(key, this.directory, () -> original));
        final var memory = store.get(key, this.directory, () -> {
            throw new AssertionError("Recompiled a memory hit");
        });
        assertThrows(UnsupportedOperationException.class, () -> memory.visuals().clear());
        assertThrows(UnsupportedOperationException.class, () -> memory.mappings().put("another:block", 3));
        assertThrows(UnsupportedOperationException.class, () -> memory.visuals().get(3).textures().clear());
        final var reopened = new CustomBlockVisualCache.Store(1 << 20, 1 << 20, 2).get(key, this.directory, () -> {
            throw new AssertionError("Recompiled a disk hit");
        });
        assertEquals(original, reopened);
    }

    @Test
    void evictedCorruptAndUnavailableEntriesCompileFromCurrentInputs() throws Exception {
        final String first = "a".repeat(64);
        final String second = "b".repeat(64);
        final var store = new CustomBlockVisualCache.Store(0, 1 << 20, 1);
        store.get(first, this.directory, () -> snapshot("probe:first"));
        store.get(second, this.directory, () -> snapshot("probe:second"));
        assertFalse(Files.exists(this.directory.resolve(first + ".bin")));
        Files.write(this.directory.resolve(second + ".bin"), new byte[]{1, 2, 3});
        final var builds = new AtomicInteger();
        assertEquals(snapshot("probe:current"), store.get(second, this.directory, () -> {
            builds.incrementAndGet();
            return snapshot("probe:current");
        }));
        assertEquals(1, builds.get());
        final Path unavailable = this.directory.resolve("file");
        Files.write(unavailable, new byte[]{1});
        assertEquals(snapshot("probe:available"), store.get(first, unavailable, () -> snapshot("probe:available")));
    }

    @Test
    void changedDefinitionsResourcesAndCarrierRegistrationsCannotReuseOldVisuals() throws Exception {
        final ResourcePackStorage storage = storage(1);
        final var properties = new CompoundTag();
        properties.putInt("typed", 1);
        final var changedType = new CompoundTag();
        changedType.putByte("typed", (byte) 1);
        final var first = new BlockProperties[]{new BlockProperties("probe:block", properties)};
        final var second = new BlockProperties[]{new BlockProperties("probe:block", changedType)};
        final var store = new CustomBlockVisualCache.Store(1 << 20, 0, 8);
        final String originalKey = CustomBlockVisualCache.fingerprint(storage, first, List.of(3));
        store.get(originalKey, null, () -> snapshot("probe:original"));
        for (final String key : List.of(CustomBlockVisualCache.fingerprint(storage, second, List.of(3)),
                CustomBlockVisualCache.fingerprint(storage(2), first, List.of(3)),
                CustomBlockVisualCache.fingerprint(storage, first, List.of(4)))) {
            assertEquals(snapshot("probe:changed"), store.get(key, null, () -> snapshot("probe:changed")));
        }
        assertEquals(snapshot("probe:original"), store.get(originalKey, null, () -> {
            throw new AssertionError("Recompiled unchanged inputs");
        }));
    }

    @Test
    void snapshotDoesNotRetainMutableInputMaps() {
        final var source = snapshot("probe:block");
        final var visuals = new HashMap<>(source.visuals());
        final var mappings = new HashMap<>(source.mappings());
        final var retained = new CustomBlockVisualCache.Snapshot(visuals, mappings);
        visuals.clear();
        mappings.clear();
        assertEquals(source, retained);
    }

    private static CustomBlockVisualCache.Snapshot snapshot(final String name) {
        final var visual = new CustomBlockVisual(name, 3, "tile", "{\"elements\":[]}", "alpha_test",
                List.of(new CustomBlockVisual.Box(0, 0, 0, 1, .5, 1)), List.of(), false, 2, 3,
                Map.of("all", "tile"), Map.of("all", "alpha_test"), CustomBlockOffset.NONE);
        return new CustomBlockVisualCache.Snapshot(Map.of(3, visual), Map.of(name, 3));
    }

    private static ResourcePackStorage storage(final int pixel) {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"name\":\"cache\",\"uuid\":\"20bf2796-63a5-405d-9c62-ef01507c580a\",\"version\":[1,0,0]}}");
        content.put("textures/blocks/probe.png", new byte[]{(byte) pixel});
        return new ResourcePackStorage(List.of(new ResourcePack(content)));
    }

}
