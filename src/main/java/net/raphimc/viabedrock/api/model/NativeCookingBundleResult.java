/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import java.util.Objects;

/** Replies retire only the exact cooking bundle command and its operation sound. */
public record NativeCookingBundleResult(NativeCookingBundleAction action, boolean accepted, boolean current, NativeBundleResult.Sound sound) {

    public static final String CHANNEL = "viabedrock:native_cooking_bundle_result_v1";
    public static final Type<NativeCookingBundleResult> TYPE = new Type<>(NativeCookingBundleResult.class) {
        @Override
        public NativeCookingBundleResult read(final ByteBuf buffer) {
            if (buffer.readableBytes() < 4 || buffer.readableBytes() > NativeCookingBundleAction.MAX_ENCODED_BYTES + 3) {
                throw new IllegalArgumentException("Invalid native cooking bundle result length");
            }
            final var action = NativeCookingBundleAction.TYPE.read(buffer.readSlice(buffer.readableBytes() - 3));
            final int accepted = buffer.readUnsignedByte();
            final int current = buffer.readUnsignedByte();
            final int sound = buffer.readUnsignedByte();
            if (accepted > 1 || current > 1 || sound >= NativeBundleResult.Sound.values().length) {
                throw new IllegalArgumentException("Invalid native cooking bundle result flags");
            }
            return new NativeCookingBundleResult(action, accepted == 1, current == 1, NativeBundleResult.Sound.values()[sound]);
        }

        @Override
        public void write(final ByteBuf buffer, final NativeCookingBundleResult result) {
            NativeCookingBundleAction.TYPE.write(buffer, result.action);
            buffer.writeBoolean(result.accepted).writeBoolean(result.current).writeByte(result.sound.ordinal());
        }
    };

    public NativeCookingBundleResult {
        Objects.requireNonNull(action);
        Objects.requireNonNull(sound);
        if (accepted ? sound != NativeBundleResult.sound(action.kind(), true)
                : sound != NativeBundleResult.Sound.NONE && sound != NativeBundleResult.sound(action.kind(), false)) {
            throw new IllegalArgumentException("Native cooking bundle sound does not match its result");
        }
    }

    public static NativeCookingBundleResult reply(final NativeCookingBundleAction action, final Boolean successful, final boolean current) {
        return new NativeCookingBundleResult(action, Boolean.TRUE.equals(successful), current, NativeBundleResult.sound(action.kind(), successful));
    }

}
