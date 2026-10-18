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
package net.raphimc.viabedrock.protocol.rewriter.blockentity;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.chunk.BlockEntityWithBlockState;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;

import java.util.Locale;

public final class ShulkerBoxBlockEntityRewriter extends LootableContainerBlockEntityRewriter {

    @Override
    public BlockEntity toJava(final UserConnection user, final BedrockBlockEntity bedrockBlockEntity) {
        final BlockEntity javaBlockEntity = super.toJava(user, bedrockBlockEntity);
        final int originalId = user.get(BlockStateRewriter.class).javaId(user.get(ChunkTracker.class).getBlockState(bedrockBlockEntity.position()));
        final BlockState original = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(originalId);
        final BlockState facing = withFacing(original, bedrockBlockEntity.tag());
        if (facing == original) {
            return javaBlockEntity;
        }
        final Integer javaId = BedrockProtocol.MAPPINGS.getJavaBlockStates().get(facing);
        return javaId == null ? javaBlockEntity : new BlockEntityWithBlockState(javaBlockEntity, javaId);
    }

    public static BlockState withFacing(final BlockState state, final CompoundTag tag) {
        if (state == null || tag == null || tag.get("facing") == null) {
            return state;
        }
        final Direction direction = Direction.getFromVerticalId(tag.getByte("facing", (byte) -1));
        return direction == null ? state : state.withProperty("facing", direction.name().toLowerCase(Locale.ROOT));
    }

}
