/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.api.resourcepack.http;

import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.api.resourcepack.BedrockResourcePackPayloads;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.CustomBlockProperties;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.ResourcePackExecutor;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.SubpackContent;
import net.raphimc.viabedrock.api.util.FileSystemUtil;
import net.raphimc.viabedrock.platform.ViaBedrockConfig;
import net.raphimc.viabedrock.protocol.rewriter.ResourcePackRewriter;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;

public class ConvertedResourcePackCache {

    private static final int ZIP_FORMAT_VERSION = 2;
    private static final String CONVERSION_VERSION = "native-appearance-rendering-metadata-offsets-and-forms-17";
    // Advance when the set or format of emitted resources changes independently of converter profiles.
    private static final int RESOURCE_FORMAT_VERSION = 15;

    private final Path directory;
    private final String conversionVersion;
    private final ViaBedrockConfig.PackCacheMode mode;
    private final Function<ResourcePackStorage, Content> converter;
    private static final int MAX_COMPLETED_PACKS = 4;
    private static final long MAX_COMPLETED_BYTES = 64L * 1024 * 1024;
    // Keep about ten converted server packs of the largest recorded size, about 100 MB each.
    private static final long MAX_DISK_BYTES = 1L << 30;
    // Java clients request an advertised archive while joining, possibly after it leaves the memory cache.
    private static final long RECENT_USE_MILLIS = TimeUnit.HOURS.toMillis(1);

    private final ResourcePackExecutor executor = new ResourcePackExecutor(2, 64, "ViaBedrock Resource Pack Converter");
    private final Map<String, CompletableFuture<Pack>> pending = new HashMap<>();
    private final LinkedHashMap<String, Pack> completed = new LinkedHashMap<>(16, 0.75F, true);
    private final int maxCompletedPacks;
    private final long maxCompletedBytes;
    private long completedBytes;
    private boolean stopped;
    long maxDiskBytes = MAX_DISK_BYTES;

    public ConvertedResourcePackCache(final Path directory, final ViaBedrockConfig.PackCacheMode mode) {
        this(directory, mode, storage -> {
            try {
                final long start = System.nanoTime();
                final Content content = storage.getCustomBlockVisuals().isEmpty()
                        ? ResourcePackRewriter.bedrockToJava(storage) : ResourcePackRewriter.customBlocksToJava(storage);
                ViaBedrock.getPlatform().getLogger().log(Level.INFO, "Converted resource packs in " + ((System.nanoTime() - start) / 1_000_000L) + "ms");
                return content;
            } catch (final Exception e) {
                throw new CompletionException("Failed to convert resource packs", e);
            }
        });
    }

    ConvertedResourcePackCache(final Path directory, final ViaBedrockConfig.PackCacheMode mode, final Function<ResourcePackStorage, Content> converter) {
        this(directory, mode, converter, CONVERSION_VERSION, MAX_COMPLETED_PACKS, MAX_COMPLETED_BYTES);
    }

    ConvertedResourcePackCache(final Path directory, final ViaBedrockConfig.PackCacheMode mode, final Function<ResourcePackStorage, Content> converter, final String conversionVersion) {
        this(directory, mode, converter, conversionVersion, MAX_COMPLETED_PACKS, MAX_COMPLETED_BYTES);
    }

    ConvertedResourcePackCache(final Path directory, final ViaBedrockConfig.PackCacheMode mode, final Function<ResourcePackStorage, Content> converter,
                               final int maxCompletedPacks, final long maxCompletedBytes) {
        this(directory, mode, converter, CONVERSION_VERSION, maxCompletedPacks, maxCompletedBytes);
    }

    private ConvertedResourcePackCache(final Path directory, final ViaBedrockConfig.PackCacheMode mode, final Function<ResourcePackStorage, Content> converter,
                                       final String conversionVersion, final int maxCompletedPacks, final long maxCompletedBytes) {
        this.conversionVersion = conversionVersion;
        this.directory = directory;
        this.mode = mode;
        this.converter = converter;
        this.maxCompletedPacks = maxCompletedPacks;
        this.maxCompletedBytes = maxCompletedBytes;
    }

    public CompletableFuture<Pack> prepare(final ResourcePackStorage storage) {
        if (this.mode == ViaBedrockConfig.PackCacheMode.DISABLED) {
            return this.executor.submit(() -> this.convert(storage));
        }
        return this.executor.submit(() -> fingerprint(storage, this.conversionVersion)).thenCompose(key ->
                this.prepare(key, storage).thenApply(pack -> {
                    storage.getConverterData().putAll(pack.converterData());
                    return pack;
                }));
    }

    synchronized CompletableFuture<Pack> prepare(final String key, final ResourcePackStorage storage) {
        final Pack cached = this.completed.get(key);
        if (cached != null) {
            if (cached.path() != null) {
                // A memory hit is a use too; otherwise a popular archive is the first to leave the disk after memory.
                FileSystemUtil.touch(this.directory.resolve(key + ConverterDataManifest.SUFFIX));
                FileSystemUtil.touch(cached.path());
            }
            return CompletableFuture.completedFuture(cached);
        }
        final CompletableFuture<Pack> existing = this.pending.get(key);
        if (existing != null) {
            return existing;
        }
        final CompletableFuture<Pack> future = new CompletableFuture<>();
        this.pending.put(key, future);
        this.executor.submit(() -> this.mode == ViaBedrockConfig.PackCacheMode.DISK ? this.loadOrConvert(key, storage) : this.convert(storage)).whenComplete((pack, error) -> {
            synchronized (this) {
                this.pending.remove(key, future);
                if (error == null && !this.stopped) {
                    this.retain(key, pack);
                }
            }
            // Callers must observe retention and eviction before requesting another conversion.
            if (error == null) {
                future.complete(pack);
            } else {
                future.completeExceptionally(error);
            }
        });
        return future;
    }

    private void retain(final String key, final Pack pack) {
        final long bytes = retainedBytes(pack);
        if (this.maxCompletedPacks <= 0 || bytes > this.maxCompletedBytes) {
            return;
        }
        this.completed.put(key, pack);
        this.completedBytes += bytes;
        final var entries = this.completed.entrySet().iterator();
        while (this.completed.size() > this.maxCompletedPacks || this.completedBytes > this.maxCompletedBytes) {
            this.completedBytes -= retainedBytes(entries.next().getValue());
            entries.remove();
        }
    }

    // Include metadata in the budget even when the archive itself remains on disk.
    private static long retainedBytes(final Pack pack) {
        long bytes = 256L + (pack.bytes() == null ? 0 : pack.bytes().length);
        for (final Map.Entry<String, Object> entry : pack.converterData().entrySet()) {
            bytes += 128L + 2L * entry.getKey().length();
            if (entry.getValue() instanceof String text) {
                bytes += 2L * text.length();
            }
        }
        return bytes;
    }

    public void stop() {
        synchronized (this) {
            this.stopped = true;
            this.completed.clear();
            this.completedBytes = 0;
        }
        this.executor.stop();
    }

    private Pack loadOrConvert(final String key, final ResourcePackStorage storage) {
        try {
            Files.createDirectories(this.directory);
            // The index is written after its ZIP, so a present index names a complete archive unless the ZIP was damaged.
            final Path index = this.directory.resolve(key + ConverterDataManifest.SUFFIX);
            if (Files.isRegularFile(index)) {
                try {
                    final ConverterDataManifest.Index cached = ConverterDataManifest.decodeIndex(Files.readString(index));
                    final Path cachedPath = this.directory.resolve(cached.sha1() + ".zip");
                    if (Files.isRegularFile(cachedPath)) {
                        final Pack pack = describe(cachedPath, cached.converterData());
                        if (pack.sha1().equals(cached.sha1())) {
                            FileSystemUtil.touch(index);
                            FileSystemUtil.touch(cachedPath);
                            return pack;
                        }
                    }
                } catch (final IOException | RuntimeException invalid) {
                    // Rebuild incomplete ZIPs and obsolete or malformed cache indexes.
                }
            }

            final Content content = this.converter.apply(storage);
            final Map<String, Object> metadata = Map.copyOf(storage.getConverterData());
            final Path temporary = Files.createTempFile(this.directory, "conversion-", ".tmp");
            try {
                final MessageDigest digest = digest("SHA-1");
                try (var output = new BufferedOutputStream(new DigestOutputStream(Files.newOutputStream(temporary), digest), 64 * 1024)) {
                    content.writeZip(output);
                }
                final String sha1 = HexFormat.of().formatHex(digest.digest());
                final UUID id = UUID.nameUUIDFromBytes(("ViaBedrock:" + sha1).getBytes(StandardCharsets.UTF_8));
                final long size = Files.size(temporary);
                final Path path = this.directory.resolve(sha1 + ".zip");
                final byte[] entry = ConverterDataManifest.encodeIndex(sha1, metadata);
                FileSystemUtil.moveAtomically(temporary, path);
                FileSystemUtil.writeAtomically(index, entry);
                this.evictDiskEntries(path);
                return new Pack(path, null, size, sha1, id, metadata);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (final Exception e) {
            throw new CompletionException("Failed to prepare converted resource pack", e);
        }
    }

    /**
     * Removes the least recently used archives and indexes above the disk budget. Archives that the memory cache or a
     * recent join may still serve stay; an index whose archive was removed rebuilds on its next use.
     */
    private void evictDiskEntries(final Path written) {
        final Set<Path> retained = new HashSet<>();
        retained.add(written);
        synchronized (this) {
            this.completed.values().forEach(pack -> retained.add(pack.path()));
        }
        try (var paths = Files.list(this.directory)) {
            FileSystemUtil.evictLeastRecentlyUsed(paths.filter(path -> {
                final String name = path.getFileName().toString();
                return name.endsWith(".zip") || name.endsWith(ConverterDataManifest.SUFFIX);
            }).toList(), this.maxDiskBytes, retained, System.currentTimeMillis() - RECENT_USE_MILLIS);
        } catch (final IOException | RuntimeException unavailable) {
            // Eviction cannot fail a completed conversion.
        }
    }

    private Pack convert(final ResourcePackStorage storage) {
        try {
            final Content content = this.converter.apply(storage);
            return describe(content.toZip(), storage.getConverterData());
        } catch (final Exception e) {
            throw new CompletionException("Failed to convert resource packs", e);
        }
    }

    static Pack describe(final Path path, final Map<String, Object> converterData) throws IOException {
        final MessageDigest digest = digest("SHA-1");
        try (var input = Files.newInputStream(path)) {
            final byte[] buffer = new byte[64 * 1024];
            int length;
            while ((length = input.read(buffer)) != -1) {
                digest.update(buffer, 0, length);
            }
        }
        final String sha1 = HexFormat.of().formatHex(digest.digest());
        final UUID id = UUID.nameUUIDFromBytes(("ViaBedrock:" + sha1).getBytes(StandardCharsets.UTF_8));
        return new Pack(path, null, Files.size(path), sha1, id, converterData);
    }

    static Pack describe(final byte[] bytes, final Map<String, Object> converterData) {
        final String sha1 = HexFormat.of().formatHex(digest("SHA-1").digest(bytes));
        final UUID id = UUID.nameUUIDFromBytes(("ViaBedrock:" + sha1).getBytes(StandardCharsets.UTF_8));
        return new Pack(null, bytes, bytes.length, sha1, id, converterData);
    }

    /** The accepted-source index in a converted pack's pack.mcmeta, or null for a pack without nested sources. */
    public static JsonObject sourceIndex(final Pack pack) throws IOException {
        // Inspect only the directory and pack.mcmeta; decoding a ZipContent would expand every nested payload.
        try (var channel = pack.bytes() == null ? null : new SeekableInMemoryByteChannel(pack.bytes());
             var zip = channel == null ? ZipFile.builder().setPath(pack.path()).get()
                     : ZipFile.builder().setSeekableByteChannel(channel).get()) {
            final var entry = zip.getEntry("pack.mcmeta");
            if (entry == null) {
                return null;
            }
            if (entry.getSize() < 0 || entry.getSize() > BedrockResourcePackPayloads.MAX_METADATA_BYTES) {
                throw new IOException("Oversized converted pack metadata");
            }
            final byte[] metadata;
            try (var input = zip.getInputStream(entry)) {
                metadata = input.readNBytes(BedrockResourcePackPayloads.MAX_METADATA_BYTES + 1);
            }
            if (metadata.length > BedrockResourcePackPayloads.MAX_METADATA_BYTES || metadata.length != entry.getSize()) {
                throw new IOException("Invalid converted pack metadata size");
            }
            final var root = JsonParser.parseString(new String(metadata, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has(BedrockResourcePackPayloads.METADATA_SECTION) ? root.getAsJsonObject(BedrockResourcePackPayloads.METADATA_SECTION) : null;
        }
    }

    /** Content and converter identity shared by resource-only preparation caches. */
    public static String fingerprint(final Collection<ResourcePack> packs) {
        return fingerprint(packs, CONVERSION_VERSION);
    }

    private static String fingerprint(final Collection<ResourcePack> packs, final String conversionVersion) {
        final MessageDigest digest = digest("SHA-256");
        try (var output = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            writeString(output, ViaBedrock.IMPL_VERSION);
            output.writeInt(ZIP_FORMAT_VERSION);
            output.writeInt(RESOURCE_FORMAT_VERSION);
            writeString(output, conversionVersion);
            for (ResourcePack pack : packs) {
                writeString(output, pack.key().toString());
                final Content source = pack.content() instanceof SubpackContent selected ? selected.source() : pack.content();
                writeString(output, pack.content() instanceof SubpackContent selected ? selected.selectedSubpack() : "");
                final List<String> paths = new ArrayList<>(source.getFilesDeep("", ""));
                paths.sort(String::compareTo);
                output.writeInt(paths.size());
                for (String path : paths) {
                    writeString(output, path);
                    final byte[] bytes = source.get(path);
                    output.writeInt(bytes.length);
                    output.write(bytes);
                }
            }
        } catch (final IOException e) {
            throw new CompletionException(e);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String fingerprint(final ResourcePackStorage storage) {
        return fingerprint(storage, CONVERSION_VERSION);
    }

    private static String fingerprint(final ResourcePackStorage storage, final String conversionVersion) {
        final StringBuilder identity = new StringBuilder(fingerprint(storage.getPackStackTopToBottom(), conversionVersion))
                .append("\nbase-with-block-supplements:1");
        if (!storage.getCustomBlockVisuals().isEmpty()) {
            identity.append("\nshared-custom-block-textures:1");
        }
        identity.append("\nbase-game:").append(storage.getBaseGameVersion());
        identity.append("\nui:").append(JsonUiProgram.builtinIdentity());
        storage.getCustomBlockVisuals().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> {
            final var visual = entry.getValue();
            identity.append('\n').append(entry.getKey()).append(':').append(visual.bedrockState()).append(':').append(visual.modelJson())
                    .append(':').append(CustomBlockProperties.of(visual))
                    .append(':').append(textureIdentity(visual.textures()))
                    .append(':').append(textureIdentity(visual.textureRenderMethods()));
        });
        return HexFormat.of().formatHex(digest("SHA-256").digest(identity.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static String textureIdentity(final Map<String, String> bindings) {
        final JsonObject identity = new JsonObject();
        bindings.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> identity.addProperty(entry.getKey(), entry.getValue()));
        return identity.toString();
    }

    private static void writeString(final DataOutputStream output, final String value) throws IOException {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static MessageDigest digest(final String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(algorithm + " is not available", e);
        }
    }

    public record Pack(Path path, byte[] bytes, long size, String sha1, UUID id, Map<String, Object> converterData) {

        public Pack {
            converterData = Map.copyOf(converterData);
        }
    }

}
