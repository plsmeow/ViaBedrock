/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.TrimDataStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;

public final class TrimDataPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.TRIM_DATA, null, wrapper -> {
            wrapper.cancel();
            wrapper.user().put(read(Unpooled.wrappedBuffer(wrapper.read(Types.REMAINING_BYTES))));
        });
    }

    /** Protocol 2225 sends the pattern list before the material list; every field is a hashed or plain string. */
    static TrimDataStorage read(final ByteBuf buffer) {
        final int patternCount = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
        final List<TrimDataStorage.Pattern> patterns = new ArrayList<>();
        for (int i = 0; i < patternCount; i++) {
            final String itemName = BedrockTypes.STRING.read(buffer);
            patterns.add(new TrimDataStorage.Pattern(itemName, BedrockTypes.STRING.read(buffer)));
        }
        final int materialCount = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
        final List<TrimDataStorage.Material> materials = new ArrayList<>();
        for (int i = 0; i < materialCount; i++) {
            final String materialId = BedrockTypes.STRING.read(buffer);
            final String color = BedrockTypes.STRING.read(buffer);
            materials.add(new TrimDataStorage.Material(materialId, color, BedrockTypes.STRING.read(buffer)));
        }
        return new TrimDataStorage(patterns, materials);
    }

    private TrimDataPackets() {
    }

}
