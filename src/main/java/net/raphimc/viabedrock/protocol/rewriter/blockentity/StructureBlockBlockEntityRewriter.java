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

import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntityImpl;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureBlockType;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;

public class StructureBlockBlockEntityRewriter implements BlockEntityRewriter.Rewriter {

    /** Java StructureMode order: SAVE, LOAD, CORNER, DATA. */
    public static final String[] JAVA_MODES = {"SAVE", "LOAD", "CORNER", "DATA"};
    /** Java Mirror order: NONE, LEFT_RIGHT, FRONT_BACK. */
    public static final String[] JAVA_MIRRORS = {"NONE", "LEFT_RIGHT", "FRONT_BACK"};
    /** Java Rotation order, which matches the Bedrock Rotation values 0 to 3. */
    public static final String[] JAVA_ROTATIONS = {"NONE", "CLOCKWISE_90", "CLOCKWISE_180", "COUNTERCLOCKWISE_90"};
    public static final int JAVA_MAX_OFFSET = 48;
    public static final int JAVA_MAX_SIZE = 48;

    @Override
    public BlockEntity toJava(final UserConnection user, final BedrockBlockEntity bedrockBlockEntity) {
        final CompoundTag bedrockTag = bedrockBlockEntity.tag();
        final CompoundTag javaTag = new CompoundTag();

        javaTag.putString("rotation", JAVA_ROTATIONS[javaRotation(intValue(bedrockTag, "rotation", 0))]);
        javaTag.putString("mirror", JAVA_MIRRORS[javaMirror(intValue(bedrockTag, "mirror", 0))]);
        javaTag.putString("mode", JAVA_MODES[javaMode(intValue(bedrockTag, "data", StructureBlockType.Data.getValue()))]);
        if (bedrockTag.get("integrity") instanceof NumberTag integrityTag) {
            javaTag.putFloat("integrity", integrityTag.asFloat() / 100F);
        }

        this.copy(bedrockTag, javaTag, "structureName", "name", StringTag.class);
        this.copy(bedrockTag, javaTag, "dataField", "metadata", StringTag.class);
        this.copy(bedrockTag, javaTag, "xStructureOffset", "posX", IntTag.class);
        this.copy(bedrockTag, javaTag, "yStructureOffset", "posY", IntTag.class);
        this.copy(bedrockTag, javaTag, "zStructureOffset", "posZ", IntTag.class);
        this.copy(bedrockTag, javaTag, "xStructureSize", "sizeX", IntTag.class);
        this.copy(bedrockTag, javaTag, "yStructureSize", "sizeY", IntTag.class);
        this.copy(bedrockTag, javaTag, "zStructureSize", "sizeZ", IntTag.class);
        this.copy(bedrockTag, javaTag, "ignoreEntities", ByteTag.class);
        this.copy(bedrockTag, javaTag, "isPowered", "powered", ByteTag.class);
        this.copy(bedrockTag, javaTag, "showBoundingBox", "showboundingbox", ByteTag.class);
        this.copy(bedrockTag, javaTag, "seed", LongTag.class);
        // Bedrock's removeBlocks skips blocks when saving or loading. Java's showair only renders air, so it has no counterpart.

        return new BlockEntityImpl(bedrockBlockEntity.packedXZ(), bedrockBlockEntity.y(), -1, javaTag);
    }

    /**
     * Maps a Bedrock StructureBlockType value to the Java StructureMode index. Java has no 3D Export mode. The native
     * 1.26.60.5 editor shows Export as Save when 3D export is unavailable (0x1470a9020). Java treats unknown modes as DATA.
     */
    public static int javaMode(final int bedrockType) {
        if (bedrockType == StructureBlockType.Save.getValue() || bedrockType == StructureBlockType.Export.getValue()) {
            return 0;
        } else if (bedrockType == StructureBlockType.Load.getValue()) {
            return 1;
        } else if (bedrockType == StructureBlockType.Corner.getValue()) {
            return 2;
        }
        return 3;
    }

    public static int bedrockMode(final int javaMode) {
        return switch (javaMode) {
            case 0 -> StructureBlockType.Save.getValue();
            case 1 -> StructureBlockType.Load.getValue();
            case 2 -> StructureBlockType.Corner.getValue();
            default -> StructureBlockType.Data.getValue();
        };
    }

    /** Bedrock Mirror is a bit set of X (1) and Z (2). Java cannot mirror both axes, so XZ shows as NONE. */
    public static int javaMirror(final int bedrockMirror) {
        return bedrockMirror == 1 || bedrockMirror == 2 ? bedrockMirror : 0;
    }

    public static int javaRotation(final int bedrockRotation) {
        return bedrockRotation >= 0 && bedrockRotation < JAVA_ROTATIONS.length ? bedrockRotation : 0;
    }

    public static int intValue(final CompoundTag tag, final String key, final int fallback) {
        return tag.get(key) instanceof NumberTag value ? value.asInt() : fallback;
    }

}
