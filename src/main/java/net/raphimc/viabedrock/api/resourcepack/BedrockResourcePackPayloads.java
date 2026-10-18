/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.content.ZipContent;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Complete Bedrock ZIPs inside ordinary Java RPs, indexed only by pack.mcmeta. */
public final class BedrockResourcePackPayloads {

    public static final String METADATA_SECTION = "viabedrock_sources";
    public static final String RESOURCE_DIRECTORY = "bedrock/";
    public static final String PAYLOAD_DIRECTORY = "assets/viabedrock/" + RESOURCE_DIRECTORY;
    public static final int MAX_METADATA_BYTES = 16 << 20;
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public static Content export(final String baseGameVersion, final Collection<ResourcePack> bottomToTop,
                                 final Predicate<ResourcePack> server) throws IOException {
        final List<ResourcePack> packs = List.copyOf(bottomToTop);
        NativeResourceArchive.select(packs.stream().map(pack -> NativeActorLibrary.source(pack.content())).toList(),
                ignored -> true, List.of(), List.of(""));
        final Content result = new InMemoryContent();
        final JsonObject index = new JsonObject();
        index.addProperty("format", 1);
        index.addProperty("bedrock_protocol", ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
        index.addProperty("base_game_version", baseGameVersion);
        final JsonArray layers = new JsonArray();
        final MessageDigest digest = digest();
        for (final ResourcePack pack : packs) {
            final Content source = NativeActorLibrary.source(pack.content());
            byte[] zip = source instanceof ZipContent received ? received.sourceZip() : source.toZip();
            try {
                NativeResourceArchive.validateSourceDirectory(zip);
            } catch (final IOException nonstandard) {
                zip = source.toZip();
                NativeResourceArchive.validateSourceDirectory(zip);
            }
            final String sha = HexFormat.of().formatHex(digest.digest(zip));
            result.putStored(PAYLOAD_DIRECTORY + sha + ".mcpack", zip);
            final JsonObject layer = new JsonObject();
            layer.addProperty("sha256", sha);
            layer.addProperty("bytes", zip.length);
            layer.addProperty("server", server.test(pack));
            layer.addProperty("subpack", NativeActorLibrary.selection(pack.content()));
            layers.add(layer);
        }
        index.add("packs", layers);
        final JsonObject metadata = new JsonObject();
        metadata.add(METADATA_SECTION, index);
        if (metadata.toString().getBytes(StandardCharsets.UTF_8).length > MAX_METADATA_BYTES) {
            throw new IOException("Bedrock payload metadata exceeds limits");
        }
        result.putJson("pack.mcmeta", metadata);
        return result;
    }

    /** Resolves and checks every referenced ZIP before a decoded-cache lookup can succeed. */
    public static Sources prepare(final JsonObject index, final PayloadOpener opener) throws IOException {
        try {
            if (integer(index, "format") != 1 || integer(index, "bedrock_protocol") != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IOException("Unsupported Bedrock payload index");
            }
            final String version = string(index, "base_game_version");
            if (version.isBlank() || version.length() > 64) {
                throw new IOException("Invalid Bedrock payload base version");
            }
            final JsonArray packs = index.getAsJsonArray("packs");
            if (packs == null || packs.size() > NativeResourceArchive.MAX_PACKS) {
                throw new IOException("Invalid Bedrock payload count");
            }
            final List<NativeActorLibrary.PackedLayer> layers = new ArrayList<>(packs.size());
            final MessageDigest digest = digest();
            long total = 0;
            for (final JsonElement element : packs) {
                final JsonObject pack = element.getAsJsonObject();
                final String sha = string(pack, "sha256");
                final String selection = string(pack, "subpack");
                if (!SHA256.matcher(sha).matches()) {
                    throw new IOException("Invalid Bedrock payload digest");
                }
                if (!selection.isEmpty()) {
                    NativeResourceArchive.validatePath(selection, ignored -> true);
                }
                final int length = integer(pack, "bytes");
                if (length < 22) {
                    throw new IOException("Invalid Bedrock payload size");
                }
                total += length;
                final JsonElement role = pack.get("server");
                if (role == null || !role.isJsonPrimitive() || !role.getAsJsonPrimitive().isBoolean()) {
                    throw new IOException("Invalid Bedrock payload provenance");
                }
                final byte[] bytes;
                try (InputStream input = opener.open(sha)) {
                    if (input == null) {
                        throw new IOException("Missing Bedrock payload");
                    }
                    bytes = input.readNBytes(length + 1);
                }
                if (bytes.length != length || !sha.equals(HexFormat.of().formatHex(digest.digest(bytes)))) {
                    throw new IOException("Bedrock payload digest or size mismatch");
                }
                layers.add(new NativeActorLibrary.PackedLayer(role.getAsBoolean(), selection, bytes));
            }
            final String key = sourcesKey(index);
            return new Sources(version, List.copyOf(layers), key, total);
        } catch (final RuntimeException invalid) {
            throw new IOException("Invalid Bedrock payload index", invalid);
        }
    }

    /** Identifies one accepted source index exactly as the frontend parses it from pack.mcmeta. */
    public static String sourcesKey(final JsonObject index) {
        return HexFormat.of().formatHex(digest().digest(index.toString().getBytes(StandardCharsets.UTF_8)));
    }

    public static List<NativeActorLibrary.Layer> decode(final Sources sources) throws IOException {
        return NativeActorLibrary.decodePacks(sources.layers);
    }

    private static String string(final JsonObject object, final String key) throws IOException {
        final JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IOException("Invalid Bedrock payload field: " + key);
        }
        return value.getAsString();
    }

    private static int integer(final JsonObject object, final String key) throws IOException {
        final JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Invalid Bedrock payload field: " + key);
        }
        return value.getAsBigDecimal().intValueExact();
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private BedrockResourcePackPayloads() {
    }

    @FunctionalInterface
    public interface PayloadOpener {
        InputStream open(String sha256) throws IOException;
    }

    /** Verified input owns its bytes and cannot be constructed with an unchecked cache key. */
    public static final class Sources {
        private final String baseGameVersion;
        private final List<NativeActorLibrary.PackedLayer> layers;
        private final String cacheKey;
        private final long encodedBytes;

        private Sources(final String baseGameVersion, final List<NativeActorLibrary.PackedLayer> layers, final String cacheKey, final long encodedBytes) {
            this.baseGameVersion = baseGameVersion;
            this.layers = layers;
            this.cacheKey = cacheKey;
            this.encodedBytes = encodedBytes;
        }

        public String baseGameVersion() {
            return this.baseGameVersion;
        }

        public String cacheKey() {
            return this.cacheKey;
        }

        public long encodedBytes() {
            return this.encodedBytes;
        }
    }

}
