/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.resourcepack.ui;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.NativeActorLibrary;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Binds a frontend's UI program to the backend's accepted pack stack.
 * <p>
 * The backend resolves HUD, form and screen scenes from its program to choose native or vanilla presentation, but it
 * sends only the inputs of each scene. A frontend builds the same program from the accepted Bedrock packs nested in the
 * Java pack and resolves those inputs itself. It confirms the program with a token over the accepted source index, the
 * core build and the bundled UI layer, under a generation number it chooses. The backend sends native UI inputs only
 * after a matching confirmation for its current pack stack, and each message names that generation, so a message for
 * another resource generation is never resolved against the wrong program.
 */
public final class NativeUiContext {

    public static final String CHANNEL = "viabedrock:native_ui_context_v1";
    private static final int FORMAT = 1;
    private static final Pattern TOKEN = Pattern.compile("[0-9a-f]{64}");

    private NativeUiContext() {
    }

    /** The token for an accepted source index key, as computed by {@code BedrockResourcePackPayloads.sourcesKey}. */
    public static String token(final String sourcesKey) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (final String part : List.of("viabedrock-ui-context", Integer.toString(FORMAT),
                    Integer.toString(ProtocolConstants.BEDROCK_PROTOCOL_VERSION), ViaBedrock.IMPL_VERSION,
                    JsonUiProgram.builtinIdentity(), sourcesKey)) {
                digest.update(part.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * Builds the program that the backend built for these accepted layers, in their accepted bottom-to-top order.
     * Only UI declarations, textures, fonts and English texts enter the program; actor definitions are not built.
     */
    public static JsonUiProgram program(final List<NativeActorLibrary.Layer> bottomToTop) {
        final List<ResourcePack> packs = new ArrayList<>(bottomToTop.size());
        final Set<ResourcePack> servers = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final NativeActorLibrary.Layer layer : bottomToTop) {
            final InMemoryContent content = new InMemoryContent();
            layer.selectedFiles(NativeUiContext::programFile).forEach(content::put);
            final ResourcePack pack = new ResourcePack(content);
            packs.add(pack);
            if (layer.server()) {
                servers.add(pack);
            }
        }
        final TextDefinitions texts = new TextDefinitions(packs);
        return new JsonUiProgram(packs, servers::contains, texts::translate);
    }

    private static boolean programFile(final String path) {
        return path.equals("manifest.json") || path.equals("pack_manifest.json")
                || path.startsWith("ui/") || path.startsWith("textures/") || path.startsWith("font/") || path.equals("texts/en_US.lang");
    }

    /** A frontend's confirmation that it resolves UI inputs with the program named by the token. */
    public record Confirmation(int generation, String token) {

        public static final Type<Confirmation> TYPE = new Type<>(Confirmation.class) {
            @Override
            public Confirmation read(final ByteBuf buffer) {
                if (buffer.readableBytes() > 128 || Types.VAR_INT.readPrimitive(buffer) != FORMAT
                        || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                    throw new IllegalArgumentException("Unsupported native UI context");
                }
                final int generation = Types.VAR_INT.readPrimitive(buffer);
                final int length = Types.VAR_INT.readPrimitive(buffer);
                if ((length != 0 && length != 64) || buffer.readableBytes() != length) {
                    throw new IllegalArgumentException("Invalid native UI context token");
                }
                return new Confirmation(generation, buffer.readCharSequence(length, StandardCharsets.US_ASCII).toString());
            }

            @Override
            public void write(final ByteBuf buffer, final Confirmation value) {
                Types.VAR_INT.writePrimitive(buffer, FORMAT);
                Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
                Types.VAR_INT.writePrimitive(buffer, value.generation);
                Types.VAR_INT.writePrimitive(buffer, value.token.length());
                buffer.writeCharSequence(value.token, StandardCharsets.US_ASCII);
            }
        };

        /** Withdraws native presentation when a reload has no accepted program. */
        public static Confirmation withdrawal() {
            return new Confirmation(0, "");
        }

        public Confirmation {
            if (generation < 0 || token == null || (generation == 0 ? !token.isEmpty() : !TOKEN.matcher(token).matches())) {
                throw new IllegalArgumentException("Invalid native UI context");
            }
        }
    }

}
