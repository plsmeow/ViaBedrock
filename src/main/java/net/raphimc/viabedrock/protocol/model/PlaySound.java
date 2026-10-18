/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.api.model.SoundListenerRange;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

/** PlaySound positions are signed fixed-point coordinates in eighths of a block. */
public record PlaySound(String name, BlockPosition positionEighths, float volume, float pitch,
                        int loopCount, boolean bypassListenerRange, Long serverHandle, Float playbackPosition) {

    public static final Type<PlaySound> TYPE = new Type<>(PlaySound.class) {
        @Override
        public PlaySound read(final ByteBuf buffer) {
            final String name = BedrockTypes.STRING.read(buffer);
            final BlockPosition position = BedrockTypes.BLOCK_POSITION.read(buffer);
            final float volume = buffer.readFloatLE();
            final float pitch = buffer.readFloatLE();
            final int loops = BedrockTypes.VAR_INT.readPrimitive(buffer);
            final boolean bypassRange = buffer.readBoolean();
            final Long handle = buffer.readBoolean() ? buffer.readLongLE() : null;
            final Float playbackPosition = buffer.readBoolean() ? buffer.readFloatLE() : null;
            return new PlaySound(name, position, volume, pitch, loops, bypassRange, handle, playbackPosition);
        }

        @Override
        public void write(final ByteBuf buffer, final PlaySound value) {
            BedrockTypes.STRING.write(buffer, value.name);
            BedrockTypes.BLOCK_POSITION.write(buffer, value.positionEighths);
            buffer.writeFloatLE(value.volume);
            buffer.writeFloatLE(value.pitch);
            BedrockTypes.VAR_INT.writePrimitive(buffer, value.loopCount);
            buffer.writeBoolean(value.bypassListenerRange);
            buffer.writeBoolean(value.serverHandle != null);
            if (value.serverHandle != null) {
                buffer.writeLongLE(value.serverHandle);
            }
            buffer.writeBoolean(value.playbackPosition != null);
            if (value.playbackPosition != null) {
                buffer.writeFloatLE(value.playbackPosition);
            }
        }
    };

    /** Bedrock 1.26.51.1 admits a request strictly inside its supplied-volume listener radius. */
    public boolean passesListenerRange(final float listenerX, final float listenerY, final float listenerZ) {
        return this.bypassListenerRange || SoundListenerRange.passes(
                new Position3f(this.positionEighths.x() / 8F, this.positionEighths.y() / 8F, this.positionEighths.z() / 8F),
                new Position3f(listenerX, listenerY, listenerZ), this.volume);
    }

}
