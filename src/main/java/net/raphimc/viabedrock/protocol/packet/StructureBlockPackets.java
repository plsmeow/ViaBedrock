/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.NumberTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.chunk.BedrockChunk;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureBlockType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureTemplateRequestOperation;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.StructureTemplateResponseType;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;
import net.raphimc.viabedrock.protocol.rewriter.blockentity.StructureBlockBlockEntityRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.StructureTemplateQueries;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static net.raphimc.viabedrock.protocol.rewriter.blockentity.StructureBlockBlockEntityRewriter.intValue;

/**
 * Translates the Java structure block editor to the Bedrock 1.26.60.5 structure editor packets.
 * The native editor sends StructureBlockUpdate with trigger set from its Save and Load buttons and without it when the
 * screen closes. Load also queries the saved template so the editor can show its size.
 */
public final class StructureBlockPackets {

    static final int DETECT_RADIUS = 80;
    private static final int UPDATE_DATA = 0;
    private static final int SAVE_AREA = 1;
    private static final int LOAD_AREA = 2;
    private static final int SCAN_AREA = 3;

    public static void register(final BedrockProtocol protocol) {
        protocol.registerServerbound(ServerboundPackets26_3.SET_STRUCTURE_BLOCK, ServerboundBedrockPackets.STRUCTURE_BLOCK_UPDATE, wrapper -> {
            final JavaStructureEdit edit = readJavaEdit(wrapper);
            final ChunkTracker chunks = wrapper.user().get(ChunkTracker.class);
            final BedrockBlockEntity blockEntity = chunks.getBlockEntity(edit.position());
            if (blockEntity == null || !"StructureBlock".equals(blockEntity.tag().getString("id")) || edit.updateType() < UPDATE_DATA
                    || edit.updateType() > SCAN_AREA) {
                wrapper.cancel();
                return;
            }

            final CompoundTag state = mergeJavaEdit(blockEntity.tag(), edit);
            if (edit.updateType() == SCAN_AREA) {
                detectArea(edit.position(), state.getString("structureName", ""), nearbyStructureBlocks(chunks, edit.position()))
                        .ifPresent(area -> {
                            area.applyTo(state);
                            final BlockEntity javaBlockEntity = BlockEntityRewriter.toJava(wrapper.user(), chunks.getBlockState(edit.position()),
                                    new BedrockBlockEntity(edit.position(), state));
                            if (javaBlockEntity != null && javaBlockEntity.tag() != null) {
                                PacketFactory.sendJavaBlockEntityData(wrapper.user(), edit.position(), javaBlockEntity);
                            }
                        });
            }
            if (edit.updateType() == LOAD_AREA) {
                requestTemplateQuery(wrapper.user(), edit.position(), state);
            }
            final ClientPlayerEntity player = wrapper.user().get(EntityTracker.class).getClientPlayer();
            writeUpdate(wrapper, edit.position(), state, player != null ? player.uniqueId() : -1L,
                    edit.updateType() == SAVE_AREA || edit.updateType() == LOAD_AREA);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.STRUCTURE_TEMPLATE_DATA_RESPONSE, null, wrapper -> {
            wrapper.cancel();
            final String name = wrapper.read(BedrockTypes.STRING); // structure name
            final Tag structure = wrapper.read(Types.BOOLEAN) ? wrapper.read(BedrockTypes.NETWORK_TAG) : null; // structure nbt
            final short responseType = wrapper.read(Types.UNSIGNED_BYTE); // response type
            // Export responses open the native file save dialog (0x1470a9cf0), which Java has no counterpart for.
            if (responseType != StructureTemplateResponseType.Query.getValue()) {
                return;
            }
            final StructureTemplateQueries queries = StructureTemplateQueries.of(wrapper.user());
            final int[] size = structureSize(structure);
            final ChunkTracker chunks = wrapper.user().get(ChunkTracker.class);
            for (BlockPosition position : queries.complete(name)) {
                final BedrockBlockEntity blockEntity = chunks.getBlockEntity(position);
                if (size == null || blockEntity == null || !"StructureBlock".equals(blockEntity.tag().getString("id"))
                        || intValue(blockEntity.tag(), "data", -1) != StructureBlockType.Load.getValue()
                        || !name.equals(blockEntity.tag().getString("structureName", ""))) {
                    continue;
                }
                // The load box shows the saved template size; the authoritative block entity keeps its own values.
                final CompoundTag preview = blockEntity.tag().copy();
                preview.putInt("xStructureSize", size[0]);
                preview.putInt("yStructureSize", size[1]);
                preview.putInt("zStructureSize", size[2]);
                final BlockEntity javaBlockEntity = BlockEntityRewriter.toJava(wrapper.user(), chunks.getBlockState(position),
                        new BedrockBlockEntity(position, preview));
                if (javaBlockEntity != null && javaBlockEntity.tag() != null) {
                    PacketFactory.sendJavaBlockEntityData(wrapper.user(), position, javaBlockEntity);
                }
            }
        });
    }

    /**
     * Answers a native STRUCTURE_EDITOR window. Java opens its own editor from the block entity, so the native window
     * closes at once. The native editor queries a Load mode template when it opens (0x1470a9020).
     */
    static void handleEditorOpen(final UserConnection user, final byte containerId, final BedrockBlockEntity blockEntity) {
        if (blockEntity != null && "StructureBlock".equals(blockEntity.tag().getString("id"))
                && intValue(blockEntity.tag(), "data", -1) == StructureBlockType.Load.getValue()) {
            requestTemplateQuery(user, blockEntity.position(), blockEntity.tag());
        }
        PacketFactory.sendBedrockContainerClose(user, containerId, ContainerType.NONE);
    }

    static void requestTemplateQuery(final UserConnection user, final BlockPosition position, final CompoundTag state) {
        final String name = state.getString("structureName", "");
        if (name.isEmpty()) {
            return;
        }
        StructureTemplateQueries.of(user).add(name, position);
        final PacketWrapper request = PacketWrapper.create(ServerboundBedrockPackets.STRUCTURE_TEMPLATE_DATA_REQUEST, user);
        writeTemplateRequest(request, position, state, StructureTemplateRequestOperation.QuerySavedStructure);
        request.sendToServer(BedrockProtocol.class);
    }

    static JavaStructureEdit readJavaEdit(final PacketWrapper wrapper) {
        final BlockPosition position = wrapper.read(Types.BLOCK_POSITION1_14); // position
        final int updateType = wrapper.read(Types.VAR_INT); // update type
        final int mode = wrapper.read(Types.VAR_INT); // mode
        final String name = wrapper.read(Types.STRING); // name
        final BlockPosition offset = new BlockPosition(wrapper.read(Types.BYTE), wrapper.read(Types.BYTE), wrapper.read(Types.BYTE)); // offset
        final BlockPosition size = new BlockPosition(wrapper.read(Types.BYTE), wrapper.read(Types.BYTE), wrapper.read(Types.BYTE)); // size
        final int mirror = wrapper.read(Types.VAR_INT); // mirror
        final int rotation = wrapper.read(Types.VAR_INT); // rotation
        final String data = wrapper.read(Types.STRING); // data
        final float integrity = wrapper.read(Types.FLOAT); // integrity
        final long seed = wrapper.read(Types.VAR_LONG); // seed
        final byte flags = wrapper.read(Types.BYTE); // flags
        return new JavaStructureEdit(position, updateType, mode, name, offset, size, mirror, rotation, data, integrity, seed,
                (flags & 1) != 0, (flags & 4) != 0);
    }

    /**
     * Applies a Java edit to a copy of the Bedrock block entity. A Java value that still shows the Bedrock value keeps the
     * Bedrock value. This preserves 3D Export mode, the XZ mirror, sizes and offsets beyond Java's limit of 48 and
     * integrity seeds outside the unsigned 32-bit range. Java has no include players, remove blocks, animation or redstone
     * save mode fields, so those keep their Bedrock values.
     */
    static CompoundTag mergeJavaEdit(final CompoundTag original, final JavaStructureEdit edit) {
        final CompoundTag state = original.copy();
        state.putString("structureName", edit.name());
        state.putString("dataField", edit.data());
        final int data = intValue(original, "data", StructureBlockType.Data.getValue());
        state.putInt("data", edit.mode() == StructureBlockBlockEntityRewriter.javaMode(data) ? data
                : StructureBlockBlockEntityRewriter.bedrockMode(edit.mode()));
        final int mirror = intValue(original, "mirror", 0);
        state.putByte("mirror", (byte) (edit.mirror() == StructureBlockBlockEntityRewriter.javaMirror(mirror) ? mirror
                : Math.max(0, Math.min(2, edit.mirror()))));
        state.putByte("rotation", (byte) StructureBlockBlockEntityRewriter.javaRotation(edit.rotation()));
        mergeAxes(original, state, "StructureOffset", edit.offset(), -StructureBlockBlockEntityRewriter.JAVA_MAX_OFFSET,
                StructureBlockBlockEntityRewriter.JAVA_MAX_OFFSET);
        mergeAxes(original, state, "StructureSize", edit.size(), 0, StructureBlockBlockEntityRewriter.JAVA_MAX_SIZE);
        final float integrity = original.get("integrity") instanceof NumberTag value ? value.asFloat() : 100F;
        state.putFloat("integrity", edit.integrity() == integrity / 100F ? integrity : Math.max(0F, Math.min(1F, edit.integrity())) * 100F);
        final long seed = original.get("seed") instanceof NumberTag value ? value.asLong() : 0L;
        state.putLong("seed", edit.seed() == seed ? seed : edit.seed() & 0xFFFFFFFFL);
        state.putByte("ignoreEntities", (byte) (edit.ignoreEntities() ? 1 : 0));
        state.putByte("showBoundingBox", (byte) (edit.showBoundingBox() ? 1 : 0));
        return state;
    }

    private static void mergeAxes(final CompoundTag original, final CompoundTag state, final String suffix, final BlockPosition java,
                                  final int min, final int max) {
        final int[] values = {java.x(), java.y(), java.z()};
        final String[] axes = {"x", "y", "z"};
        for (int i = 0; i < axes.length; i++) {
            final String key = axes[i] + suffix;
            final int bedrock = intValue(original, key, 0);
            state.putInt(key, values[i] == Math.max(min, Math.min(max, bedrock)) ? bedrock : values[i]);
        }
    }

    /** Writes the protocol 2225 StructureBlockUpdatePacket fields after the packet id. */
    static void writeUpdate(final PacketWrapper wrapper, final BlockPosition position, final CompoundTag state,
                            final long lastEditPlayer, final boolean trigger) {
        wrapper.write(BedrockTypes.BLOCK_POSITION, position); // block position
        wrapper.write(BedrockTypes.STRING, state.getString("structureName", "")); // structure name
        wrapper.write(Types.BOOLEAN, false); // redacted structure name
        wrapper.write(BedrockTypes.STRING, state.getString("dataField", "")); // data field
        wrapper.write(Types.BOOLEAN, intValue(state, "includePlayers", 0) != 0); // include players
        wrapper.write(Types.BOOLEAN, intValue(state, "showBoundingBox", 0) != 0); // show bounding box
        wrapper.write(BedrockTypes.VAR_INT, intValue(state, "data", StructureBlockType.Data.getValue())); // structure block type
        writeSettings(wrapper, state, lastEditPlayer);
        wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, intValue(state, "redstoneSaveMode", 0)); // redstone save mode
        wrapper.write(Types.BOOLEAN, trigger); // trigger
        wrapper.write(Types.BOOLEAN, false); // waterlogged
    }

    /** Writes the protocol 2225 StructureTemplateDataRequestPacket fields after the packet id. */
    static void writeTemplateRequest(final PacketWrapper wrapper, final BlockPosition position, final CompoundTag state,
                                     final StructureTemplateRequestOperation operation) {
        wrapper.write(BedrockTypes.STRING, state.getString("structureName", "")); // structure name
        wrapper.write(BedrockTypes.BLOCK_POSITION, position); // structure position
        writeSettings(wrapper, state, -1L);
        wrapper.write(Types.UNSIGNED_BYTE, (short) operation.getValue()); // requested operation
    }

    private static void writeSettings(final PacketWrapper wrapper, final CompoundTag state, final long lastEditPlayer) {
        final BlockPosition size = new BlockPosition(intValue(state, "xStructureSize", 0), intValue(state, "yStructureSize", 0),
                intValue(state, "zStructureSize", 0));
        wrapper.write(BedrockTypes.STRING, ""); // palette name
        wrapper.write(Types.BOOLEAN, intValue(state, "ignoreEntities", 0) != 0); // ignore entities
        wrapper.write(Types.BOOLEAN, intValue(state, "removeBlocks", 0) != 0); // ignore blocks
        wrapper.write(Types.BOOLEAN, false); // allow non-ticking chunks
        wrapper.write(BedrockTypes.BLOCK_POSITION, size); // structure size
        wrapper.write(BedrockTypes.BLOCK_POSITION, new BlockPosition(intValue(state, "xStructureOffset", 0),
                intValue(state, "yStructureOffset", 0), intValue(state, "zStructureOffset", 0))); // structure offset
        wrapper.write(BedrockTypes.VAR_LONG, lastEditPlayer); // last edit player
        wrapper.write(Types.UNSIGNED_BYTE, (short) intValue(state, "rotation", 0)); // rotation
        wrapper.write(Types.UNSIGNED_BYTE, (short) intValue(state, "mirror", 0)); // mirror
        wrapper.write(Types.UNSIGNED_BYTE, (short) intValue(state, "animationMode", 0)); // animation mode
        wrapper.write(BedrockTypes.FLOAT_LE, state.get("animationSeconds") instanceof NumberTag value ? value.asFloat() : 0F); // animation seconds
        wrapper.write(BedrockTypes.FLOAT_LE, state.get("integrity") instanceof NumberTag value ? value.asFloat() : 100F); // integrity value
        wrapper.write(BedrockTypes.UNSIGNED_INT_LE, (state.get("seed") instanceof NumberTag value ? value.asLong() : 0L) & 0xFFFFFFFFL); // integrity seed
        // The native loader derives the pivot from the size (0x14776a560).
        wrapper.write(BedrockTypes.POSITION_3F, new Position3f((size.x() - 1) * 0.5F, (size.y() - 1) * 0.5F, (size.z() - 1) * 0.5F)); // rotation pivot
    }

    static List<BedrockBlockEntity> nearbyStructureBlocks(final ChunkTracker chunks, final BlockPosition origin) {
        final List<BedrockBlockEntity> blockEntities = new ArrayList<>();
        for (int chunkX = (origin.x() - DETECT_RADIUS) >> 4; chunkX <= (origin.x() + DETECT_RADIUS) >> 4; chunkX++) {
            for (int chunkZ = (origin.z() - DETECT_RADIUS) >> 4; chunkZ <= (origin.z() + DETECT_RADIUS) >> 4; chunkZ++) {
                final BedrockChunk chunk = chunks.getChunk(chunkX, chunkZ);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity blockEntity : chunk.blockEntities()) {
                    blockEntities.add((BedrockBlockEntity) blockEntity);
                }
            }
        }
        return blockEntities;
    }

    /**
     * Reproduces the native Detect button (0x147125fb0 and 0x147769dd0). It encloses every corner structure block with the
     * same name within 80 blocks horizontally. A single corner encloses the structure block itself. The area between the
     * corners becomes the offset and size when each side spans at least three blocks.
     */
    static Optional<DetectedArea> detectArea(final BlockPosition origin, final String name,
                                                       final Iterable<BedrockBlockEntity> candidates) {
        final List<BlockPosition> corners = new ArrayList<>();
        for (BedrockBlockEntity candidate : candidates) {
            final BlockPosition position = candidate.position();
            if (Math.abs(position.x() - origin.x()) <= DETECT_RADIUS && Math.abs(position.z() - origin.z()) <= DETECT_RADIUS
                    && "StructureBlock".equals(candidate.tag().getString("id"))
                    && intValue(candidate.tag(), "data", -1) == StructureBlockType.Corner.getValue()
                    && Objects.equals(name, candidate.tag().getString("structureName", ""))) {
                corners.add(position);
            }
        }
        if (corners.isEmpty()) {
            return Optional.empty();
        }
        if (corners.size() == 1) {
            corners.add(origin);
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPosition corner : corners) {
            minX = Math.min(minX, corner.x());
            minY = Math.min(minY, corner.y());
            minZ = Math.min(minZ, corner.z());
            maxX = Math.max(maxX, corner.x());
            maxY = Math.max(maxY, corner.y());
            maxZ = Math.max(maxZ, corner.z());
        }
        if (maxX - minX < 2 || maxY - minY < 2 || maxZ - minZ < 2) {
            return Optional.empty();
        }
        return Optional.of(new DetectedArea(
                new BlockPosition(minX - origin.x() + 1, minY - origin.y() + 1, minZ - origin.z() + 1),
                new BlockPosition(maxX - minX - 1, maxY - minY - 1, maxZ - minZ - 1)));
    }

    static int[] structureSize(final Tag structure) {
        if (structure instanceof CompoundTag tag && tag.get("size") instanceof ListTag<?> size && size.size() == 3) {
            final int[] values = new int[3];
            for (int i = 0; i < 3; i++) {
                if (!(size.get(i) instanceof NumberTag value) || value.asInt() < 0) {
                    return null;
                }
                values[i] = value.asInt();
            }
            return values;
        }
        return null;
    }

    private StructureBlockPackets() {
    }

    record JavaStructureEdit(BlockPosition position, int updateType, int mode, String name, BlockPosition offset,
                             BlockPosition size, int mirror, int rotation, String data, float integrity, long seed,
                             boolean ignoreEntities, boolean showBoundingBox) {
    }

    record DetectedArea(BlockPosition offset, BlockPosition size) {

        void applyTo(final CompoundTag state) {
            state.putInt("xStructureOffset", this.offset.x());
            state.putInt("yStructureOffset", this.offset.y());
            state.putInt("zStructureOffset", this.offset.z());
            state.putInt("xStructureSize", this.size.x());
            state.putInt("yStructureSize", this.size.y());
            state.putInt("zStructureSize", this.size.z());
        }

    }

}
