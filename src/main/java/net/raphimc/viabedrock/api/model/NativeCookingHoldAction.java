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

/** Retain the starting frame while a held source returns its cursor and completes a partial pickup. */
public record NativeCookingHoldAction(NativeCookingControl source, int slot, Phase phase,
                                      int quantity, long requestSequence) {

    public static final String CHANNEL = "viabedrock:native_cooking_hold_v1";
    public static final int MAX_ENCODED_BYTES = 96;
    public static final Type<NativeCookingHoldAction> TYPE = new Type<>(NativeCookingHoldAction.class) {
        @Override
        public NativeCookingHoldAction read(final ByteBuf buffer) {
            if (buffer.readableBytes() > MAX_ENCODED_BYTES || buffer.readUnsignedByte() != 1
                    || Types.VAR_INT.readPrimitive(buffer) != ProtocolConstants.BEDROCK_PROTOCOL_VERSION) {
                throw new IllegalArgumentException("Unsupported native cooking hold");
            }
            final var source = new NativeCookingControl(Types.VAR_INT.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer),
                    Types.VAR_LONG.readPrimitive(buffer), NativeCookingControl.Mode.ACTIVATE);
            final int slot = Types.VAR_INT.readPrimitive(buffer);
            final int phase = buffer.readUnsignedByte();
            if (phase >= Phase.values().length) {
                throw new IllegalArgumentException("Unknown native cooking hold phase");
            }
            final var action = new NativeCookingHoldAction(source, slot, Phase.values()[phase],
                    Types.VAR_INT.readPrimitive(buffer), Types.VAR_LONG.readPrimitive(buffer));
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Trailing native cooking hold fields");
            }
            return action;
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingHoldAction action) {
            buffer.writeByte(1);
            Types.VAR_INT.writePrimitive(buffer, ProtocolConstants.BEDROCK_PROTOCOL_VERSION);
            final var source = action.source;
            Types.VAR_INT.writePrimitive(buffer, source.menuId());
            Types.VAR_LONG.writePrimitive(buffer, source.sequence());
            Types.VAR_LONG.writePrimitive(buffer, source.updateSequence());
            Types.VAR_LONG.writePrimitive(buffer, source.menuRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.inventoryRevision());
            Types.VAR_LONG.writePrimitive(buffer, source.cursorRevision());
            Types.VAR_INT.writePrimitive(buffer, action.slot);
            buffer.writeByte(action.phase.ordinal());
            Types.VAR_INT.writePrimitive(buffer, action.quantity);
            Types.VAR_LONG.writePrimitive(buffer, action.requestSequence);
        }
    };

    public NativeCookingHoldAction {
        if (source == null || source.mode() != NativeCookingControl.Mode.ACTIVATE || slot < 0 || slot >= 39
                || phase == null || requestSequence <= 0
                || (phase != Phase.COMPLETE ? quantity != 0 : quantity < 1 || quantity > 255)) {
            throw new IllegalArgumentException("Invalid native cooking hold");
        }
    }

    public boolean continues(final NativeCookingHoldAction start) {
        return start != null && start.phase == Phase.START && this.phase != Phase.START
                && this.source.equals(start.source) && this.slot == start.slot
                && this.requestSequence > start.requestSequence;
    }

    public enum Phase {
        START, COMPLETE, RETIRE
    }

}
