/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack;

import com.viaversion.viaversion.libs.gson.JsonObject;
import net.raphimc.viabedrock.api.resourcepack.content.Content;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * A separate Java resource pack that carries the original Bedrock packs for clients that render them natively.
 * Only clients that register {@link #CHANNEL} receive it, so it has no size cap; others keep the converted pack only.
 */
public final class NativeResourcePayloadPack {

    /** A configuration channel: the client registers it to request the payload, and the server registers it back. */
    public static final String CHANNEL = "viabedrock:native_resources";

    public static Content create(final ResourcePackStorage storage) {
        try {
            final Content content = BedrockResourcePackPayloads.export(storage.getBaseGameVersion().toString(),
                    storage.getPackStackBottomToTop(), storage::isServerPack);
            final JsonObject metadata = content.getJson("pack.mcmeta");
            final JsonObject pack = new JsonObject();
            pack.addProperty("description", "ViaBedrock native resources");
            pack.addProperty("min_format", ProtocolConstants.JAVA_PACK_VERSION);
            pack.addProperty("max_format", ProtocolConstants.JAVA_PACK_VERSION);
            metadata.add("pack", pack);
            content.putJson("pack.mcmeta", metadata);
            return content;
        } catch (final IOException invalid) {
            throw new UncheckedIOException(invalid);
        }
    }

    private NativeResourcePayloadPack() {
    }

}
