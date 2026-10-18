/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack;

import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.SubpackContent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;

/** Native actor resources in resolved pack order, including their server or built-in provenance. */
public final class NativeActorLibrary {

    private static final int MAX_PACKS = 4096;

    /** Complete source context and the existing actor view, without compression for local consumers. */
    public static List<Layer> resources(final Collection<ResourcePack> bottomToTop, final Predicate<ResourcePack> server) throws IOException {
        final List<ResourcePack> packs = List.copyOf(bottomToTop);
        final List<Map<String, byte[]>> sources = NativeResourceArchive.select(packs.stream().map(pack -> source(pack.content())).toList(),
                ignored -> true, List.of(), List.of(""));
        final List<Layer> layers = new ArrayList<>(packs.size());
        for (int index = 0; index < packs.size(); index++) {
            final ResourcePack pack = packs.get(index);
            layers.add(layer(server.test(pack), sources.get(index), selection(pack.content())));
        }
        return List.copyOf(layers);
    }

    static Content source(final Content content) {
        return content instanceof SubpackContent selected ? selected.source() : content;
    }

    static String selection(final Content content) throws IOException {
        final String selection = content instanceof SubpackContent selected ? selected.selectedSubpack() : "";
        validateSelection(selection);
        return selection;
    }

    private static void validateSelection(final String selection) throws IOException {
        if (!selection.isEmpty()) {
            NativeResourceArchive.validatePath(selection, ignored -> true);
        }
    }

    static Layer layer(final boolean server, final Map<String, byte[]> source, final String selection) throws IOException {
        validateSelection(selection);
        if (selection.isEmpty() && source.keySet().stream().allMatch(path -> !path.startsWith("subpacks/") && resource(path))) {
            return new Layer(server, source, source, selection);
        }
        final Map<String, byte[]> effective = new LinkedHashMap<>();
        source.forEach((path, bytes) -> {
            if (!path.startsWith("subpacks/") && resource(path)) {
                effective.put(path, bytes);
            }
        });
        if (!selection.isEmpty()) {
            final String prefix = "subpacks/" + selection + '/';
            source.forEach((path, bytes) -> {
                if (path.startsWith(prefix) && resource(path.substring(prefix.length()))) {
                    effective.put(path.substring(prefix.length()), bytes);
                }
            });
        }
        return new Layer(server, effective, source, selection);
    }

    /** Shares effect dependencies while preserving empty layers and excluding actor-only definitions. */
    public static List<Map<String, byte[]>> effects(final List<Layer> layers) throws IOException {
        final List<Content> packs = new ArrayList<>(layers.size());
        for (final Layer layer : layers) {
            final InMemoryContent content = new InMemoryContent();
            layer.resources().forEach(content::put);
            packs.add(content);
        }
        return NativeResourceArchive.select(packs, NativeActorLibrary::effectResource, List.of("sounds.json"),
                List.of(".json", ".png", ".tga", ".ogg", ".fsb", ".wav", ".lang"));
    }

    private static boolean effectResource(final String path) {
        return path.equals("sounds.json")
                || path.startsWith("sounds/") && (path.endsWith(".json") || path.endsWith(".ogg") || path.endsWith(".fsb") || path.endsWith(".wav"))
                || path.startsWith("texts/") && path.endsWith(".lang")
                || path.endsWith(".json") && (path.startsWith("particles/") || path.startsWith("render_controllers/"))
                || path.endsWith(".png") || path.endsWith(".tga");
    }

    static List<Layer> decodePacks(final List<PackedLayer> packs) throws IOException {
        if (packs.size() > MAX_PACKS) {
            throw new IOException("Too many native source packs");
        }
        final List<Layer> layers = new ArrayList<>(packs.size());
        for (final PackedLayer pack : packs) {
            final byte[] archive = pack.archive();
            NativeResourceArchive.validateSourceDirectory(archive);
            final Map<String, byte[]> source = new LinkedHashMap<>();
            try (var channel = new SeekableInMemoryByteChannel(archive);
                 var zip = ZipFile.builder().setSeekableByteChannel(channel).get()) {
                final var entries = zip.getEntriesInPhysicalOrder();
                while (entries.hasMoreElements()) {
                    final var entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    final String path = entry.getName().replace('\\', '/').replaceAll("/{2,}", "/");
                    NativeResourceArchive.validatePath(path, ignored -> true);
                    if (entry.getSize() < 0 || entry.getSize() > Integer.MAX_VALUE - 8) {
                        throw new IOException("Invalid native source file size");
                    }
                    try (var input = new CheckedInputStream(zip.getInputStream(entry), new CRC32())) {
                        final byte[] bytes = input.readNBytes((int) entry.getSize() + 1);
                        if (bytes.length != entry.getSize() || input.getChecksum().getValue() != entry.getCrc()) {
                            throw new IOException("Corrupt native source file");
                        }
                        // ZipContent accepts the final occurrence of a normalized path too.
                        source.put(path, bytes);
                    }
                }
            }
            if (!source.containsKey("manifest.json") && !source.containsKey("pack_manifest.json")) {
                throw new IOException("Missing native source manifest");
            }
            layers.add(layer(pack.server(), source, pack.selectedSubpack()));
        }
        return List.copyOf(layers);
    }

    private static boolean resource(final String path) {
        if (path.equals("manifest.json") || path.equals("pack_manifest.json") || path.equals("sounds.json")) {
            return true;
        }
        if (path.endsWith(".png") || path.endsWith(".tga") || path.endsWith(".jpg")) {
            return true;
        }
        if (path.startsWith("sounds/") && (path.endsWith(".ogg") || path.endsWith(".fsb") || path.endsWith(".wav"))) {
            return true;
        }
        if (path.startsWith("texts/") && path.endsWith(".lang") || path.startsWith("materials/") && path.endsWith(".material")) {
            return true;
        }
        return path.endsWith(".json") && List.of("entity/", "attachables/", "models/", "animations/", "animation_controllers/",
                "render_controllers/", "particles/", "sounds/", "textures/", "items/").stream().anyMatch(path::startsWith);
    }

    private NativeActorLibrary() {
    }

    public record Archive(BaseGameVersion version, List<Layer> layers) {
        public Archive {
            Objects.requireNonNull(version);
            layers = List.copyOf(layers);
        }
    }

    public record Layer(boolean server, Map<String, byte[]> resources, Map<String, byte[]> sourceResources, String selectedSubpack) {
        public Layer(final boolean server, final Map<String, byte[]> resources) {
            this(server, resources, resources, "");
        }

        public Layer {
            final boolean sameView = resources == sourceResources;
            resources = Map.copyOf(resources);
            sourceResources = sameView ? resources : Map.copyOf(sourceResources);
        }

        /**
         * The selected-subpack view of the complete source, limited to accepted paths. It shares the source arrays,
         * so consumers that need other files read them here instead of widening the actor view.
         */
        public Map<String, byte[]> selectedFiles(final Predicate<String> include) {
            final Map<String, byte[]> result = new LinkedHashMap<>();
            this.sourceResources.forEach((path, bytes) -> {
                if (!path.startsWith("subpacks/") && include.test(path)) {
                    result.put(path, bytes);
                }
            });
            if (!this.selectedSubpack.isEmpty()) {
                final String prefix = "subpacks/" + this.selectedSubpack + '/';
                this.sourceResources.forEach((path, bytes) -> {
                    if (path.startsWith(prefix) && include.test(path.substring(prefix.length()))) {
                        result.put(path.substring(prefix.length()), bytes);
                    }
                });
            }
            return result;
        }
    }

    record PackedLayer(boolean server, String selectedSubpack, byte[] archive) { }

}
