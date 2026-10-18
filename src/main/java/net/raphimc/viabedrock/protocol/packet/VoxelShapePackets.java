/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.VoxelShapeRegistry;

public final class VoxelShapePackets {

    private VoxelShapePackets() {
    }

    public static void register(final BedrockProtocol protocol) {
        final PacketHandler handler = wrapper -> {
            wrapper.cancel();
            final var input = Unpooled.wrappedBuffer(wrapper.read(Types.REMAINING_BYTES));
            try {
                wrapper.user().get(VoxelShapeRegistry.class).read(input);
            } finally {
                input.release();
            }
        };
        protocol.registerClientboundTransition(ClientboundBedrockPackets.VOXEL_SHAPES,
                State.CONFIGURATION, handler, State.PLAY, handler);
    }

}
