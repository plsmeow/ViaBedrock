/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureBlockType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureTemplateRequestOperation;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StructureBlockPacketsTest {

    private static final BlockPosition ORIGIN = new BlockPosition(100, 64, -20);

    @Test
    void writesTheProtocol2225StructureBlockUpdateLayout() throws Exception {
        final CompoundTag state = structureBlock(StructureBlockType.Save, "house");
        state.putString("dataField", "chest");
        state.putByte("includePlayers", (byte) 1);
        state.putByte("showBoundingBox", (byte) 1);
        state.putByte("ignoreEntities", (byte) 1);
        state.putByte("removeBlocks", (byte) 1);
        state.putInt("xStructureSize", 5);
        state.putInt("yStructureSize", 4);
        state.putInt("zStructureSize", 3);
        state.putInt("xStructureOffset", -2);
        state.putInt("yStructureOffset", 1);
        state.putInt("zStructureOffset", 0);
        state.putByte("rotation", (byte) 3);
        state.putByte("mirror", (byte) 2);
        state.putByte("animationMode", (byte) 1);
        state.putFloat("animationSeconds", 2.5F);
        state.putFloat("integrity", 75F);
        state.putLong("seed", 0x1_0000_0007L);
        state.putInt("redstoneSaveMode", 1);
        final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundBedrockPackets.STRUCTURE_BLOCK_UPDATE, null, null);
        StructureBlockPackets.writeUpdate(wrapper, ORIGIN, state, -9L, true);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ServerboundBedrockPackets.STRUCTURE_BLOCK_UPDATE.getId(), Types.VAR_INT.read(buffer));
            assertEquals(ORIGIN, BedrockTypes.BLOCK_POSITION.read(buffer));
            assertEquals("house", BedrockTypes.STRING.read(buffer));
            assertFalse(Types.BOOLEAN.read(buffer)); // no redacted name
            assertEquals("chest", BedrockTypes.STRING.read(buffer));
            assertTrue(Types.BOOLEAN.read(buffer)); // include players
            assertTrue(Types.BOOLEAN.read(buffer)); // show bounding box
            assertEquals(StructureBlockType.Save.getValue(), BedrockTypes.VAR_INT.read(buffer));
            assertSettings(buffer, -9L);
            assertEquals(1, BedrockTypes.UNSIGNED_VAR_INT.read(buffer)); // redstone save mode
            assertTrue(Types.BOOLEAN.read(buffer)); // trigger
            assertFalse(Types.BOOLEAN.read(buffer)); // waterlogged
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private static void assertSettings(final ByteBuf buffer, final long lastEditPlayer) {
        assertEquals("", BedrockTypes.STRING.read(buffer)); // palette
        assertTrue(Types.BOOLEAN.read(buffer)); // ignore entities
        assertTrue(Types.BOOLEAN.read(buffer)); // ignore blocks
        assertFalse(Types.BOOLEAN.read(buffer)); // non-ticking chunks
        assertEquals(new BlockPosition(5, 4, 3), BedrockTypes.BLOCK_POSITION.read(buffer));
        assertEquals(new BlockPosition(-2, 1, 0), BedrockTypes.BLOCK_POSITION.read(buffer));
        assertEquals(lastEditPlayer, BedrockTypes.VAR_LONG.read(buffer));
        assertEquals(3, buffer.readUnsignedByte()); // rotation
        assertEquals(2, buffer.readUnsignedByte()); // mirror
        assertEquals(1, buffer.readUnsignedByte()); // animation mode
        assertEquals(2.5F, BedrockTypes.FLOAT_LE.read(buffer));
        assertEquals(75F, BedrockTypes.FLOAT_LE.read(buffer));
        assertEquals(7L, BedrockTypes.UNSIGNED_INT_LE.read(buffer));
        assertEquals(new Position3f(2F, 1.5F, 1F), BedrockTypes.POSITION_3F.read(buffer));
    }

    @Test
    void writesSavedTemplateQueryWithTheEditorSettings() throws Exception {
        final CompoundTag state = structureBlock(StructureBlockType.Load, "house");
        state.putInt("xStructureSize", 5);
        state.putInt("yStructureSize", 4);
        state.putInt("zStructureSize", 3);
        state.putInt("xStructureOffset", -2);
        state.putInt("yStructureOffset", 1);
        state.putByte("ignoreEntities", (byte) 1);
        state.putByte("removeBlocks", (byte) 1);
        state.putByte("rotation", (byte) 3);
        state.putByte("mirror", (byte) 2);
        state.putByte("animationMode", (byte) 1);
        state.putFloat("animationSeconds", 2.5F);
        state.putFloat("integrity", 75F);
        state.putLong("seed", 7L);
        final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundBedrockPackets.STRUCTURE_TEMPLATE_DATA_REQUEST, null, null);
        StructureBlockPackets.writeTemplateRequest(wrapper, ORIGIN, state, StructureTemplateRequestOperation.QuerySavedStructure);

        final ByteBuf buffer = Unpooled.buffer();
        try {
            wrapper.writeToBuffer(buffer);
            assertEquals(ServerboundBedrockPackets.STRUCTURE_TEMPLATE_DATA_REQUEST.getId(), Types.VAR_INT.read(buffer));
            assertEquals("house", BedrockTypes.STRING.read(buffer));
            assertEquals(ORIGIN, BedrockTypes.BLOCK_POSITION.read(buffer));
            assertSettings(buffer, -1L);
            assertEquals(StructureTemplateRequestOperation.QuerySavedStructure.getValue(), buffer.readUnsignedByte());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void keepsBedrockValuesThatJavaShowsUnchanged() {
        final CompoundTag original = structureBlock(StructureBlockType.Export, "tower");
        original.putByte("mirror", (byte) 3);
        original.putInt("xStructureSize", 64);
        original.putInt("yStructureSize", 10);
        original.putInt("zStructureSize", 2);
        original.putInt("xStructureOffset", -60);
        original.putFloat("integrity", 33.3F);
        original.putLong("seed", 0x1_2345_6789L);
        original.putByte("includePlayers", (byte) 1);
        original.putByte("removeBlocks", (byte) 1);
        original.putByte("animationMode", (byte) 2);
        original.putFloat("animationSeconds", 4F);
        original.putInt("redstoneSaveMode", 1);

        // Java shows Export as SAVE, XZ as NONE and clamps 64 and -60 to 48 and -48.
        final CompoundTag merged = StructureBlockPackets.mergeJavaEdit(original, edit(0, "tower", new BlockPosition(-48, 0, 0),
                new BlockPosition(48, 10, 2), 0, 33.3F / 100F, 0x1_2345_6789L));

        assertEquals(StructureBlockType.Export.getValue(), merged.getInt("data"));
        assertEquals(3, merged.getByte("mirror"));
        assertEquals(64, merged.getInt("xStructureSize"));
        assertEquals(-60, merged.getInt("xStructureOffset"));
        assertEquals(33.3F, merged.getFloat("integrity"));
        assertEquals(0x1_2345_6789L, merged.getLong("seed"));
        assertEquals(1, merged.getByte("includePlayers"));
        assertEquals(1, merged.getByte("removeBlocks"));
        assertEquals(2, merged.getByte("animationMode"));
        assertEquals(4F, merged.getFloat("animationSeconds"));
        assertEquals(1, merged.getInt("redstoneSaveMode"));
    }

    @Test
    void appliesJavaChangesInBedrockUnits() {
        final CompoundTag original = structureBlock(StructureBlockType.Export, "tower");
        original.putByte("mirror", (byte) 3);
        original.putInt("xStructureSize", 64);
        original.putFloat("integrity", 100F);
        original.putLong("seed", 0L);

        final CompoundTag merged = StructureBlockPackets.mergeJavaEdit(original, edit(1, "bridge", new BlockPosition(3, -4, 5),
                new BlockPosition(12, 10, 2), 2, 0.5F, 0x1_0000_0003L));

        assertEquals(StructureBlockType.Load.getValue(), merged.getInt("data"));
        assertEquals("bridge", merged.getString("structureName"));
        assertEquals(2, merged.getByte("mirror")); // FRONT_BACK
        assertEquals(12, merged.getInt("xStructureSize"));
        assertEquals(-4, merged.getInt("yStructureOffset"));
        assertEquals(50F, merged.getFloat("integrity"));
        assertEquals(3L, merged.getLong("seed"));
        assertEquals(1, merged.getByte("rotation"));
        assertEquals(1, merged.getByte("showBoundingBox"));
        assertEquals(0, merged.getByte("ignoreEntities"));
    }

    @Test
    void detectsTheAreaBetweenMatchingCornersLikeTheNativeEditor() {
        final List<BedrockBlockEntity> blocks = List.of(
                corner(new BlockPosition(90, 60, -30), "house", StructureBlockType.Corner),
                corner(new BlockPosition(99, 70, -25), "house", StructureBlockType.Corner),
                corner(new BlockPosition(80, 50, -50), "other", StructureBlockType.Corner),
                corner(new BlockPosition(70, 40, -60), "house", StructureBlockType.Save),
                corner(new BlockPosition(ORIGIN.x() + 81, 60, -30), "house", StructureBlockType.Corner));

        final Optional<StructureBlockPackets.DetectedArea> area = StructureBlockPackets.detectArea(ORIGIN, "house", blocks);

        assertTrue(area.isPresent());
        assertEquals(new BlockPosition(-9, -3, -9), area.get().offset());
        assertEquals(new BlockPosition(8, 9, 4), area.get().size());
    }

    @Test
    void detectsFromTheStructureBlockWhenOnlyOneCornerMatches() {
        final Optional<StructureBlockPackets.DetectedArea> area = StructureBlockPackets.detectArea(ORIGIN, "house",
                List.of(corner(new BlockPosition(105, 70, -15), "house", StructureBlockType.Corner)));

        assertTrue(area.isPresent());
        assertEquals(new BlockPosition(1, 1, 1), area.get().offset());
        assertEquals(new BlockPosition(4, 5, 4), area.get().size());
        assertFalse(StructureBlockPackets.detectArea(ORIGIN, "house",
                List.of(corner(new BlockPosition(101, 70, -15), "house", StructureBlockType.Corner))).isPresent());
    }

    @Test
    void readsTheSavedTemplateSizeFromQueryResponses() {
        final CompoundTag template = new CompoundTag();
        final ListTag<IntTag> size = new ListTag<>(IntTag.class);
        size.add(new IntTag(7));
        size.add(new IntTag(3));
        size.add(new IntTag(9));
        template.put("size", size);

        assertArrayEquals(new int[]{7, 3, 9}, StructureBlockPackets.structureSize(template));
        assertNull(StructureBlockPackets.structureSize(new CompoundTag()));
        assertNull(StructureBlockPackets.structureSize(null));
    }

    private static StructureBlockPackets.JavaStructureEdit edit(final int mode, final String name, final BlockPosition offset,
                                                               final BlockPosition size, final int mirror, final float integrity,
                                                               final long seed) {
        return new StructureBlockPackets.JavaStructureEdit(ORIGIN, 0, mode, name, offset, size, mirror, 1, "", integrity, seed,
                false, true);
    }

    private static CompoundTag structureBlock(final StructureBlockType type, final String name) {
        final CompoundTag tag = new CompoundTag();
        tag.putString("id", "StructureBlock");
        tag.putInt("data", type.getValue());
        tag.putString("structureName", name);
        return tag;
    }

    private static BedrockBlockEntity corner(final BlockPosition position, final String name, final StructureBlockType type) {
        return new BedrockBlockEntity(position, structureBlock(type, name));
    }

}
