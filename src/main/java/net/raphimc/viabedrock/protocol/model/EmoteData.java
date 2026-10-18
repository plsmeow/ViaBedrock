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
package net.raphimc.viabedrock.protocol.model;

import java.util.UUID;

/** Bedrock 1.26.51 EmotePacketPayload (protocol 2193). */
public record EmoteData(long runtimeId, UUID emoteId, long lengthTicks, String xuid, String platformId, int flags) {

    public EmoteData {
        if (emoteId == null || xuid == null || platformId == null || lengthTicks < 0 || lengthTicks > 0xFFFFFFFFL || flags < 0 || flags > 255) {
            throw new IllegalArgumentException("Invalid emote packet fields");
        }
    }

}
