/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter.resourcepack;

import com.viaversion.viaversion.libs.gson.Gson;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.resourcepack.http.ConvertedResourcePackCache;
import net.raphimc.viabedrock.platform.ViaBedrockConfig;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.storage.VoxelShapeRegistry;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Caches immutable visual compilation, never runtime palettes, mutable NBT components or connection state. */
public final class CustomBlockVisualCache {

    // Advance when compilation, physical/material semantics or carrier assignment changes.
    private static final int FORMAT = 2;
    private static final int MAX_ENTRY_BYTES = 32 << 20;
    private static final Gson GSON = new Gson();
    private static final Store SHARED = new Store(32L << 20, 128L << 20, 8);

    public static Snapshot load(final ResourcePackStorage storage, final BlockProperties[] properties, final Supplier<Snapshot> compile) {
        final var config = ViaBedrock.getConfig();
        if (config != null && config.getPackCacheMode() == ViaBedrockConfig.PackCacheMode.DISABLED) {
            return compile.get();
        }
        final String key;
        try {
            key = fingerprint(storage, properties, CustomBlockResourceRewriter.availableStates());
        } catch (final Exception unavailable) {
            return compile.get();
        }
        final var platform = ViaBedrock.getPlatform();
        final Path directory = config != null && config.getPackCacheMode() == ViaBedrockConfig.PackCacheMode.DISK
                && platform != null && platform.getServerPacksFolder() != null
                ? platform.getServerPacksFolder().toPath().resolve("compiled_blocks") : null;
        return SHARED.get(key, directory, compile);
    }

    static String fingerprint(final ResourcePackStorage storage, final BlockProperties[] properties, final List<Integer> carriers) throws Exception {
        final MessageDigest digest = digest();
        try (var output = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            output.writeInt(FORMAT);
            output.writeInt(ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            // The resolved stack contains only the native layers admitted for this world's version.
            output.writeUTF(ConvertedResourcePackCache.fingerprint(storage.getPackStackBottomToTop()));
            writeVoxelShapes(output, storage.getVoxelShapes());
            output.writeInt(carriers.size());
            for (final int carrier : carriers) {
                output.writeInt(carrier);
            }
            // Preserve registration order, all NBT tag types and every StartGame definition byte.
            output.writeInt(properties.length);
            for (final BlockProperties property : properties) {
                final ByteBuf buffer = Unpooled.buffer();
                try {
                    BedrockTypes.BLOCK_PROPERTIES.write(buffer, property);
                    output.writeInt(buffer.readableBytes());
                    output.write(ByteBufUtil.getBytes(buffer));
                } finally {
                    buffer.release();
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeVoxelShapes(final DataOutputStream output, final VoxelShapeRegistry.Snapshot snapshot) throws IOException {
        output.writeInt(snapshot.shapes().size());
        for (final VoxelShapeRegistry.Shape shape : snapshot.shapes()) {
            output.writeInt(shape.xSize());
            output.writeInt(shape.ySize());
            output.writeInt(shape.zSize());
            final byte[] cells = shape.cells();
            output.writeInt(cells.length);
            output.write(cells);
            for (final List<Float> coordinates : List.of(shape.xCoordinates(), shape.yCoordinates(), shape.zCoordinates())) {
                output.writeInt(coordinates.size());
                for (final float coordinate : coordinates) {
                    output.writeFloat(coordinate);
                }
            }
        }
        output.writeInt(snapshot.names().size());
        for (final var entry : snapshot.names().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            output.writeUTF(entry.getKey());
            output.writeInt(entry.getValue());
        }
        output.writeInt(snapshot.customShapeCount());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private CustomBlockVisualCache() {
    }

    public record Snapshot(Map<Integer, CustomBlockVisual> visuals, Map<String, Integer> mappings) {
        public Snapshot {
            visuals = Map.copyOf(visuals);
            mappings = Map.copyOf(mappings);
            for (final var entry : visuals.entrySet()) {
                if (entry.getKey() != entry.getValue().javaState()) {
                    throw new IllegalArgumentException("Mismatched compiled block carrier");
                }
            }
            if (!visuals.keySet().containsAll(mappings.values())) {
                throw new IllegalArgumentException("Missing compiled block carrier");
            }
        }
    }

    static final class Store {

        private final long memoryBudget;
        private final long diskBudget;
        private final int maxEntries;
        private final Map<String, Entry> memory = new LinkedHashMap<>(16, 0.75F, true);
        private long retained;

        Store(final long memoryBudget, final long diskBudget, final int maxEntries) {
            this.memoryBudget = memoryBudget;
            this.diskBudget = diskBudget;
            this.maxEntries = maxEntries;
        }

        Snapshot get(final String key, final Path directory, final Supplier<Snapshot> compile) {
            synchronized (this.memory) {
                final Entry found = this.memory.get(key);
                if (found != null) {
                    return found.snapshot;
                }
            }
            Entry entry = directory == null ? null : this.read(directory.resolve(key + ".bin"), key);
            if (entry == null) {
                final Snapshot snapshot = compile.get();
                try {
                    final byte[] bytes = GSON.toJson(new Envelope(FORMAT, key, snapshot)).getBytes(StandardCharsets.UTF_8);
                    entry = new Entry(snapshot, bytes.length * 3L);
                    if (directory != null && bytes.length + 65 <= MAX_ENTRY_BYTES && bytes.length + 65 <= this.diskBudget) {
                        this.write(directory, key, bytes);
                    }
                } catch (final RuntimeException uncacheable) {
                    return snapshot;
                }
            }
            if (entry.weight <= this.memoryBudget) {
                synchronized (this.memory) {
                    final Entry previous = this.memory.put(key, entry);
                    this.retained += entry.weight - (previous == null ? 0 : previous.weight);
                    final var eldest = this.memory.values().iterator();
                    while (this.retained > this.memoryBudget || this.memory.size() > this.maxEntries) {
                        this.retained -= eldest.next().weight;
                        eldest.remove();
                    }
                }
            }
            return entry.snapshot;
        }

        private Entry read(final Path path, final String key) {
            try {
                if (!Files.isRegularFile(path) || Files.size(path) > MAX_ENTRY_BYTES) {
                    return null;
                }
                final byte[] bytes;
                try (var input = Files.newInputStream(path)) {
                    bytes = input.readNBytes(MAX_ENTRY_BYTES + 1);
                }
                if (bytes.length < 65 || bytes.length > MAX_ENTRY_BYTES || bytes[64] != '\n') {
                    return null;
                }
                final MessageDigest digest = digest();
                digest.update(bytes, 65, bytes.length - 65);
                if (!HexFormat.of().formatHex(digest.digest()).equals(new String(bytes, 0, 64, StandardCharsets.US_ASCII))) {
                    return null;
                }
                final Envelope envelope = GSON.fromJson(new String(bytes, 65, bytes.length - 65, StandardCharsets.UTF_8), Envelope.class);
                if (envelope == null || envelope.format != FORMAT || !key.equals(envelope.key) || envelope.snapshot == null) {
                    return null;
                }
                try {
                    Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
                } catch (final IOException readOnly) {
                    // Read-only caches can still provide a complete snapshot.
                }
                return new Entry(envelope.snapshot, bytes.length * 3L);
            } catch (final IOException | RuntimeException malformed) {
                return null;
            }
        }

        private synchronized void write(final Path directory, final String key, final byte[] bytes) {
            Path temporary = null;
            try {
                Files.createDirectories(directory);
                temporary = directory.resolve(key + "." + UUID.randomUUID() + ".tmp");
                try (var output = Files.newOutputStream(temporary)) {
                    output.write(HexFormat.of().formatHex(digest().digest(bytes)).getBytes(StandardCharsets.US_ASCII));
                    output.write('\n');
                    output.write(bytes);
                }
                final Path target = directory.resolve(key + ".bin");
                try {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (final AtomicMoveNotSupportedException unavailable) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
                try (var paths = Files.list(directory)) {
                    final var files = paths.filter(path -> path.getFileName().toString().matches("[0-9a-f]{64}\\.bin"))
                            .map(path -> {
                                try {
                                    return new DiskEntry(path, Files.size(path), Files.getLastModifiedTime(path).toMillis());
                                } catch (final IOException missing) {
                                    return new DiskEntry(path, 0, 0);
                                }
                            }).sorted(Comparator.comparingLong(DiskEntry::modified)
                                    .thenComparing(entry -> entry.path.equals(target))).toList();
                    long bytesRetained = files.stream().mapToLong(DiskEntry::bytes).sum();
                    int count = files.size();
                    for (final DiskEntry entry : files) {
                        if (bytesRetained <= this.diskBudget && count <= this.maxEntries) {
                            break;
                        }
                        Files.deleteIfExists(entry.path);
                        bytesRetained -= entry.bytes;
                        count--;
                    }
                }
            } catch (final IOException | RuntimeException unavailable) {
                // A cache write cannot change compilation or admission.
            } finally {
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (final IOException ignored) {
                    }
                }
            }
        }

    }

    private record Entry(Snapshot snapshot, long weight) {
    }

    private record Envelope(int format, String key, Snapshot snapshot) {
    }

    private record DiskEntry(Path path, long bytes, long modified) {
    }

}
