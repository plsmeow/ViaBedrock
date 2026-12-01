/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The native tint of each shown boss bar. The Bedrock client draws a boss bar as one gray bar multiplied by the
 * color's tint, which Java's fixed colored bar textures cannot reproduce.
 *
 * @param bars every shown bar, by Java boss event id
 */
public record NativeBossBarTints(List<Bar> bars) {

    public static final String CHANNEL = "viabedrock:boss_bar_tints_v1";
    public static final int MAX_BARS = 64;
    public static final Type<NativeBossBarTints> TYPE = new Type<>(NativeBossBarTints.class) {
        @Override
        public NativeBossBarTints read(final ByteBuf b) {
            if (Types.VAR_INT.readPrimitive(b) != 1) {
                throw new IllegalArgumentException("Unsupported boss bar tint payload version");
            }
            final int count = Types.VAR_INT.readPrimitive(b);
            if (count < 0 || count > MAX_BARS) {
                throw new IllegalArgumentException("Invalid boss bar tint count");
            }
            final List<Bar> bars = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                bars.add(new Bar(new UUID(b.readLong(), b.readLong()), b.readInt()));
            }
            if (b.isReadable()) {
                throw new IllegalArgumentException("Unexpected boss bar tint payload fields");
            }
            return new NativeBossBarTints(bars);
        }

        @Override
        public void write(final ByteBuf b, final NativeBossBarTints tints) {
            Types.VAR_INT.writePrimitive(b, 1);
            Types.VAR_INT.writePrimitive(b, tints.bars.size());
            for (final Bar bar : tints.bars) {
                b.writeLong(bar.id.getMostSignificantBits()).writeLong(bar.id.getLeastSignificantBits());
                b.writeInt(bar.rgb);
            }
        }
    };

    public NativeBossBarTints {
        if (bars == null || bars.size() > MAX_BARS) {
            throw new IllegalArgumentException("Invalid boss bar tints");
        }
        bars = List.copyOf(bars);
    }

    /**
     * @param id the Java boss event id
     * @param rgb the native tint as 0xRRGGBB
     */
    public record Bar(UUID id, int rgb) {
        public Bar {
            if (id == null || (rgb & ~0xFFFFFF) != 0) {
                throw new IllegalArgumentException("Invalid boss bar tint");
            }
        }
    }

}
