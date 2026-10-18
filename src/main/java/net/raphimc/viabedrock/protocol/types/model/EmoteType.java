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
package net.raphimc.viabedrock.protocol.types.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.raphimc.viabedrock.protocol.model.EmoteData;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public final class EmoteType extends Type<EmoteData> {

    public EmoteType() {
        super("Emote", EmoteData.class);
    }

    @Override
    public EmoteData read(final ByteBuf buffer) {
        final long actor = BedrockTypes.UNSIGNED_VAR_LONG.readPrimitive(buffer);
        final UUID emote = UUID.fromString(BedrockTypes.STRING.read(buffer));
        final long ticks = Integer.toUnsignedLong(BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(buffer));
        final String xuid = BedrockTypes.STRING.read(buffer);
        final String platform = BedrockTypes.STRING.read(buffer);
        return new EmoteData(actor, emote, ticks, xuid, platform, buffer.readUnsignedByte());
    }

    @Override
    public void write(final ByteBuf buffer, final EmoteData emote) {
        BedrockTypes.UNSIGNED_VAR_LONG.writePrimitive(buffer, emote.runtimeId());
        BedrockTypes.STRING.write(buffer, emote.emoteId().toString());
        BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(buffer, (int) emote.lengthTicks());
        BedrockTypes.STRING.write(buffer, emote.xuid());
        BedrockTypes.STRING.write(buffer, emote.platformId());
        buffer.writeByte(emote.flags());
    }

}
