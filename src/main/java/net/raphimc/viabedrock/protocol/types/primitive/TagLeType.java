/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.types.primitive;

import com.viaversion.nbt.io.TagRegistry;
import com.viaversion.nbt.limiter.TagLimiter;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.api.io.LittleEndianByteBufInputStream;
import net.raphimc.viabedrock.api.io.LittleEndianByteBufOutputStream;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.io.IOException;
import java.io.UncheckedIOException;

public class TagLeType extends Type<Tag> {

    public TagLeType() {
        super(Tag.class);
    }

    @Override
    public Tag read(final ByteBuf buffer) {
        final byte id = buffer.readByte();
        if (id == 0) {
            return null;
        }

        try {
            BedrockTypes.UTF8_STRING.read(buffer);
            return TagRegistry.read(id, new TagInput(buffer), TagLimiter.noop(), 0);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void write(final ByteBuf buffer, final Tag value) {
        if (value == null) {
            buffer.writeByte(0);
            return;
        }

        buffer.writeByte(value.getTagId());
        BedrockTypes.UTF8_STRING.write(buffer, "");
        try {
            value.write(new TagOutput(buffer));
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Binary NBT preserves float infinities, but replaces float NaNs and all
    // non-finite doubles with positive zero. Keep this out of generic LE IO.
    private static final class TagInput extends LittleEndianByteBufInputStream {

        private TagInput(final ByteBuf buffer) {
            super(buffer);
        }

        @Override
        public float readFloat() {
            final float value = super.readFloat();
            return Float.isNaN(value) ? 0F : value;
        }

        @Override
        public double readDouble() {
            final double value = super.readDouble();
            return Double.isFinite(value) ? value : 0D;
        }

    }

    private static final class TagOutput extends LittleEndianByteBufOutputStream {

        private TagOutput(final ByteBuf buffer) {
            super(buffer);
        }

        @Override
        public void writeFloat(final float value) {
            super.writeFloat(Float.isNaN(value) ? 0F : value);
        }

        @Override
        public void writeDouble(final double value) {
            super.writeDouble(Double.isFinite(value) ? value : 0D);
        }

    }

}
