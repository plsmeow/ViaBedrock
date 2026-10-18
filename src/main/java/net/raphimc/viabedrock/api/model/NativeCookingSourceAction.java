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

/** Start a selected-source transfer from the exact cooking frame displayed by the client. */
public record NativeCookingSourceAction(NativeCookingControl source, int sourceSlot, int destinationSlot,
                                        int quantity, Kind kind, long requestSequence) {

    public static final String CHANNEL = "viabedrock:native_cooking_source_v1";
    public static final int MAX_ENCODED_BYTES = 104;
    public static final Type<NativeCookingSourceAction> TYPE = new Type<>(NativeCookingSourceAction.class) {
        @Override
        public NativeCookingSourceAction read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_ENCODED_BYTES || buffer.readUnsignedByte() != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native cooking source action");
            }
            final var source = new NativeCookingControl(Types.VAR_INT.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), NativeCookingControl.Mode.ACTIVATE);
            final int sourceSlot = Types.VAR_INT.readPrimitive(buffer);
            final int destinationSlot = Types.VAR_INT.readPrimitive(buffer);
            final int quantity = Types.VAR_INT.readPrimitive(buffer);
            final int kind = buffer.readUnsignedByte();
            if (kind >= Kind.values().length) {
                throw new IllegalArgumentException("Unknown native cooking source action");
            }
            final var action = new NativeCookingSourceAction(source, sourceSlot, destinationSlot, quantity,
                    Kind.values()[kind], Types.VAR_LONG.readPrimitive(buffer));
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing native cooking source action fields");
            }
            return action;
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingSourceAction action) {
            buffer.writeByte(1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            final var source = action.source;
            Types.VAR_INT.writePrimitive(buffer, source.menuId());
            Types.VAR_LONG.writePrimitive(buffer, source.sequence());
            Types.VAR_LONG.writePrimitive(buffer, source.updateSequence());
            Types.VAR_LONG.writePrimitive(buffer, source.menuRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.inventoryRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.cursorRevision());
            Types.VAR_INT.writePrimitive(buffer, action.sourceSlot);
            Types.VAR_INT.writePrimitive(buffer, action.destinationSlot);
            Types.VAR_INT.writePrimitive(buffer, action.quantity);
            buffer.writeByte(action.kind.ordinal());
            Types.VAR_LONG.writePrimitive(buffer, action.requestSequence);
        }
    };

    public NativeCookingSourceAction {
        if (source == null || source.mode() != NativeCookingControl.Mode.ACTIVATE
                || sourceSlot < 0 || sourceSlot >= 39 || destinationSlot < 0 || destinationSlot >= 39
                || sourceSlot == destinationSlot || quantity < 1 || quantity > 255 || kind == null || requestSequence <= 0) {
            throw new IllegalArgumentException("Invalid native cooking source action");
        }
    }

    public boolean continues(final NativeCookingSourceAction start) {
        return start != null && start.kind == Kind.DRAW && this.kind == Kind.RETIRE
                && this.source.equals(start.source) && this.sourceSlot == start.sourceSlot
                && this.destinationSlot == start.destinationSlot && this.quantity == start.quantity
                && this.requestSequence > start.requestSequence;
    }

    /** DRAW admits the first destination; RETIRE safely ends its original queued operation. */
    public enum Kind {
        DRAW, TAP, RETIRE
    }

}
