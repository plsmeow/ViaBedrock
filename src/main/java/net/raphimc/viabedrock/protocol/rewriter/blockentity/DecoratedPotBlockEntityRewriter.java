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
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.NumberTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntityImpl;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;

import java.util.Map;
import java.util.function.Function;

public class DecoratedPotBlockEntityRewriter implements BlockEntityRewriter.Rewriter {

    private static final String[] SIDES = {"back", "left", "right", "front"};

    @Override
    public BlockEntity toJava(final UserConnection user, final BedrockBlockEntity bedrockBlockEntity) {
        final CompoundTag bedrockTag = bedrockBlockEntity.tag();
        final CompoundTag javaTag = new CompoundTag();

        if (bedrockTag.get("sherds") instanceof ListTag<?> bedrockSherds) {
            final CompoundTag sherds = rewriteSherds(bedrockSherds, this::javaSherd);
            if (sherds != null) {
                javaTag.put("sherds", sherds);
            }
        }
        this.copyItem(user, bedrockTag, javaTag, "item");
        this.copy(bedrockTag, javaTag, "LootTable", StringTag.class);
        if (bedrockTag.get("LootTableSeed") instanceof NumberTag seed) {
            javaTag.putLong("LootTableSeed", seed.asLong());
        }

        return new BlockEntityImpl(bedrockBlockEntity.packedXZ(), bedrockBlockEntity.y(), -1, javaTag);
    }

    static CompoundTag rewriteSherds(final ListTag<?> bedrockSherds, final Function<String, String> itemMapping) {
        if (bedrockSherds.size() != SIDES.length) {
            return null;
        }
        final CompoundTag javaSherds = new CompoundTag();
        for (int index = 0; index < SIDES.length; index++) {
            final Tag sherd = bedrockSherds.get(index);
            if (!(sherd instanceof StringTag identifier) || identifier.getValue().isEmpty()) {
                continue;
            }
            final String javaIdentifier = itemMapping.apply(identifier.getValue());
            if (javaIdentifier == null || javaIdentifier.equals("minecraft:brick")) {
                continue;
            }
            final CompoundTag item = new CompoundTag();
            item.putString("id", javaIdentifier);
            javaSherds.put(SIDES[index], item);
        }
        return javaSherds;
    }

    private String javaSherd(final String identifier) {
        final Map<Integer, BedrockMappingData.JavaItemMapping> metaMappings = BedrockProtocol.MAPPINGS.getBedrockToJavaMetaItems().get(identifier);
        if (metaMappings != null) {
            final BedrockMappingData.JavaItemMapping mapping = metaMappings.get(null);
            if (mapping != null) {
                return mapping.identifier();
            }
        }
        return BedrockProtocol.MAPPINGS.getJavaItems().containsKey(identifier) ? identifier : null;
    }

}
