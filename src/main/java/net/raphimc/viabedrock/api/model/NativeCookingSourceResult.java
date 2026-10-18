/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import java.util.Objects;

/** A source action's admission and whether its original item authority remains current. */
public record NativeCookingSourceResult(NativeCookingSourceAction action, boolean accepted, boolean current) {

    public static final String CHANNEL = "viabedrock:native_cooking_source_result_v1";
    public static final Type<NativeCookingSourceResult> TYPE = new Type<>(NativeCookingSourceResult.class) {
        @Override
        public NativeCookingSourceResult read(final ByteBuf buffer) {
            if (buffer.readableBytes() < 3 || buffer.readableBytes() > NativeCookingSourceAction.MAX_ENCODED_BYTES + 2) {
                throw new IllegalArgumentException("Invalid native cooking source result length");
            }
            final var action = NativeCookingSourceAction.TYPE.read(buffer.readSlice(buffer.readableBytes() - 2));
            final int accepted = buffer.readUnsignedByte();
            final int current = buffer.readUnsignedByte();
            if (accepted > 1 || current > 1) {
                throw new IllegalArgumentException("Invalid native cooking source result flags");
            }
            return new NativeCookingSourceResult(action, accepted == 1, current == 1);
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingSourceResult result) {
            NativeCookingSourceAction.TYPE.write(buffer, result.action);
            buffer.writeBoolean(result.accepted);
            buffer.writeBoolean(result.current);
        }
    };

    public NativeCookingSourceResult {
        Objects.requireNonNull(action);
    }

}
