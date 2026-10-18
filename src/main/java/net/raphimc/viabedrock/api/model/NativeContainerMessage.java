/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;

import io.netty.buffer.ByteBuf;

import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Presentation inputs for an existing Java menu, resolved with the confirmed UI program; ordinary inventory packets retain item authority. A logical family also
 * carries its container size, and {@link NativeContainerItems} carries the slots that the Java menu cannot hold.
 */
public record NativeContainerMessage(int context, int menuId, long sequence, ContainerUi.Kind kind, String conditionTitle,
                                     boolean localizeTitle, boolean nativeActions, boolean awaitingContents,
                                     List<Integer> data, int containerSlots) {

    public static final String CHANNEL = "viabedrock:native_container_inputs_v1";
    public static final String CURRENT_CHANNEL = "viabedrock:native_container_inputs_v2";
    public static final String FAMILIES_CHANNEL = "viabedrock:native_container_inputs_v3";
    public static final String WORKSTATIONS_CHANNEL = "viabedrock:native_container_inputs_v4";
    public static final int MAX_PAYLOAD_BYTES = 1 << 20;
    private static final int MAX_TITLE_BYTES = 8192;
    public static final Type<NativeContainerMessage> TYPE = codec(1);
    public static final Type<NativeContainerMessage> CURRENT_TYPE = codec(2);

    public static final Type<NativeContainerMessage> FAMILIES_TYPE = codec(3);
    public static final Type<NativeContainerMessage> WORKSTATIONS_TYPE = codec(4);

    private static Type<NativeContainerMessage> codec(final int format) {
        return new Type<>(NativeContainerMessage.class) {

            @Override
            public NativeContainerMessage read(final ByteBuf buffer) {
                if (buffer.readableBytes() > MAX_PAYLOAD_BYTES
                        || Types.VAR_INT.readPrimitive(buffer) != format
                        || Types.VAR_INT.readPrimitive(buffer)
                                != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                    throw new IllegalArgumentException("Unsupported native container message");
                }
                final int context = Types.VAR_INT.readPrimitive(buffer);
                final int menuId = Types.VAR_INT.readPrimitive(buffer);
                final long sequence = Types.VAR_LONG.readPrimitive(buffer);
                final ContainerUi.Kind kind = ContainerUi.Kind.fromWireId(buffer.readUnsignedByte());
                requireFamily(format, kind);
                final int containerSlots = kind.logical() ? Types.VAR_INT.readPrimitive(buffer) : kind.containerSlots();
                final String title = readString(buffer, MAX_TITLE_BYTES);
                final int flags = buffer.readUnsignedByte();
                if ((flags & ~7) != 0) {
                    throw new IllegalArgumentException("Unknown native container flags");
                }
                final List<Integer> data = format >= 4 ? NativeContainerData.readData(buffer, kind) : List.of();
                if (buffer.isReadable()) {
                    throw new IllegalArgumentException("Trailing native container data");
                }
                return new NativeContainerMessage(context, menuId, sequence, kind, title, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0,
                        data, containerSlots);
            }

            @Override
            public void write(final ByteBuf buffer, final NativeContainerMessage value) {
                requireFamily(format, value.kind);
                final byte[] title = value.conditionTitle.getBytes(StandardCharsets.UTF_8);
                Types.VAR_INT.writePrimitive(buffer, format);
                Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
                Types.VAR_INT.writePrimitive(buffer, value.context);
                Types.VAR_INT.writePrimitive(buffer, value.menuId);
                Types.VAR_LONG.writePrimitive(buffer, value.sequence);
                buffer.writeByte(value.kind.wireId());
                if (value.kind.logical()) {
                    Types.VAR_INT.writePrimitive(buffer, value.containerSlots);
                }
                writeString(buffer, title);
                buffer.writeByte((value.localizeTitle ? 1 : 0) | (value.nativeActions ? 2 : 0) | (value.awaitingContents ? 4 : 0));
                if (format >= 4) {
                    NativeContainerData.writeData(buffer, value.data);
                }
            }
        };
    }

    public NativeContainerMessage {
        if (context < 1 || menuId < 0 || menuId > 255 || sequence <= 0 || kind == null || conditionTitle == null) {
            throw new IllegalArgumentException("Invalid native container identity");
        }
        kind.validateContainerSlots(containerSlots);
        data = List.copyOf(data);
        kind.validateData(data);
        if (conditionTitle.getBytes(StandardCharsets.UTF_8).length > MAX_TITLE_BYTES) {
            throw new IllegalArgumentException("Native container title exceeds the payload limit");
        }
    }

    /** The container view that a confirmed program resolves for this message. */
    public ContainerUi ui(final JsonUiProgram program) {
        return ContainerUi.forContext(program, new ContainerUi.Title(this.conditionTitle, this.localizeTitle), this.nativeActions);
    }

    private static void requireFamily(final int format, final ContainerUi.Kind kind) {
        if (format < kind.minimumFormat()) {
            throw new IllegalArgumentException("Native container family requires a newer channel");
        }
    }

    private static String readString(final ByteBuf buffer, final int limit) {
        final int length = Types.VAR_INT.readPrimitive(buffer);
        if (length < 0 || length > limit || length > buffer.readableBytes()) {
            throw new IllegalArgumentException("Invalid native container string length");
        }
        return buffer.readCharSequence(length, StandardCharsets.UTF_8).toString();
    }

    private static void writeString(final ByteBuf buffer, final byte[] bytes) {
        Types.VAR_INT.writePrimitive(buffer, bytes.length);
        buffer.writeBytes(bytes);
    }

}
