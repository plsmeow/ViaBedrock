/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.chunk.BlockEntityWithBlockState;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;

public class CopperGolemStatueBlockEntityRewriter implements BlockEntityRewriter.Rewriter {

    private static final String[] POSES = {"standing", "sitting", "running", "star"};

    @Override
    public BlockEntity toJava(final UserConnection user, final BedrockBlockEntity bedrockBlockEntity) {
        final int currentId = user.get(ChunkTracker.class).getJavaBlockState(bedrockBlockEntity.position());
        final BlockState currentState = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(currentId);
        final BlockState posedState = javaBlockState(currentState, bedrockBlockEntity.tag());
        final int posedId = BedrockProtocol.MAPPINGS.getJavaBlockStates().getOrDefault(posedState, currentId);
        return new BlockEntityWithBlockState(bedrockBlockEntity.packedXZ(), bedrockBlockEntity.y(), posedId);
    }

    static BlockState javaBlockState(final BlockState currentState, final CompoundTag bedrockTag) {
        if (bedrockTag.get("Pose") instanceof IntTag poseTag) {
            final int pose = poseTag.asInt();
            if (pose >= 0 && pose < POSES.length) {
                return currentState.withProperty("copper_golem_pose", POSES[pose]);
            }
        }
        return currentState;
    }

}
