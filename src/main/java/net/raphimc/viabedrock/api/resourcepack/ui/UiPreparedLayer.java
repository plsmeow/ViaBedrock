/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.libs.gson.JsonParser;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.platform.ViaBedrockConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Reuses resource-only preparation. Translation, provenance, layering and scene state belong to each program. */
final class UiPreparedLayer {

    // Canonical JSON may escape an admitted single-byte character as six ASCII bytes.
    static final int MAX_NORMALIZED_DOCUMENT_BYTES = 6 << 20;
    // Advance when declaration normalization, image validation or image format selection changes.
    private static final int FORMAT = 2;
    private static final int MAX_DOCUMENT_BYTES = 1 << 20;
    private static final int MAX_ENTRY_BYTES = 128 << 20;
    private static final Store SHARED = new Store(64L << 20, 512L << 20, 128);

    static Prepared load(final Map<String, byte[]> files, final Map<String, byte[]> textures) {
        final var config = ViaBedrock.getConfig();
        if (config != null && config.getPackCacheMode() == ViaBedrockConfig.PackCacheMode.DISABLED) {
            return prepare(files, textures);
        }
        final var platform = ViaBedrock.getPlatform();
        final Path directory = config != null && config.getPackCacheMode() == ViaBedrockConfig.PackCacheMode.DISK
                && platform != null && platform.getServerPacksFolder() != null
                ? platform.getServerPacksFolder().toPath().resolve("prepared_ui") : null;
        return SHARED.get(fingerprint(files, textures), directory, () -> prepare(files, textures));
    }

    static Map<String, byte[]> documents(final Map<String, byte[]> files) {
        final Map<String, byte[]> documents = new LinkedHashMap<>();
        files.forEach((path, bytes) -> {
            if (!JsonUiProgram.safePath(path) || !path.endsWith(".json") || bytes.length > MAX_DOCUMENT_BYTES) {
                return;
            }
            try {
                final var parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
                if (parsed.isJsonObject()) {
                    JsonUiProgram.withoutOmittedArrayValues(parsed);
                    documents.put(path, parsed.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (final RuntimeException malformed) {
                // An unrelated malformed declaration does not disable other UI files.
            }
        });
        return documents;
    }

    static Prepared prepare(final Map<String, byte[]> files, final Map<String, byte[]> textures) {
        final Map<String, byte[]> normalized = new LinkedHashMap<>();
        UiTextures.load(textures, normalized);
        return new Prepared(documents(files), normalized);
    }

    static String fingerprint(final Map<String, byte[]> files, final Map<String, byte[]> textures) {
        final MessageDigest digest = digest();
        try (var output = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            output.writeInt(FORMAT);
            for (final var layer : List.of(files, textures)) {
                output.writeInt(layer.size());
                // Preparation is per resource. Programs apply the current source order after lookup.
                for (final var entry : layer.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                    final byte[] path = entry.getKey().getBytes(StandardCharsets.UTF_8);
                    output.writeInt(path.length);
                    output.write(path);
                    output.writeInt(entry.getValue().length);
                    output.write(entry.getValue());
                }
            }
        } catch (final IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private UiPreparedLayer() {
    }

    record Prepared(Map<String, byte[]> documents, Map<String, byte[]> textures) {

        Prepared {
            documents = Collections.unmodifiableMap(new LinkedHashMap<>(documents));
            textures = Collections.unmodifiableMap(new LinkedHashMap<>(textures));
        }

        Prepared copy() {
            final Map<String, byte[]> documents = new LinkedHashMap<>();
            this.documents.forEach((path, value) -> documents.put(path, value.clone()));
            final Map<String, byte[]> textures = new LinkedHashMap<>();
            this.textures.forEach((path, bytes) -> textures.put(path, bytes.clone()));
            return new Prepared(documents, textures);
        }

        long weight() {
            long result = 256;
            for (final var entry : this.documents.entrySet()) {
                result += 128L + 2L * entry.getKey().length() + entry.getValue().length;
            }
            for (final var entry : this.textures.entrySet()) {
                result += 128L + 2L * entry.getKey().length() + entry.getValue().length;
            }
            return result;
        }

    }

    static final class Store {

        private final long memoryBudget;
        private final long diskBudget;
        private final int maxEntries;
        private final Map<String, Prepared> memory = new LinkedHashMap<>(16, 0.75F, true);
        private final Map<String, Long> weights = new LinkedHashMap<>();
        private long retained;

        Store(final long memoryBudget, final long diskBudget, final int maxEntries) {
            this.memoryBudget = memoryBudget;
            this.diskBudget = diskBudget;
            this.maxEntries = maxEntries;
        }

        /** Internal snapshot arrays are read-only; copy bytes when exposing them outside a program. */
        Prepared get(final String key, final Path directory, final Supplier<Prepared> producer) {
            synchronized (this.memory) {
                final Prepared found = this.memory.get(key);
                if (found != null) {
                    return found;
                }
            }
            Prepared value = directory == null ? null : this.read(directory.resolve(key + ".bin"), key);
            if (value == null) {
                value = producer.get().copy();
                if (directory != null) {
                    this.write(directory, key, value);
                }
            }
            final long weight = value.weight();
            if (weight <= this.memoryBudget) {
                synchronized (this.memory) {
                    final Long previous = this.weights.put(key, weight);
                    this.memory.put(key, value);
                    this.retained += weight - (previous == null ? 0 : previous);
                    final var eldest = this.memory.entrySet().iterator();
                    while (this.retained > this.memoryBudget || this.memory.size() > this.maxEntries) {
                        this.retained -= this.weights.remove(eldest.next().getKey());
                        eldest.remove();
                    }
                }
            }
            return value;
        }

        private Prepared read(final Path path, final String key) {
            try {
                if (!Files.isRegularFile(path) || Files.size(path) > MAX_ENTRY_BYTES) {
                    return null;
                }
                final byte[] bytes;
                try (var input = Files.newInputStream(path)) {
                    bytes = input.readNBytes(MAX_ENTRY_BYTES + 1);
                }
                if (bytes.length < 36 || bytes.length > MAX_ENTRY_BYTES) {
                    return null;
                }
                final MessageDigest digest = digest();
                digest.update(bytes, 0, bytes.length - 32);
                if (!Arrays.equals(digest.digest(), Arrays.copyOfRange(bytes, bytes.length - 32, bytes.length))) {
                    return null;
                }
                try (var input = new DataInputStream(new ByteArrayInputStream(bytes, 0, bytes.length - 32))) {
                    if (input.readInt() != FORMAT || !input.readUTF().equals(key)) {
                        return null;
                    }
                    final Map<String, byte[]> documents = new LinkedHashMap<>();
                    final Map<String, byte[]> textures = new LinkedHashMap<>();
                    for (int group = 0; group < 2; group++) {
                        final int count = input.readInt();
                        if (count < 0) {
                            return null;
                        }
                        for (int index = 0; index < count; index++) {
                            final String name = input.readUTF();
                            final int length = input.readInt();
                            final int bound = group == 0 ? MAX_NORMALIZED_DOCUMENT_BYTES : UiTextureLimits.MAX_ENCODED_BYTES;
                            if (!JsonUiProgram.safePath(name) || length < 0 || length > bound || length > input.available()) {
                                return null;
                            }
                            final byte[] value = input.readNBytes(length);
                            if (group == 0) {
                                JsonParser.parseString(new String(value, StandardCharsets.UTF_8)).getAsJsonObject();
                                documents.put(name, value);
                            } else {
                                textures.put(name, value);
                            }
                        }
                    }
                    if (input.available() != 0) {
                        return null;
                    }
                    try {
                        Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
                    } catch (final IOException readOnly) {
                        // A readable cache remains useful on read-only storage.
                    }
                    return new Prepared(documents, textures);
                }
            } catch (final IOException | RuntimeException malformed) {
                return null;
            }
        }

        private synchronized void write(final Path directory, final String key, final Prepared value) {
            Path temporary = null;
            try {
                if (value.weight() > MAX_ENTRY_BYTES || this.diskBudget <= 0) {
                    return;
                }
                final var bytes = new ByteArrayOutputStream();
                try (var output = new DataOutputStream(bytes)) {
                    output.writeInt(FORMAT);
                    output.writeUTF(key);
                    for (final var group : List.of(value.documents, value.textures)) {
                        output.writeInt(group.size());
                        for (final var entry : group.entrySet()) {
                            output.writeUTF(entry.getKey());
                            output.writeInt(entry.getValue().length);
                            output.write(entry.getValue());
                        }
                    }
                }
                final byte[] body = bytes.toByteArray();
                if (body.length + 32 > MAX_ENTRY_BYTES || body.length + 32 > this.diskBudget) {
                    return;
                }
                Files.createDirectories(directory);
                temporary = directory.resolve(key + "." + UUID.randomUUID() + ".tmp");
                try (var output = Files.newOutputStream(temporary)) {
                    output.write(body);
                    output.write(digest().digest(body));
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
                    long retained = files.stream().mapToLong(DiskEntry::bytes).sum();
                    int count = files.size();
                    for (final DiskEntry entry : files) {
                        if (retained <= this.diskBudget && count <= this.maxEntries) {
                            break;
                        }
                        Files.deleteIfExists(entry.path);
                        retained -= entry.bytes;
                        count--;
                    }
                }
            } catch (final IOException | RuntimeException unavailable) {
                // Cache failures must not change which source resources are accepted.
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

    private record DiskEntry(Path path, long bytes, long modified) {
    }

}
