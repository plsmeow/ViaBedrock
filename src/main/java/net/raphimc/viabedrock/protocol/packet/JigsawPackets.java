/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public final class JigsawPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerServerbound(ServerboundPackets26_3.SET_JIGSAW_BLOCK, ServerboundBedrockPackets.BLOCK_ENTITY_DATA, wrapper -> {
            final BlockPosition position = wrapper.read(Types.BLOCK_POSITION1_14);
            final String name = wrapper.read(Types.STRING);
            final String target = wrapper.read(Types.STRING);
            final String pool = wrapper.read(Types.STRING);
            final String finalState = wrapper.read(Types.STRING);
            final String joint = wrapper.read(Types.STRING);
            final int selectionPriority = wrapper.read(Types.VAR_INT);
            final int placementPriority = wrapper.read(Types.VAR_INT);

            final ChunkTracker chunks = wrapper.user().get(ChunkTracker.class);
            final BedrockBlockEntity blockEntity = chunks.getBlockEntity(position);
            final String blockTag = wrapper.user().get(BlockStateRewriter.class).tag(chunks.getBlockState(position));
            if (!CustomBlockTags.JIGSAW.equals(blockTag) || blockEntity == null
                    || !"JigsawBlock".equals(blockEntity.tag().getString("id"))
                    || !("aligned".equals(joint) || "rollable".equals(joint))) {
                wrapper.cancel();
                return;
            }

            writeUpdate(wrapper, position, blockEntity.tag(), name, target, pool, finalState,
                    joint, selectionPriority, placementPriority);
        });
    }

    static void writeUpdate(final PacketWrapper wrapper, final BlockPosition position, final CompoundTag original,
                            final String name, final String target, final String pool, final String finalState,
                            final String joint, final int selectionPriority, final int placementPriority) {
        // Send a complete compound without changing the authoritative snapshot before the server accepts it.
        final CompoundTag updated = original.copy();
        updated.putInt("x", position.x());
        updated.putInt("y", position.y());
        updated.putInt("z", position.z());
        updated.putString("name", name);
        updated.putString("target", target);
        updated.putString("target_pool", pool);
        updated.putString("final_state", finalState);
        updated.putString("joint", joint);
        updated.putInt("selection_priority", selectionPriority);
        updated.putInt("placement_priority", placementPriority);
        wrapper.write(BedrockTypes.BLOCK_POSITION, position);
        wrapper.write(BedrockTypes.NETWORK_TAG, updated);
    }

    private JigsawPackets() {
    }

}
