/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

/**
 * A server settings form for the frontend's settings screen. The frontend requests it with the
 * {@link #REQUEST_IDENTIFIER} click action when that screen opens, and answers with
 * {@code viabedrock:server_settings/<formId>}. A context of 0 means the backend has no confirmed UI program, so the
 * frontend asks for the ordinary form controls with a {@code fallback} answer.
 */
public record ServerSettingsFormMessage(int context, int formId, String form) {

    public static final String CHANNEL = "viabedrock:server_settings_v1";
    public static final String REQUEST_IDENTIFIER = "viabedrock:server_settings";
    public static final String RESPONSE_PREFIX = "viabedrock:server_settings/";
    private static final int FORMAT = 1;
    public static final Type<ServerSettingsFormMessage> TYPE = new Type<>(ServerSettingsFormMessage.class) {
        @Override
        public ServerSettingsFormMessage read(final ByteBuf buffer) {
            if (buffer.readableBytes() > NativeFormMessage.MAX_PAYLOAD_BYTES + 32
                    || Types.VAR_INT.readPrimitive(buffer) != FORMAT
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported server settings form message");
            }
            final int context = Types.VAR_INT.readPrimitive(buffer);
            final int id = Types.VAR_INT.readPrimitive(buffer);
            final int length = Types.VAR_INT.readPrimitive(buffer);
            if (length < 0 || length > NativeFormMessage.MAX_PAYLOAD_BYTES || length != buffer.readableBytes()) {
                throw new IllegalArgumentException("Invalid server settings form length");
            }
            return new ServerSettingsFormMessage(context, id, buffer.readCharSequence(length, StandardCharsets.UTF_8).toString());
        }

        @Override
        public void write(final ByteBuf buffer, final ServerSettingsFormMessage value) {
            final byte[] bytes = value.form.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > NativeFormMessage.MAX_PAYLOAD_BYTES) {
                throw new IllegalArgumentException("Server settings form exceeds the payload limit");
            }
            Types.VAR_INT.writePrimitive(buffer, FORMAT);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            Types.VAR_INT.writePrimitive(buffer, value.context);
            Types.VAR_INT.writePrimitive(buffer, value.formId);
            Types.VAR_INT.writePrimitive(buffer, bytes.length);
            buffer.writeBytes(bytes);
        }
    };

    public ServerSettingsFormMessage {
        if (context < 0 || form == null || form.length() > NativeFormMessage.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Invalid server settings form");
        }
    }

}
