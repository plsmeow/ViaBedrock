/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import java.util.Objects;

/** An admission result for one hold phase, including phases delayed behind inventory replies. */
public record NativeCookingHoldResult(NativeCookingHoldAction action, boolean accepted) {

    public static final String CHANNEL = "viabedrock:native_cooking_hold_result_v1";
    public static final Type<NativeCookingHoldResult> TYPE = new Type<>(NativeCookingHoldResult.class) {
        @Override
        public NativeCookingHoldResult read(final ByteBuf buffer) {
            if (buffer.readableBytes() < 2 || buffer.readableBytes() > NativeCookingHoldAction.MAX_ENCODED_BYTES + 1) {
                throw new IllegalArgumentException("Invalid native cooking hold result length");
            }
            final var action = NativeCookingHoldAction.TYPE.read(buffer.readSlice(buffer.readableBytes() - 1));
            final int accepted = buffer.readUnsignedByte();
            if (accepted > 1) {
                throw new IllegalArgumentException("Invalid native cooking hold result flag");
            }
            return new NativeCookingHoldResult(action, accepted == 1);
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingHoldResult result) {
            NativeCookingHoldAction.TYPE.write(buffer, result.action);
            buffer.writeBoolean(result.accepted);
        }
    };

    public NativeCookingHoldResult {
        Objects.requireNonNull(action);
    }

}
