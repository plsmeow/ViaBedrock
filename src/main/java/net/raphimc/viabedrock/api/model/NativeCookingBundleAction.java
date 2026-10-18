/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;

/** Bundle commands retain the complete cooking publication identity and shared request order. */
public record NativeCookingBundleAction(NativeCookingControl source, String collection, int index,
                                         NativeBundleAction.Kind kind, int tooltipMode, int selectedCell, long requestSequence) {

    public static final String CHANNEL = "viabedrock:native_cooking_bundle_v1";
    public static final int MAX_ENCODED_BYTES = 256;
    public static final Type<NativeCookingBundleAction> TYPE = new Type<>(NativeCookingBundleAction.class) {
        @Override
        public NativeCookingBundleAction read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_ENCODED_BYTES || buffer.readUnsignedByte() != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native cooking bundle input");
            }
            final var source = new NativeCookingControl(Types.VAR_INT.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), NativeCookingControl.Mode.ACTIVATE);
            final String collection = Types.STRING.read(buffer);
            final int index = Types.VAR_INT.readPrimitive(buffer);
            final int kind = buffer.readUnsignedByte();
            if (kind >= NativeBundleAction.Kind.values().length) {
                throw new IllegalArgumentException("Unknown native cooking bundle input kind");
            }
            final var action = new NativeCookingBundleAction(source, collection, index, NativeBundleAction.Kind.values()[kind],
                    buffer.readUnsignedByte(), Types.VAR_INT.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer));
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing native cooking bundle input");
            }
            return action;
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingBundleAction action) {
            buffer.writeByte(1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            final var source = action.source;
            Types.VAR_INT.writePrimitive(buffer, source.menuId());
            Types.VAR_LONG.writePrimitive(buffer, source.sequence());
            Types.VAR_LONG.writePrimitive(buffer, source.updateSequence());
            Types.VAR_LONG.writePrimitive(buffer, source.menuRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.inventoryRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.cursorRevision());
            Types.STRING.write(buffer, action.collection);
            Types.VAR_INT.writePrimitive(buffer, action.index);
            buffer.writeByte(action.kind.ordinal()).writeByte(action.tooltipMode);
            Types.VAR_INT.writePrimitive(buffer, action.selectedCell);
            Types.VAR_LONG.writePrimitive(buffer, action.requestSequence);
        }
    };

    public NativeCookingBundleAction {
        if (source == null || source.mode() != NativeCookingControl.Mode.ACTIVATE || requestSequence <= 0) {
            throw new IllegalArgumentException("Invalid native cooking bundle authority");
        }
        NativeBundleAction.validateInput(collection, index, kind, tooltipMode, selectedCell);
    }

}
