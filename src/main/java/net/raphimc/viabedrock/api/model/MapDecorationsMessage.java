/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * Native icons for the Java decorations of one map, in the same order as the Java MAP_ITEM_DATA decoration list.
 * A client that draws these replaces each Java sprite with the native atlas icon and multiplies it by the color.
 */
public record MapDecorationsMessage(int mapId, List<Decoration> decorations) {

    public static final String CHANNEL = "viabedrock:map_decorations_v1";
    /** Bedrock decorations hold at most 65535 entries; each one is two bytes or more on this channel. */
    private static final int MAX_DECORATIONS = 65535;
    public static final Type<MapDecorationsMessage> TYPE = new Type<>(MapDecorationsMessage.class) {
        @Override
        public MapDecorationsMessage read(final ByteBuf buffer) {
            final int mapId = Types.VAR_INT.readPrimitive(buffer);
            final int count = Types.VAR_INT.readPrimitive(buffer);
            if (count < 0 || count > MAX_DECORATIONS || count > buffer.readableBytes() / 5) {
                throw new IllegalArgumentException("Map decorations exceed the payload boundary");
            }
            final List<Decoration> decorations = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                decorations.add(new Decoration(buffer.readUnsignedByte(), buffer.readInt()));
            }
            if (buffer.isReadable()) {
                throw new IllegalArgumentException("Unexpected map decoration fields");
            }
            return new MapDecorationsMessage(mapId, decorations);
        }

        @Override
        public void write(final ByteBuf buffer, final MapDecorationsMessage message) {
            Types.VAR_INT.writePrimitive(buffer, message.mapId);
            Types.VAR_INT.writePrimitive(buffer, message.decorations.size());
            for (Decoration decoration : message.decorations) {
                buffer.writeByte(decoration.type());
                buffer.writeInt(decoration.argb());
            }
        }
    };

    public MapDecorationsMessage {
        decorations = List.copyOf(decorations);
    }

    /**
     * @param type Bedrock MapDecoration::Type value
     * @param argb tint in ARGB order
     */
    public record Decoration(int type, int argb) {
    }

}
