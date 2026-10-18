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
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.ChunkPosition;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntity;
import com.viaversion.viaversion.api.minecraft.blockentity.BlockEntityImpl;
import com.viaversion.viaversion.api.minecraft.chunks.*;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.chunk.ChunkType26_1;
import com.viaversion.viaversion.libs.fastutil.ints.IntObjectImmutablePair;
import com.viaversion.viaversion.libs.fastutil.ints.IntObjectPair;
import com.viaversion.viaversion.libs.fastutil.ints.IntSet;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.longs.Long2ObjectOpenHashMap;
import com.viaversion.viaversion.libs.fastutil.longs.LongOpenHashSet;
import com.viaversion.viaversion.libs.fastutil.longs.LongSet;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.CompactArrayUtil;
import com.viaversion.viaversion.util.MathUtil;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.chunk.BedrockChunk;
import net.raphimc.viabedrock.api.chunk.BlockEntityWithBlockState;
import net.raphimc.viabedrock.api.chunk.datapalette.BedrockBlockArray;
import net.raphimc.viabedrock.api.chunk.datapalette.BedrockDataPalette;
import net.raphimc.viabedrock.api.chunk.light.ChunkLight;
import net.raphimc.viabedrock.api.chunk.light.LightEngine;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSection;
import net.raphimc.viabedrock.api.chunk.section.BedrockChunkSectionImpl;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.Dimension;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.HeightmapType;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.data.generated.java.RegistryKeys;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.rewriter.BlockEntityRewriter;
import net.raphimc.viabedrock.protocol.rewriter.blockentity.ShulkerBoxBlockEntityRewriter;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.api.model.NativeBlockIdentifiers;
import net.raphimc.viabedrock.api.model.NativeBlockSection;

import io.netty.buffer.Unpooled;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.logging.Level;

public class ChunkTracker extends StoredObject {

    private static final int MAX_SUB_CHUNK_REQUEST_OFFSETS_PER_PACKET = 256;
    private static final long SUB_CHUNK_REQUEST_BUDGET_NANOS = 5_000_000L;

    private boolean nativeBlockWorldSent;
    private final Set<Integer> nativeBlockNames = new HashSet<>();

    private final Dimension dimension;
    private final int minY;
    private final int worldHeight;
    private final boolean skyLight;
    private final Type<Chunk> chunkType;
    private final byte[] blockLightEmission;
    private final byte[] blockOpacity;

    private final Long2ObjectMap<BedrockChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final Set<Long> dirtyChunks = new LinkedHashSet<>();

    private final Long2ObjectMap<int[][]> javaBlockStateCache = new Long2ObjectOpenHashMap<>(); // chunk key -> per section java block states
    private final Long2ObjectMap<BitSet[]> secondaryWaterCache = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectMap<ChunkLight> chunkLight = new Long2ObjectOpenHashMap<>(); // Only chunks sent to the client have cached light
    private final LongSet lightDirtyChunks = new LongOpenHashSet();
    private final LongSet pendingLightComputations = new LongOpenHashSet();
    private final Map<Long, Long> lightVersions = new HashMap<>();

    private static final int LIGHT_WORKERS = Math.min(2, Runtime.getRuntime().availableProcessors());
    private static final Semaphore LIGHT_SLOTS = new Semaphore(LIGHT_WORKERS);
    private static final ExecutorService LIGHT_EXECUTOR = Executors.newFixedThreadPool(LIGHT_WORKERS, target -> {
        final Thread thread = new Thread(target, "ViaBedrock Light Worker");
        thread.setDaemon(true);
        return thread;
    });

    private final PriorityQueue<SubChunkPosition> subChunkRequests = new PriorityQueue<>(this::compareSubChunkRequests);
    private final Set<SubChunkPosition> queuedSubChunkRequests = new HashSet<>();
    private final Set<SubChunkPosition> pendingSubChunks = new HashSet<>();
    private final BlockPredictionQueue blockPredictions = new BlockPredictionQueue();
    private final DeferredContainerOpens deferredContainerOpens = new DeferredContainerOpens();

    private int centerX = 0;
    private int centerZ = 0;
    private int radius;
    private final ChunksAheadOfCenter chunksAheadOfCenter = new ChunksAheadOfCenter();

    private final ChunkMappingDiagnostics mappingDiagnostics = new ChunkMappingDiagnostics(ViaBedrock.getPlatform().getLogger());

    public ChunkTracker(final UserConnection user, final Dimension dimension) {
        super(user);
        this.dimension = dimension;

        final Collection<CustomBlockVisual> customBlocks = user.get(ResourcePackStorage.class).getCustomBlockVisuals().values();
        this.blockLightEmission = customLightValues(BedrockProtocol.MAPPINGS.getJavaBlockLightEmission(), customBlocks, CustomBlockVisual::lightEmission);
        this.blockOpacity = customLightValues(BedrockProtocol.MAPPINGS.getJavaBlockOpacity(), customBlocks, CustomBlockVisual::lightDampening);

        final GameSessionStorage gameSession = user.get(GameSessionStorage.class);
        final CompoundTag registries = gameSession.getJavaRegistries();
        final String dimensionKey = this.dimension.getKey();
        final CompoundTag dimensionRegistry = registries.getCompoundTag(RegistryKeys.DIMENSION_TYPE);
        final CompoundTag biomeRegistry = registries.getCompoundTag(RegistryKeys.WORLDGEN_BIOME);
        final CompoundTag dimensionTag = dimensionRegistry.getCompoundTag(dimensionKey);
        this.minY = dimensionTag.getNumberTag("min_y").asInt();
        this.worldHeight = dimensionTag.getNumberTag("height").asInt();
        this.skyLight = dimensionTag.getNumberTag("has_skylight") != null && dimensionTag.getNumberTag("has_skylight").asByte() != 0;
        this.chunkType = new ChunkType26_1(this.worldHeight >> 4, MathUtil.ceilLog2(BedrockProtocol.MAPPINGS.getJavaBlockStates().size()), MathUtil.ceilLog2(biomeRegistry.size()));

        final ChunkTracker oldChunkTracker = user.get(ChunkTracker.class);
        this.radius = oldChunkTracker != null ? oldChunkTracker.radius : user.get(ClientSettingsStorage.class).viewDistance();
    }

    public void setCenter(final int x, final int z) {
        if (this.centerX != x || this.centerZ != z) {
            this.centerX = x;
            this.centerZ = z;
            // Queue priorities depend on the center, so rebuild the heap after it moves.
            final List<SubChunkPosition> requests = new ArrayList<>(this.subChunkRequests);
            this.subChunkRequests.clear();
            this.subChunkRequests.addAll(requests);
        }
        this.removeOutOfLoadDistanceChunks();
        for (final byte[] packet : this.chunksAheadOfCenter.takeLoadable(this::isInLoadDistance)) {
            PacketFactory.replayClientbound(PacketWrapper.create(ClientboundBedrockPackets.LEVEL_CHUNK, Unpooled.wrappedBuffer(packet), this.user()));
        }
    }

    /** Keeps a level chunk received outside the load range until the next center update decides whether to load it. */
    public void keepChunkAheadOfCenter(final int chunkX, final int chunkZ, final byte[] packet) {
        this.chunksAheadOfCenter.keep(chunkX, chunkZ, packet);
    }

    public void setRadius(final int radius) {
        this.radius = radius;
        this.removeOutOfLoadDistanceChunks();
    }

    public BedrockChunk createChunk(final int chunkX, final int chunkZ, final int nonNullSectionCount) {
        if (!this.isInLoadDistance(chunkX, chunkZ)) {
            return null;
        }
        if (!this.isInRenderDistance(chunkX, chunkZ)) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received chunk outside of render distance, but within load distance: " + chunkX + ", " + chunkZ);
            final EntityTracker entityTracker = this.user().get(EntityTracker.class);
            final PacketWrapper setChunkCacheCenter = PacketWrapper.create(ClientboundPackets26_3.SET_CHUNK_CACHE_CENTER, this.user());
            setChunkCacheCenter.write(Types.VAR_INT, (int) Math.floor(entityTracker.getClientPlayer().position().x()) >> 4); // chunk x
            setChunkCacheCenter.write(Types.VAR_INT, (int) Math.floor(entityTracker.getClientPlayer().position().z()) >> 4); // chunk z
            setChunkCacheCenter.send(BedrockProtocol.class);
        }

        final BedrockChunk chunk = new BedrockChunk(chunkX, chunkZ, new BedrockChunkSection[this.worldHeight >> 4]);
        for (int i = 0; i < nonNullSectionCount && i < chunk.getSections().length; i++) {
            chunk.getSections()[i] = new BedrockChunkSectionImpl();
        }
        for (int i = 0; i < chunk.getSections().length; i++) {
            if (chunk.getSections()[i] == null) {
                chunk.getSections()[i] = new BedrockChunkSectionImpl(true);
            }
        }
        final long chunkKey = ChunkPosition.chunkKey(chunk.getX(), chunk.getZ());
        this.chunks.put(chunkKey, chunk);
        this.javaBlockStateCache.remove(chunkKey);
        this.secondaryWaterCache.remove(chunkKey);

        return chunk;
    }

    public void unloadChunk(final ChunkPosition chunkPos) {
        final long chunkKey = chunkPos.chunkKey();
        this.chunks.remove(chunkKey);
        this.subChunkRequests.removeIf(position -> position.chunkX == chunkPos.chunkX()
            && position.chunkZ == chunkPos.chunkZ());
        this.queuedSubChunkRequests.removeIf(position -> position.chunkX == chunkPos.chunkX()
            && position.chunkZ == chunkPos.chunkZ());
        this.pendingSubChunks.removeIf(position -> position.chunkX == chunkPos.chunkX()
            && position.chunkZ == chunkPos.chunkZ());
        this.deferredContainerOpens.forgetChunk(chunkPos.chunkX(), chunkPos.chunkZ());
        this.dirtyChunks.remove(chunkKey);
        this.javaBlockStateCache.remove(chunkKey);
        this.secondaryWaterCache.remove(chunkKey);
        this.chunkLight.remove(chunkKey);
        this.lightDirtyChunks.remove(chunkKey);
        this.lightVersions.remove(chunkKey);
        this.invalidateNearbyLight(chunkPos.chunkX(), chunkPos.chunkZ());
        this.user().get(EntityTracker.class).removeItemFrame(chunkPos);

        this.sendNativeBlocks(new NativeBlockIdentifiers.Forget(this.dimension.ordinal(), chunkPos.chunkX(), chunkPos.chunkZ()));
        final PacketWrapper unloadChunk = PacketWrapper.create(ClientboundPackets26_3.FORGET_LEVEL_CHUNK, this.user());
        unloadChunk.write(Types.CHUNK_POSITION, chunkPos); // chunk position
        unloadChunk.send(BedrockProtocol.class);
        this.refreshNeighboringConnectedBorders(chunkPos.chunkX(), chunkPos.chunkZ());
    }

    public BedrockChunk getChunk(final int chunkX, final int chunkZ) {
        if (!this.isInLoadDistance(chunkX, chunkZ)) {
            return null;
        }
        return this.chunks.get(ChunkPosition.chunkKey(chunkX, chunkZ));
    }

    public BedrockChunkSection getChunkSection(final int chunkX, final int subChunkY, final int chunkZ) {
        final BedrockChunk chunk = this.getChunk(chunkX, chunkZ);
        if (chunk == null) {
            return null;
        }

        final int sectionIndex = subChunkY + Math.abs(this.minY >> 4);
        if (sectionIndex < 0 || sectionIndex >= chunk.getSections().length) {
            return null;
        }

        return chunk.getSections()[sectionIndex];
    }

    public BedrockChunkSection getChunkSection(final BlockPosition blockPosition) {
        return this.getChunkSection(blockPosition.x() >> 4, blockPosition.y() >> 4, blockPosition.z() >> 4);
    }

    public int getBlockState(final BlockPosition blockPosition) {
        return this.getBlockState(0, blockPosition);
    }

    public int getBlockState(final int layer, final BlockPosition blockPosition) {
        final BedrockChunkSection chunkSection = this.getChunkSection(blockPosition);
        if (chunkSection == null) {
            return this.bedrockAirId();
        }
        if (chunkSection.palettesCount(PaletteType.BLOCKS) <= layer) {
            return this.bedrockAirId();
        }
        return chunkSection.palettes(PaletteType.BLOCKS).get(layer).idAt(blockPosition.x() & 15, blockPosition.y() & 15, blockPosition.z() & 15);
    }

    public int getJavaBlockState(final BlockPosition blockPosition) {
        final int javaId = this.getUnconnectedJavaBlockState(blockPosition);
        final BlockState state = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(javaId);
        if (state != null && state.identifier().endsWith("shulker_box")) {
            final BedrockBlockEntity blockEntity = this.getBlockEntity(blockPosition);
            if (blockEntity != null) {
                final BlockState facing = ShulkerBoxBlockEntityRewriter.withFacing(state, blockEntity.tag());
                return BedrockProtocol.MAPPINGS.getJavaBlockStates().getOrDefault(facing, javaId);
            }
        }
        if (isUpperDoor(state)) {
            final ResourcePackStorage resourcePacks = this.user().get(ResourcePackStorage.class);
            if (resourcePacks != null && resourcePacks.getCustomBlockVisuals().containsKey(javaId)) {
                return javaId;
            }
            final BlockPosition lowerPosition = new BlockPosition(blockPosition.x(), blockPosition.y() - 1, blockPosition.z());
            final BlockState lowerState = this.getUnconnectedJavaBlockStateModel(lowerPosition);
            final BlockState connected = connectUpperDoor(state, lowerState);
            return BedrockProtocol.MAPPINGS.getJavaBlockStates().getOrDefault(connected, javaId);
        }
        if (ConnectedBlockShapes.isConnected(state)) {
            final BlockState connected = ConnectedBlockShapes.shape(blockPosition, state,
                    this::getUnconnectedJavaBlockStateModel, this::isRedstoneConductor);
            return BedrockProtocol.MAPPINGS.getJavaBlockStates().getOrDefault(connected, javaId);
        }
        return javaId;
    }

    private static boolean isUpperDoor(final BlockState state) {
        return state != null && state.identifier().endsWith("_door") && state.hasProperty("half", "upper");
    }

    static BlockState connectUpperDoor(final BlockState upper, final BlockState lower) {
        if (!isUpperDoor(upper) || lower == null || !lower.hasProperty("half", "lower")
                || !lower.properties().containsKey("open")
                || !upper.namespacedIdentifier().equals(lower.namespacedIdentifier())
                || !Objects.equals(upper.properties().get("powered"), lower.properties().get("powered"))) {
            return upper;
        }
        // Bedrock's upper half can retain a closed open_bit while the lower half opens.
        return upper.withProperty("open", lower.properties().get("open"));
    }

    public boolean isConnectedBlock(final BlockPosition position) {
        final BlockState state = this.getUnconnectedJavaBlockStateModel(position);
        return ConnectedBlockShapes.isConnected(state);
    }

    private int getUnconnectedJavaBlockState(final BlockPosition blockPosition) {
        final BedrockChunkSection chunkSection = this.getChunkSection(blockPosition);
        if (chunkSection == null || chunkSection.palettesCount(PaletteType.BLOCKS) == 0) {
            return ProtocolConstants.JAVA_AIR_ID;
        }

        final int sectionX = blockPosition.x() & 15;
        final int sectionY = blockPosition.y() & 15;
        final int sectionZ = blockPosition.z() & 15;

        return this.getJavaBlockState(chunkSection, sectionX, sectionY, sectionZ);
    }

    private BlockState getUnconnectedJavaBlockStateModel(final BlockPosition position) {
        return BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(this.getUnconnectedJavaBlockState(position));
    }

    private boolean isRedstoneConductor(final BlockState state) {
        if (state == null) {
            return false;
        }
        final Integer javaId = BedrockProtocol.MAPPINGS.getJavaBlockStates().get(state);
        return javaId != null && this.blockOpacity[javaId] == 15;
    }

    public int getJavaBlockState(final BedrockChunkSection section, final int sectionX, final int sectionY, final int sectionZ) {
        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
        final List<DataPalette> blockPalettes = section.palettes(PaletteType.BLOCKS);

        final int blockState0 = blockPalettes.get(0).idAt(sectionX, sectionY, sectionZ);
        int remappedBlockState = blockStateRewriter.javaId(blockState0);
        if (remappedBlockState == -1) {
            this.mappingDiagnostics.missingBlock(blockState0);
            remappedBlockState = ProtocolConstants.JAVA_AIR_ID;
        }

        if (blockPalettes.size() > 1) {
            final int blockState1 = blockPalettes.get(1).idAt(sectionX, sectionY, sectionZ);
            if (blockState1 != this.bedrockAirId()) {
                if (blockState0 == this.bedrockAirId()) {
                    final int fluid = blockStateRewriter.fluidJavaId(blockState1);
                    if (fluid != -1) {
                        remappedBlockState = fluid;
                    }
                } else if (CustomBlockTags.WATER.equals(blockStateRewriter.tag(blockState1))) { // Waterlogging
                    final int waterloggedBlockState = blockStateRewriter.waterlog(remappedBlockState);
                    if (waterloggedBlockState != -1) {
                        remappedBlockState = waterloggedBlockState;
                    } else {
                        this.mappingDiagnostics.missingWaterloggedBlock(blockState0);
                    }
                } else {
                    this.mappingDiagnostics.invalidSecondaryLayer(blockState0, blockState1);
                }
            }
        }

        return remappedBlockState;
    }

    int getLightBlockState(final BedrockChunkSection section, final int x, final int y, final int z) {
        final int nativeState = section.palettes(PaletteType.BLOCKS).get(0).idAt(x, y, z);
        return this.lightBlockState(nativeState, this.getJavaBlockState(section, x, y, z));
    }

    private int lightBlockState(final int nativeState, final int javaState) {
        final BlockState state = this.user().get(BlockStateRewriter.class).blockState(nativeState);
        // Some native blocks light differently from the Java carrier they share with another
        // native block. Substitute only in light snapshots, never render or collision states.
        if (state != null) {
            final int lightState = BedrockProtocol.MAPPINGS.getNativeLightState(state.namespacedIdentifier());
            if (lightState != -1) {
                return lightState;
            }
        }
        return javaState;
    }

    public BedrockBlockEntity getBlockEntity(final BlockPosition blockPosition) {
        final BedrockChunk chunk = this.getChunk(blockPosition.x() >> 4, blockPosition.z() >> 4);
        if (chunk == null) {
            return null;
        }
        return chunk.getBlockEntityAt(blockPosition);
    }

    public void addBlockEntity(final BedrockBlockEntity bedrockBlockEntity) {
        final BedrockChunk chunk = this.getChunk(bedrockBlockEntity.position().x() >> 4, bedrockBlockEntity.position().z() >> 4);
        if (chunk == null) {
            return;
        }

        chunk.removeBlockEntityAt(bedrockBlockEntity.position());
        chunk.blockEntities().add(bedrockBlockEntity);
    }

    public boolean isChunkLoaded(final ChunkPosition chunkPos) {
        if (!this.isInLoadDistance(chunkPos.chunkX(), chunkPos.chunkZ())) {
            return false;
        }
        return this.chunks.containsKey(chunkPos.chunkKey());
    }

    public boolean isInUnloadedChunkSection(final Position3f playerPosition) {
        final BlockPosition chunkSectionPosition = new BlockPosition((int) Math.floor(playerPosition.x()) >> 4, (int) Math.floor((playerPosition.y() - 1.62F)) >> 4, (int) Math.floor(playerPosition.z()) >> 4);
        final ChunkPosition chunkPos = new ChunkPosition(chunkSectionPosition.x(), chunkSectionPosition.z());
        if (!this.isChunkLoaded(chunkPos)) {
            return true;
        }
        final BedrockChunkSection chunkSection = this.getChunkSection(chunkSectionPosition.x(), chunkSectionPosition.y(), chunkSectionPosition.z());
        if (chunkSection == null) {
            return false;
        }
        if (chunkSection.hasPendingBlockUpdates()) {
            return true;
        }
        return this.dirtyChunks.contains(chunkPos.chunkKey());
    }

    public boolean isInLoadDistance(final int chunkX, final int chunkZ) {
        if (!this.isInRenderDistance(chunkX, chunkZ)) { // Bedrock accepts chunks outside the chunk render range and uses the player position as a center to determine if a chunk is allowed to be loaded
            final EntityTracker entityTracker = this.user().get(EntityTracker.class);
            if (entityTracker == null) {
                return false;
            }
            final int centerX = (int) Math.floor(entityTracker.getClientPlayer().position().x()) >> 4;
            final int centerZ = (int) Math.floor(entityTracker.getClientPlayer().position().z()) >> 4;
            return Math.abs(chunkX - centerX) <= this.radius && Math.abs(chunkZ - centerZ) <= this.radius;
        }

        return true;
    }

    public boolean isInRenderDistance(final int chunkX, final int chunkZ) {
        return Math.abs(chunkX - this.centerX) <= this.radius && Math.abs(chunkZ - this.centerZ) <= this.radius;
    }

    public void removeOutOfLoadDistanceChunks() {
        final Set<ChunkPosition> chunksToRemove = new HashSet<>();
        for (long chunkKey : this.chunks.keySet()) {
            final ChunkPosition chunkPos = new ChunkPosition(chunkKey);
            if (this.isInLoadDistance(chunkPos.chunkX(), chunkPos.chunkZ())) {
                continue;
            }

            chunksToRemove.add(chunkPos);
        }
        for (ChunkPosition chunkPos : chunksToRemove) {
            this.unloadChunk(chunkPos);
        }
    }

    public void requestSubChunks(final int chunkX, final int chunkZ, final int from, final int to) {
        for (int i = from; i < to; i++) {
            this.requestSubChunk(chunkX, i, chunkZ);
        }
    }

    public void requestSubChunk(final int chunkX, final int subChunkY, final int chunkZ) {
        if (!this.isInLoadDistance(chunkX, chunkZ)) {
            return;
        }
        final SubChunkPosition position = new SubChunkPosition(chunkX, subChunkY, chunkZ);
        if (this.pendingSubChunks.contains(position)) {
            return;
        }
        final BedrockChunk chunk = this.getChunk(chunkX, chunkZ);
        final int sectionIndex = subChunkY - (this.minY >> 4);
        if (chunk == null || sectionIndex < 0 || sectionIndex >= chunk.getSections().length
            || !chunk.getSections()[sectionIndex].hasPendingBlockUpdates()) {
            return;
        }
        if (this.queuedSubChunkRequests.add(position)) {
            this.subChunkRequests.add(position);
        }
    }

    public void retrySubChunk(final int chunkX, final int subChunkY, final int chunkZ) {
        // Native's subchunk callback erases a queued open whenever that subchunk is not loaded.
        this.deferredContainerOpens.forgetSubChunk(chunkX, subChunkY, chunkZ);
        this.pendingSubChunks.remove(new SubChunkPosition(chunkX, subChunkY, chunkZ));
        this.requestSubChunk(chunkX, subChunkY, chunkZ);
    }

    public boolean mergeSubChunk(final int chunkX, final int subChunkY, final int chunkZ, final BedrockChunkSection other, final List<BedrockBlockEntity> blockEntities) {
        if (!this.isInLoadDistance(chunkX, chunkZ)) {
            return false;
        }

        final SubChunkPosition position = new SubChunkPosition(chunkX, subChunkY, chunkZ);
        if (!this.pendingSubChunks.contains(position)) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received sub chunk that was not requested: " + position);
            return false;
        }
        this.pendingSubChunks.remove(position);

        final BedrockChunk chunk = this.getChunk(chunkX, chunkZ);
        if (chunk == null) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received sub chunk for unloaded chunk: " + position);
            return false;
        }

        final int sectionIndex = subChunkY - (this.minY >> 4);
        if (sectionIndex < 0 || sectionIndex >= chunk.getSections().length) {
            return false;
        }
        final BedrockChunkSection section = chunk.getSections()[sectionIndex];
        if (!section.hasPendingBlockUpdates()) {
            return false;
        }
        if (!mergeSectionIfPending(section, this.handleBlockPalette(other), this.bedrockAirId())) {
            return false;
        }
        this.invalidateJavaBlockStates(chunkX, subChunkY, chunkZ);
        blockEntities.forEach(blockEntity -> chunk.removeBlockEntityAt(blockEntity.position()));
        chunk.blockEntities().addAll(blockEntities);
        return true;
    }

    static boolean mergeSectionIfPending(final BedrockChunkSection section,
                                         final BedrockChunkSection other, final int airId) {
        if (!section.hasPendingBlockUpdates()) {
            return false;
        }
        section.mergeWith(other);
        section.applyPendingBlockUpdates(airId);
        return true;
    }

    public void trackBlockPrediction(final int sequence, final BlockPosition clickedPosition, final BlockPosition placedPosition) {
        final Set<BlockPosition> positions = clickedPosition.equals(placedPosition)
                ? Set.of(clickedPosition) : Set.of(clickedPosition, placedPosition);
        this.blockPredictions.add(sequence, positions, System.nanoTime());
    }

    public void observeBlockUpdates(final Collection<BlockPosition> positions) {
        this.blockPredictions.observeUpdates(positions, System.nanoTime());
    }

    public IntObjectPair<BlockEntity> handleBlockChange(final BlockPosition blockPosition, final int layer, final int blockState) {
        final BedrockChunkSection section = this.getChunkSection(blockPosition);
        if (section == null) {
            return null;
        }

        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
        final EntityTracker entityTracker = this.user().get(EntityTracker.class);
        final int sectionX = blockPosition.x() & 15;
        final int sectionY = blockPosition.y() & 15;
        final int sectionZ = blockPosition.z() & 15;

        if (section.hasPendingBlockUpdates()) {
            section.addPendingBlockUpdate(sectionX, sectionY, sectionZ, layer, blockState);
            return null;
        }

        while (section.palettesCount(PaletteType.BLOCKS) <= layer) {
            final BedrockDataPalette palette = new BedrockDataPalette();
            palette.addId(this.bedrockAirId());
            section.addPalette(PaletteType.BLOCKS, palette);
        }
        final DataPalette palette = section.palettes(PaletteType.BLOCKS).get(layer);
        final int prevBlockState = palette.idAt(sectionX, sectionY, sectionZ);
        final int previousJavaState = this.getLightBlockState(section, sectionX, sectionY, sectionZ);
        final String prevTag = blockStateRewriter.tag(prevBlockState);
        palette.setIdAt(sectionX, sectionY, sectionZ, blockState);
        final int currentJavaState = this.getLightBlockState(section, sectionX, sectionY, sectionZ);
        final String tag = blockStateRewriter.tag(blockState);

        int remappedBlockState = this.getJavaBlockState(blockPosition);
        if (!Objects.equals(prevTag, tag)) {
            this.getChunk(blockPosition.x() >> 4, blockPosition.z() >> 4).removeBlockEntityAt(blockPosition);
            entityTracker.removeItemFrame(blockPosition);
        }

        final boolean stateChanged = prevBlockState != blockState;
        if (stateChanged) {
            if (layer <= 1 && this.nativeBlocksEnabled()) {
                this.sendNativeBlocks(new NativeBlockIdentifiers.Update(this.dimension.ordinal(), blockPosition, layer, blockState));
            }
            this.invalidateJavaBlockStates(blockPosition.x() >> 4, blockPosition.y() >> 4, blockPosition.z() >> 4);
            if (layer == 1 && CustomBlockTags.WATER.equals(prevTag) != CustomBlockTags.WATER.equals(tag)) {
                // A custom carrier may have no Java waterlogged state. Its native fluid layer
                // still changes filtering, and both adding and removing it require a relight.
                this.invalidateLightRegion(blockPosition.x() >> 4, blockPosition.z() >> 4);
            } else if (changesLight(previousJavaState, currentJavaState,
                    this.blockLightEmission, this.blockOpacity)) {
                this.updateLightAfterBlockChange(blockPosition, previousJavaState, currentJavaState);
            }

            if (CustomBlockTags.ITEM_FRAME.equals(tag)) {
                entityTracker.spawnItemFrame(blockPosition, blockStateRewriter.blockState(blockState));
            }
        }

        if (BlockEntityRewriter.isBlockEntity(tag)) {
            final BedrockBlockEntity bedrockBlockEntity = this.getBlockEntity(blockPosition);
            BlockEntity javaBlockEntity = null;
            if (bedrockBlockEntity != null) {
                javaBlockEntity = BlockEntityRewriter.toJava(this.user(), blockState, bedrockBlockEntity);
                if (javaBlockEntity instanceof BlockEntityWithBlockState blockEntityWithBlockState) {
                    remappedBlockState = blockEntityWithBlockState.blockState();
                }
            } else if (stateChanged && BedrockProtocol.MAPPINGS.getJavaBlockEntities().containsKey(tag)) {
                final int javaType = BedrockProtocol.MAPPINGS.getJavaBlockEntities().get(tag);
                javaBlockEntity = new BlockEntityImpl(BlockEntity.pack(sectionX, sectionZ), (short) blockPosition.y(), javaType, new CompoundTag());
            }

            if (stateChanged && javaBlockEntity != null && javaBlockEntity.tag() != null) {
                return new IntObjectImmutablePair<>(remappedBlockState, javaBlockEntity);
            }
        }

        return new IntObjectImmutablePair<>(remappedBlockState, null);
    }

    static byte[] customLightValues(final byte[] vanilla, final Collection<CustomBlockVisual> visuals, final ToIntFunction<CustomBlockVisual> value) {
        if (visuals.isEmpty()) {
            return vanilla;
        }
        final byte[] result = vanilla.clone();
        for (final CustomBlockVisual visual : visuals) {
            if (visual.javaState() >= 0 && visual.javaState() < result.length) {
                result[visual.javaState()] = (byte) Math.max(0, Math.min(15, value.applyAsInt(visual)));
            }
        }
        return result;
    }

    static boolean changesLight(final int previousState, final int currentState, final byte[] emission, final byte[] opacity) {
        return emission[previousState] != emission[currentState] || opacity[previousState] != opacity[currentState];
    }

    private void updateLightAfterBlockChange(final BlockPosition position, final int previousState, final int currentState) {
        final int chunkX = position.x() >> 4;
        final int chunkZ = position.z() >> 4;
        final byte[] emission = this.blockLightEmission;
        final byte[] opacity = this.blockOpacity;
        final int previousEmission = emission[previousState] & 0xFF;
        final int currentEmission = emission[currentState] & 0xFF;
        if (opacity[previousState] != opacity[currentState] || currentEmission <= previousEmission) {
            this.invalidateLightRegion(chunkX, chunkZ);
            return;
        }

        // A chunk awaiting its first send or a replacement section may already have changed the
        // region without updating its neighbors' cached light. Refresh those caches first.
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                final long key = ChunkPosition.chunkKey(chunkX + dx, chunkZ + dz);
                if (this.dirtyChunks.contains(key) || (this.chunks.containsKey(key) && !this.chunkLight.containsKey(key))) {
                    this.invalidateLightRegion(chunkX, chunkZ);
                    return;
                }
            }
        }

        final long[] keys = new long[9];
        final ChunkLight[] cached = new ChunkLight[9];
        boolean hasCleanChunk = false;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                final int index = (dz + 1) * 3 + dx + 1;
                final long key = keys[index] = ChunkPosition.chunkKey(chunkX + dx, chunkZ + dz);
                final ChunkLight light = this.chunkLight.get(key);
                if (light == null) {
                    continue;
                }
                this.lightVersions.merge(key, 1L, Long::sum);
                if (this.lightDirtyChunks.contains(key) || this.pendingLightComputations.contains(key)) {
                    this.lightDirtyChunks.add(key);
                } else {
                    cached[index] = light;
                    hasCleanChunk = true;
                }
            }
        }
        if (!hasCleanChunk) {
            return;
        }

        final LightSnapshot snapshot = this.snapshotRegionStates(chunkX, chunkZ);
        final ChunkLight[] updated = LightEngine.brightenBlockLight(snapshot.states(),
            this.worldHeight >> 4, position.x() & 15, position.y() - this.minY, position.z() & 15,
            currentEmission, opacity, cached);
        for (int i = 0; i < updated.length; i++) {
            if (cached[i] == null || cached[i] == updated[i]) {
                continue;
            }
            final long key = keys[i];
            this.chunkLight.put(key, updated[i]);
            final LightPacketData data = buildDiffLightPacketData(updated[i], cached[i]);
            final ChunkPosition chunk = new ChunkPosition(key);
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.LIGHT_UPDATE, this.user());
            packet.write(Types.VAR_INT, chunk.chunkX());
            packet.write(Types.VAR_INT, chunk.chunkZ());
            this.writeLightData(packet, data);
            packet.send(BedrockProtocol.class);
        }
    }

    private void invalidateLightRegion(final int chunkX, final int chunkZ) {
        final long chunkKey = ChunkPosition.chunkKey(chunkX, chunkZ);
        if (this.chunkLight.containsKey(chunkKey)) {
            this.lightVersions.merge(chunkKey, 1L, Long::sum);
            this.lightDirtyChunks.add(chunkKey);
        }
        this.invalidateNearbyLight(chunkX, chunkZ);
    }

    public BedrockChunkSection handleBlockPalette(final BedrockChunkSection section) {
        this.replaceLegacyBlocks(section);
        this.resolvePersistentIds(section);
        return section;
    }

    /** Replay the authoritative state when a client advertises native support after chunk loading. */
    public void sendNativeBlockSnapshot() {
        if (!this.nativeBlocksEnabled()) {
            return;
        }
        this.nativeBlockWorldSent = false;
        this.sendNativeBlocks(new NativeBlockIdentifiers.Reset(this.dimension.ordinal(), this.minY, this.worldHeight, this.bedrockAirId(),
                this.user().get(GameSessionStorage.class).getBedrockBaseGameVersionText(),
                this.user().get(GameSessionStorage.class).getBedrockGenerator()));
        for (final BedrockChunk chunk : this.chunks.values()) {
            if (isChunkFullyLoaded(chunk)) {
                this.sendNativeChunk(chunk);
            }
        }
    }

    private boolean nativeBlocksEnabled() {
        return this.user().getProtocolInfo().getClientState() == State.PLAY
                && this.user().get(ChannelStorage.class).hasChannel(NativeBlockIdentifiers.CHANNEL);
    }

    private void sendNativeBlocks(final NativeBlockIdentifiers message) {
        if (!this.nativeBlocksEnabled()) {
            return;
        }
        if (message instanceof NativeBlockIdentifiers.Reset) {
            this.nativeBlockWorldSent = true;
            this.nativeBlockNames.clear();
        } else if (!this.nativeBlockWorldSent) {
            this.sendNativeBlocks(new NativeBlockIdentifiers.Reset(this.dimension.ordinal(), this.minY, this.worldHeight, this.bedrockAirId(),
                this.user().get(GameSessionStorage.class).getBedrockBaseGameVersionText(),
                this.user().get(GameSessionStorage.class).getBedrockGenerator()));
        }
        final int[] states = message instanceof NativeBlockIdentifiers.Section section ? section.blocks().palette()
                : message instanceof NativeBlockIdentifiers.Update update ? new int[]{update.state()} : new int[0];
        final List<NativeBlockIdentifiers.Name> names = new ArrayList<>();
        int bytes = 0;
        for (final int state : states) {
            if (!this.nativeBlockNames.add(state)) {
                continue;
            }
            final var block = this.user().get(BlockStateRewriter.class).blockState(state);
            final var name = new NativeBlockIdentifiers.Name(state, block == null ? "" : block.namespacedIdentifier(),
                    block == null ? Map.of() : block.properties(), this.user().get(BlockStateRewriter.class).fluidJavaId(state),
                    this.user().get(BlockStateRewriter.class).blockFriction(state), this.user().get(BlockStateRewriter.class).blockGeometry(state));
            final int size = name.encodedSize();
            if (!names.isEmpty() && (names.size() == 256 || bytes + size > NativeBlockIdentifiers.MAX_DICTIONARY_BYTES)) {
                this.sendNativeBlocks(new NativeBlockIdentifiers.Dictionary(this.dimension.ordinal(), names));
                names.clear();
                bytes = 0;
            }
            names.add(name);
            bytes += size;
        }
        if (!names.isEmpty()) {
            this.sendNativeBlocks(new NativeBlockIdentifiers.Dictionary(this.dimension.ordinal(), names));
        }
        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        payload.write(Types.STRING, NativeBlockIdentifiers.CHANNEL);
        payload.write(NativeBlockIdentifiers.TYPE, message);
        payload.send(BedrockProtocol.class);
    }

    private void sendNativeChunk(final BedrockChunk chunk) {
        if (!this.nativeBlocksEnabled()) {
            return;
        }
        final BedrockChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            for (int layer = 0; layer < 2; layer++) {
                this.sendNativeBlocks(new NativeBlockIdentifiers.Section(this.dimension.ordinal(), chunk.getX(),
                        (this.minY >> 4) + index, chunk.getZ(), layer, nativeBlockSection(sections[index], this.bedrockAirId(), layer)));
            }
        }
    }

    static NativeBlockSection nativeBlockSection(final BedrockChunkSection section, final int air, final int layer) {
        NativeBlockIdentifiers.layer(layer);
        final DataPalette palette = section == null || section.palettesCount(PaletteType.BLOCKS) <= layer
                ? null : section.palettes(PaletteType.BLOCKS).get(layer);
        if (palette == null || palette.size() == 1) {
            return new NativeBlockSection(new int[]{palette == null ? air : palette.idByIndex(0)}, new long[0]);
        }
        return NativeBlockSection.create(index -> palette.idAt(index & 15, index >> 8, index >> 4 & 15));
    }

    /**
     * Holds a ContainerOpen packet until the subchunk at its position arrives.
     * Bedrock 1.26.60.5 passes every open to 0x146b94140 with the packet position. It runs the open at once when
     * the chunk is missing or its subchunk is loaded, and otherwise queues it until that subchunk loads
     * (0x146b952c0, 0x146b8e0f0).
     *
     * @return whether the open waits for its subchunk
     */
    public boolean deferContainerOpen(final BlockPosition position, final byte[] packet) {
        final BedrockChunkSection section = this.getChunkSection(position);
        if (section == null || !section.hasPendingBlockUpdates()) {
            return false;
        }
        this.deferredContainerOpens.defer(position.x() >> 4, position.y() >> 4, position.z() >> 4, packet);
        return true;
    }

    private void replayDeferredContainerOpens(final int chunkX, final int chunkZ) {
        final List<byte[]> loaded = this.deferredContainerOpens.takeLoaded(chunkX, chunkZ, subChunkY -> {
            final BedrockChunkSection section = this.getChunkSection(chunkX, subChunkY, chunkZ);
            return section != null && !section.hasPendingBlockUpdates();
        });
        for (final byte[] packet : loaded) {
            PacketFactory.replayClientbound(PacketWrapper.create(ClientboundBedrockPackets.CONTAINER_OPEN, Unpooled.wrappedBuffer(packet), this.user()));
        }
    }

    public void sendChunkInNextTick(final int chunkX, final int chunkZ) {
        // Every path that completes Bedrock sections ends here.
        this.replayDeferredContainerOpens(chunkX, chunkZ);
        final BedrockChunk chunk = this.getChunk(chunkX, chunkZ);
        if (chunk == null || !isChunkFullyLoaded(chunk)) {
            return;
        }
        this.dirtyChunks.add(ChunkPosition.chunkKey(chunkX, chunkZ));
    }

    public void sendChunk(final int chunkX, final int chunkZ) {
        final BedrockChunk chunk = this.getChunk(chunkX, chunkZ);
        if (chunk == null || !isChunkFullyLoaded(chunk)) {
            return;
        }

        final Chunk remappedChunk = this.remapChunk(chunk);
        final ChunkLight light = this.computeChunkLight(chunkX, chunkZ);

        final PacketWrapper levelChunkWithLight = PacketWrapper.create(ClientboundPackets26_3.LEVEL_CHUNK_WITH_LIGHT, this.user());
        levelChunkWithLight.write(this.chunkType, remappedChunk); // chunk
        this.writeLightData(levelChunkWithLight, buildFullLightPacketData(light));
        levelChunkWithLight.send(BedrockProtocol.class);
        this.sendNativeChunk(chunk);
        final long chunkKey = ChunkPosition.chunkKey(chunkX, chunkZ);
        this.chunkLight.put(chunkKey, light);
        this.lightVersions.merge(chunkKey, 1L, Long::sum);
        // Initial lighting uses this chunk alone. Refresh its borders with any loaded neighbors.
        this.lightDirtyChunks.add(chunkKey);
        this.invalidateNearbyLight(chunkX, chunkZ);
        this.refreshNeighboringConnectedBorders(chunkX, chunkZ);
    }

    public void sendNearbyConnectedUpdates(final Collection<BlockPosition> changedPositions) {
        final Set<BlockPosition> candidates = new HashSet<>();
        for (BlockPosition changed : changedPositions) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    for (int x = -1; x <= 1; x++) {
                        if (Math.abs(x) + Math.abs(z) > 1) {
                            continue;
                        }
                        candidates.add(new BlockPosition(changed.x() + x, changed.y() + y, changed.z() + z));
                    }
                }
            }
        }
        candidates.removeAll(changedPositions);
        candidates.forEach(this::sendConnectedUpdate);
    }

    public void sendUpperDoorUpdates(final Collection<BlockPosition> changedPositions) {
        final Set<BlockPosition> changed = new HashSet<>(changedPositions);
        for (BlockPosition position : changedPositions) {
            final BlockState lower = this.getUnconnectedJavaBlockStateModel(position);
            if (lower == null || !lower.identifier().endsWith("_door") || !lower.hasProperty("half", "lower")) {
                continue;
            }
            final BlockPosition upperPosition = new BlockPosition(position.x(), position.y() + 1, position.z());
            if (changed.contains(upperPosition)) {
                continue;
            }
            final BlockState upper = this.getUnconnectedJavaBlockStateModel(upperPosition);
            if (!isUpperDoor(upper) || !upper.namespacedIdentifier().equals(lower.namespacedIdentifier())) {
                continue;
            }
            final PacketWrapper update = PacketWrapper.create(ClientboundPackets26_3.BLOCK_UPDATE, this.user());
            update.write(Types.BLOCK_POSITION1_14, upperPosition);
            update.write(Types.VAR_INT, this.getJavaBlockState(upperPosition));
            update.send(BedrockProtocol.class);
        }
    }

    private void refreshNeighboringConnectedBorders(final int chunkX, final int chunkZ) {
        this.refreshConnectedBorder(chunkX - 1, chunkZ, 15, 16, 0, 16);
        this.refreshConnectedBorder(chunkX + 1, chunkZ, 0, 1, 0, 16);
        this.refreshConnectedBorder(chunkX, chunkZ - 1, 0, 16, 15, 16);
        this.refreshConnectedBorder(chunkX, chunkZ + 1, 0, 16, 0, 1);
    }

    private void refreshConnectedBorder(final int chunkX, final int chunkZ, final int minX, final int maxX,
                                        final int minZ, final int maxZ) {
        final long key = ChunkPosition.chunkKey(chunkX, chunkZ);
        final BedrockChunk chunk = this.chunks.get(key);
        if (chunk == null || !this.chunkLight.containsKey(key)) {
            return;
        }
        final BlockStateRewriter rewriter = this.user().get(BlockStateRewriter.class);
        for (int sectionIndex = 0; sectionIndex < chunk.getSections().length; sectionIndex++) {
            final List<DataPalette> palettes = chunk.getSections()[sectionIndex].palettes(PaletteType.BLOCKS);
            if (palettes.isEmpty()) {
                continue;
            }
            final int sectionY = this.minY + (sectionIndex << 4);
            // Waterlogging changes properties, preserving the connected block's identifier.
            ConnectedBlockShapes.forEachCandidate(palettes.get(0), id -> ConnectedBlockShapes.isConnected(
                    BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(rewriter.javaId(id))),
                    minX, maxX, minZ, maxZ, local -> this.sendConnectedUpdate(new BlockPosition(
                            (chunkX << 4) + (local & 15), sectionY + (local >> 8), (chunkZ << 4) + ((local >> 4) & 15))));
        }
    }

    private void sendConnectedUpdate(final BlockPosition position) {
        if (!this.chunkLight.containsKey(ChunkPosition.chunkKey(position.x() >> 4, position.z() >> 4))
                || !this.isConnectedBlock(position)) {
            return;
        }
        final PacketWrapper update = PacketWrapper.create(ClientboundPackets26_3.BLOCK_UPDATE, this.user());
        update.write(Types.BLOCK_POSITION1_14, position);
        update.write(Types.VAR_INT, this.getJavaBlockState(position));
        update.send(BedrockProtocol.class);
    }

    private static LightPacketData buildFullLightPacketData(final ChunkLight light) {
        final int maskSize = light.skyLightLength();
        final BitSet skyLightMask = new BitSet(maskSize);
        final BitSet blockLightMask = new BitSet(maskSize);
        final BitSet emptySkyLightMask = new BitSet(maskSize);
        final BitSet emptyBlockLightMask = new BitSet(maskSize);
        final List<byte[]> skyLightArrays = new ArrayList<>();
        final List<byte[]> blockLightArrays = new ArrayList<>();
        for (int i = 0; i < maskSize; i++) {
            final byte[] skyLight = light.skyLight(i);
            final byte[] blockLight = light.blockLight(i);
            if (skyLight != null) {
                skyLightMask.set(i);
                skyLightArrays.add(skyLight);
            } else {
                emptySkyLightMask.set(i);
            }
            if (blockLight != null) {
                blockLightMask.set(i);
                blockLightArrays.add(blockLight);
            } else {
                emptyBlockLightMask.set(i);
            }
        }
        return new LightPacketData(skyLightMask, blockLightMask, emptySkyLightMask, emptyBlockLightMask, skyLightArrays, blockLightArrays);
    }

    private static LightPacketData buildDiffLightPacketData(final ChunkLight light, final ChunkLight previousLight) {
        final int maskSize = light.skyLightLength();
        final BitSet skyLightMask = new BitSet(maskSize);
        final BitSet blockLightMask = new BitSet(maskSize);
        final BitSet emptySkyLightMask = new BitSet(maskSize);
        final BitSet emptyBlockLightMask = new BitSet(maskSize);
        final List<byte[]> skyLightArrays = new ArrayList<>();
        final List<byte[]> blockLightArrays = new ArrayList<>();
        for (int i = 0; i < maskSize; i++) {
            final byte[] skyLight = light.skyLight(i);
            final byte[] blockLight = light.blockLight(i);
            if (!Arrays.equals(skyLight, previousLight.skyLight(i))) {
                if (skyLight != null) {
                    skyLightMask.set(i);
                    skyLightArrays.add(skyLight);
                } else {
                    emptySkyLightMask.set(i);
                }
            }
            if (!Arrays.equals(blockLight, previousLight.blockLight(i))) {
                if (blockLight != null) {
                    blockLightMask.set(i);
                    blockLightArrays.add(blockLight);
                } else {
                    emptyBlockLightMask.set(i);
                }
            }
        }
        return new LightPacketData(skyLightMask, blockLightMask, emptySkyLightMask, emptyBlockLightMask, skyLightArrays, blockLightArrays);
    }

    /**
     * Writes sky and block light masks and arrays in the format shared by
     * LEVEL_CHUNK_WITH_LIGHT and LIGHT_UPDATE.
     */
    private void writeLightData(final PacketWrapper wrapper, final LightPacketData lightData) {
        wrapper.write(Types.BIT_SET, lightData.skyLightMask()); // sky light mask
        wrapper.write(Types.BIT_SET, lightData.blockLightMask()); // block light mask
        wrapper.write(Types.BIT_SET, lightData.emptySkyLightMask()); // empty sky light mask
        wrapper.write(Types.BIT_SET, lightData.emptyBlockLightMask()); // empty block light mask
        wrapper.write(Types.VAR_INT, lightData.skyLightArrays().size()); // sky light length
        for (byte[] skyLight : lightData.skyLightArrays()) {
            wrapper.write(Types.BYTE_ARRAY_PRIMITIVE, skyLight); // sky light
        }
        wrapper.write(Types.VAR_INT, lightData.blockLightArrays().size()); // block light length
        for (byte[] blockLight : lightData.blockLightArrays()) {
            wrapper.write(Types.BYTE_ARRAY_PRIMITIVE, blockLight); // block light
        }
    }

    private void invalidateNearbyLight(final int chunkX, final int chunkZ) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                final long neighborKey = ChunkPosition.chunkKey(chunkX + dx, chunkZ + dz);
                if (!this.chunkLight.containsKey(neighborKey)) {
                    continue;
                }
                this.lightVersions.merge(neighborKey, 1L, Long::sum);
                this.lightDirtyChunks.add(neighborKey);
            }
        }
    }

    private static boolean isChunkFullyLoaded(final BedrockChunk chunk) {
        // Sections requested from Bedrock keep pending updates until their subchunk response arrives.
        for (final BedrockChunkSection section : chunk.getSections()) {
            if (section.hasPendingBlockUpdates()) {
                return false;
            }
        }
        return true;
    }

    private ChunkLight computeChunkLight(final int chunkX, final int chunkZ) {
        final int[][][] regionStates = new int[9][][];
        final BedrockChunk chunk = this.chunks.get(ChunkPosition.chunkKey(chunkX, chunkZ));
        regionStates[4] = this.snapshotChunkStates(chunk);
        final BitSet[][] secondaryWater = new BitSet[9][];
        secondaryWater[4] = this.snapshotSecondaryWater(chunk);
        return LightEngine.computeCenterLight(regionStates, secondaryWater, this.worldHeight >> 4, this.skyLight,
            this.blockLightEmission, this.blockOpacity);
    }

    /**
     * Copies the section references on the event loop. Each built section array is immutable, so
     * workers can read this snapshot while later subchunk merges replace cached sections.
     */
    private LightSnapshot snapshotRegionStates(final int chunkX, final int chunkZ) {
        final int[][][] regionStates = new int[9][][];
        final BitSet[][] secondaryWater = new BitSet[9][];
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                final BedrockChunk neighbor = this.chunks.get(ChunkPosition.chunkKey(chunkX + dx, chunkZ + dz));
                if (neighbor == null) {
                    continue;
                }

                final int chunkIndex = (dz + 1) * 3 + (dx + 1);
                regionStates[chunkIndex] = this.snapshotChunkStates(neighbor);
                secondaryWater[chunkIndex] = this.snapshotSecondaryWater(neighbor);
            }
        }
        return new LightSnapshot(regionStates, secondaryWater);
    }

    private int[][] snapshotChunkStates(final BedrockChunk chunk) {
        final int[][] states = this.getJavaBlockStates(chunk);
        for (int sectionIndex = 0; sectionIndex < states.length; sectionIndex++) {
            this.getJavaBlockStates(chunk, sectionIndex);
        }
        return states.clone();
    }

    private BitSet[] snapshotSecondaryWater(final BedrockChunk chunk) {
        final BitSet[] sections = this.secondaryWaterCache.computeIfAbsent(ChunkPosition.chunkKey(chunk.getX(), chunk.getZ()),
            key -> new BitSet[this.worldHeight >> 4]);
        final BlockStateRewriter rewriter = this.user().get(BlockStateRewriter.class);
        for (int i = 0; i < sections.length; i++) {
            if (sections[i] == null) {
                final List<DataPalette> palettes = chunk.getSections()[i].palettes(PaletteType.BLOCKS);
                sections[i] = palettes.size() > 1
                    ? secondaryWater(palettes.get(1), id -> CustomBlockTags.WATER.equals(rewriter.tag(id))) : new BitSet();
            }
        }
        return sections.clone();
    }

    static BitSet secondaryWater(final DataPalette palette, final IntPredicate isWater) {
        final BitSet water = new BitSet(ChunkSection.SIZE);
        final boolean[] entries = new boolean[palette.size()];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = isWater.test(palette.idByIndex(i));
        }
        if (entries.length == 1) {
            if (entries[0]) {
                water.set(0, ChunkSection.SIZE);
            }
            return water;
        }
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (entries[palette.paletteIndexAt(palette.index(x, y, z))]) {
                        water.set((y << 8) | (z << 4) | x);
                    }
                }
            }
        }
        return water;
    }

    private void submitLightUpdate(final long chunkKey, final LightUpdateTask task) {
        final ChunkPosition position = new ChunkPosition(chunkKey);
        final BedrockChunk chunk = this.chunks.get(chunkKey);
        final long version = this.lightVersions.getOrDefault(chunkKey, 0L);
        final LightSnapshot snapshot = this.snapshotRegionStates(position.chunkX(), position.chunkZ());
        this.pendingLightComputations.add(chunkKey);
        task.execute(LIGHT_EXECUTOR, this.user().getChannel().eventLoop(),
            () -> LightEngine.computeCenterLight(snapshot.states(), snapshot.secondaryWater(), this.worldHeight >> 4, this.skyLight,
                this.blockLightEmission, this.blockOpacity), (result, error) -> {
                this.pendingLightComputations.remove(chunkKey);
                if (!this.user().getChannel().isActive() || this.user().get(ChunkTracker.class) != this) {
                    return;
                }
                if (error != null) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Could not update chunk light", error);
                    return;
                }
                if (this.chunks.get(chunkKey) != chunk || !this.chunkLight.containsKey(chunkKey)) {
                    return;
                }
                if (this.lightVersions.getOrDefault(chunkKey, 0L) != version) {
                    this.lightDirtyChunks.add(chunkKey);
                    return;
                }

                final ChunkLight previousLight = this.chunkLight.put(chunkKey, result);
                final LightPacketData lightData = buildDiffLightPacketData(result, previousLight);
                if (lightData.skyLightArrays().isEmpty() && lightData.blockLightArrays().isEmpty()
                    && lightData.emptySkyLightMask().isEmpty() && lightData.emptyBlockLightMask().isEmpty()) {
                    return;
                }

                final PacketWrapper lightUpdate = PacketWrapper.create(ClientboundPackets26_3.LIGHT_UPDATE, this.user());
                lightUpdate.write(Types.VAR_INT, position.chunkX());
                lightUpdate.write(Types.VAR_INT, position.chunkZ());
                this.writeLightData(lightUpdate, lightData);
                lightUpdate.send(BedrockProtocol.class);
            });
    }

    private int[][] getJavaBlockStates(final BedrockChunk chunk) {
        return this.javaBlockStateCache.computeIfAbsent(ChunkPosition.chunkKey(chunk.getX(), chunk.getZ()), key -> new int[this.worldHeight >> 4][]);
    }

    private int[] getJavaBlockStates(final BedrockChunk chunk, final int sectionIndex) {
        final int[][] chunkStates = this.getJavaBlockStates(chunk);
        int[] states = chunkStates[sectionIndex];
        if (states == null) {
            states = chunkStates[sectionIndex] = this.buildJavaBlockStates(chunk.getSections()[sectionIndex]);
        }
        return states;
    }

    /**
     * Converts a section into light-only Java states, preserving native filtering, indexed with
     * {@code y * 256 | z * 16 | x}. Uniform sections retain only their one state.
     */
    int[] buildJavaBlockStates(final BedrockChunkSection section) {
        final List<DataPalette> blockPalettes = section.palettes(PaletteType.BLOCKS);
        if (blockPalettes.isEmpty()) {
            return new int[]{ProtocolConstants.JAVA_AIR_ID}; // All air
        }

        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
        final DataPalette layer0 = blockPalettes.get(0);
        final int[] entryJavaIds = new int[layer0.size()];
        for (int i = 0; i < entryJavaIds.length; i++) {
            final int javaId = blockStateRewriter.javaId(layer0.idByIndex(i));
            entryJavaIds[i] = this.lightBlockState(layer0.idByIndex(i), javaId != -1 ? javaId : ProtocolConstants.JAVA_AIR_ID);
        }
        if (layer0.size() == 1 && blockPalettes.size() == 1) {
            return entryJavaIds;
        }
        final int[] states = new int[ChunkSection.SIZE];
        if (layer0.size() == 1) {
            if (entryJavaIds[0] != ProtocolConstants.JAVA_AIR_ID) {
                Arrays.fill(states, entryJavaIds[0]);
            }
        } else {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        states[(y << 8) | (z << 4) | x] = entryJavaIds[layer0.paletteIndexAt(layer0.index(x, y, z))];
                    }
                }
            }
        }
        if (blockPalettes.size() > 1) {
            final DataPalette layer1 = blockPalettes.get(1);
            final int airId = this.bedrockAirId();
            if (layer1.size() != 1 || layer1.idByIndex(0) != airId) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            if (layer0.idAt(x, y, z) == airId || layer1.idAt(x, y, z) == airId
                                || !CustomBlockTags.WATER.equals(blockStateRewriter.tag(layer1.idAt(x, y, z)))) {
                                continue;
                            }
                            final int index = (y << 8) | (z << 4) | x;
                            // Light-only states have no Java waterlogged variant. The secondary
                            // water snapshot still applies native water filtering to them.
                            if (BedrockProtocol.MAPPINGS.isNativeLightState(states[index])) {
                                continue;
                            }
                            final int waterlogged = blockStateRewriter.waterlog(states[index]);
                            if (waterlogged != -1) {
                                states[index] = waterlogged;
                            }
                        }
                    }
                }
            }
        }
        return compactUniformSection(states);
    }

    static int[] compactUniformSection(final int[] states) {
        for (int i = 1; i < states.length; i++) {
            if (states[i] != states[0]) {
                return states;
            }
        }
        return new int[]{states[0]};
    }

    private void invalidateJavaBlockStates(final int chunkX, final int subChunkY, final int chunkZ) {
        final int[][] chunkStates = this.javaBlockStateCache.get(ChunkPosition.chunkKey(chunkX, chunkZ));
        if (chunkStates == null) {
            return;
        }

        final int sectionIndex = subChunkY + Math.abs(this.minY >> 4);
        if (sectionIndex >= 0 && sectionIndex < chunkStates.length) {
            chunkStates[sectionIndex] = null;
            final BitSet[] water = this.secondaryWaterCache.get(ChunkPosition.chunkKey(chunkX, chunkZ));
            if (water != null) {
                water[sectionIndex] = null;
            }
        }
    }

    public Dimension getDimension() {
        return this.dimension;
    }

    public int getMinY() {
        return this.minY;
    }

    public int getMaxY() {
        return this.worldHeight - Math.abs(this.minY);
    }

    public int getWorldHeight() {
        return this.worldHeight;
    }

    public int bedrockAirId() {
        return this.user().get(BlockStateRewriter.class).bedrockId(BedrockBlockState.AIR);
    }

    /** Approximate diagnostics without exposing the tracker's collection implementation. */
    public Statistics statistics() {
        return new Statistics(this.subChunkRequests.size(), this.pendingSubChunks.size(), this.chunks.size());
    }

    public boolean isEmpty() {
        boolean empty = true;
        empty &= this.chunks.isEmpty();
        empty &= this.subChunkRequests.isEmpty() && this.pendingSubChunks.isEmpty();
        return empty;
    }

    /**
     * The native client requests sub chunks once it has a local player, before PlayStatus PlayerSpawn.
     * Some servers wait for those requests before they confirm the spawn.
     */
    static boolean canRequestSubChunks(final EntityTracker entityTracker) {
        return entityTracker != null && entityTracker.getClientPlayer() != null;
    }

    public void tick() {
        final int acknowledgedSequence = this.blockPredictions.pollAcknowledgement(System.nanoTime());
        if (acknowledgedSequence > 0) {
            PacketFactory.sendJavaBlockChangedAck(this.user(), acknowledgedSequence);
        }
        // Keep request preparation and Java chunk sends within the same per-tick time budget.
        final long deadline = System.nanoTime() + 30_000_000L;
        if (canRequestSubChunks(this.user().get(EntityTracker.class))) {
            this.subChunkRequests.removeIf(s -> !this.isInLoadDistance(s.chunkX, s.chunkZ));
            this.queuedSubChunkRequests.removeIf(s -> !this.isInLoadDistance(s.chunkX, s.chunkZ));
            final long requestDeadline = Math.min(deadline, System.nanoTime() + SUB_CHUNK_REQUEST_BUDGET_NANOS);
            if (!this.subChunkRequests.isEmpty()) {
                final BlockPosition basePosition = new BlockPosition(this.centerX, 0, this.centerZ);
                while (!this.subChunkRequests.isEmpty() && System.nanoTime() < requestDeadline) {
                    final List<SubChunkPosition> requests = new ArrayList<>(Math.min(MAX_SUB_CHUNK_REQUEST_OFFSETS_PER_PACKET, this.subChunkRequests.size()));
                    do {
                        final SubChunkPosition position = this.subChunkRequests.remove();
                        this.queuedSubChunkRequests.remove(position);
                        requests.add(position);
                    } while (requests.size() < MAX_SUB_CHUNK_REQUEST_OFFSETS_PER_PACKET && !this.subChunkRequests.isEmpty() && System.nanoTime() < requestDeadline);
                    this.pendingSubChunks.addAll(requests);

                    final PacketWrapper subChunkRequest = PacketWrapper.create(ServerboundBedrockPackets.SUB_CHUNK_REQUEST, this.user());
                    subChunkRequest.write(BedrockTypes.VAR_INT, this.dimension.ordinal()); // dimension id
                    subChunkRequest.write(BedrockTypes.UNSIGNED_VAR_INT, requests.size()); // sub chunk offset count
                    for (SubChunkPosition position : requests) {
                        final BlockPosition offset = new BlockPosition(position.chunkX - basePosition.x(), position.subChunkY, position.chunkZ - basePosition.z());
                        subChunkRequest.write(BedrockTypes.SUB_CHUNK_OFFSET, offset); // offset
                    }
                    subChunkRequest.write(BedrockTypes.INT_LE, basePosition.x());
                    subChunkRequest.write(BedrockTypes.INT_LE, basePosition.y());
                    subChunkRequest.write(BedrockTypes.INT_LE, basePosition.z());
                    subChunkRequest.sendToServer(BedrockProtocol.class);
                }
            }
        }

        // Leave remaining chunk data queued when the tick budget is exhausted.
        // Send ready chunks outward from the current center, even when replies arrive out of order.
        final List<Long> readyChunks = new ArrayList<>(this.dirtyChunks);
        readyChunks.sort(Comparator.comparingLong(chunkKey -> {
            final ChunkPosition position = new ChunkPosition(chunkKey);
            return this.distanceToCenterSquared(position.chunkX(), position.chunkZ());
        }));
        for (long chunkKey : readyChunks) {
            if (System.nanoTime() >= deadline) {
                break;
            }
            this.dirtyChunks.remove(chunkKey);
            final ChunkPosition chunkPos = new ChunkPosition(chunkKey);
            this.sendChunk(chunkPos.chunkX(), chunkPos.chunkZ());
        }

        while (!this.lightDirtyChunks.isEmpty() && System.nanoTime() < deadline) {
            final LightUpdateTask task = LightUpdateTask.reserve(LIGHT_SLOTS);
            if (task == null) {
                break;
            }
            final OptionalLong update = takeLightUpdate(this.lightDirtyChunks, this.pendingLightComputations, this.chunkLight::containsKey);
            if (update.isEmpty()) {
                task.close();
                break;
            }
            final long chunkKey = update.getAsLong();
            try {
                this.submitLightUpdate(chunkKey, task);
            } catch (final RuntimeException e) {
                this.pendingLightComputations.remove(chunkKey);
                task.close();
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Could not submit chunk light update", e);
            } catch (final Error failure) {
                this.pendingLightComputations.remove(chunkKey);
                task.close();
                throw failure;
            }
        }
    }

    static OptionalLong takeLightUpdate(final LongSet dirty, final LongSet pending, final LongPredicate loaded) {
        final var iterator = dirty.iterator();
        while (iterator.hasNext()) {
            final long key = iterator.nextLong();
            if (!loaded.test(key)) {
                iterator.remove();
                continue;
            }
            // An older job can finish after column replacement and discard its snapshot.
            // Keep the newer column's refresh queued until that worker releases this key.
            if (pending.contains(key)) {
                continue;
            }
            iterator.remove();
            return OptionalLong.of(key);
        }
        return OptionalLong.empty();
    }

    private long distanceToCenterSquared(final int chunkX, final int chunkZ) {
        final long dx = (long) chunkX - this.centerX;
        final long dz = (long) chunkZ - this.centerZ;
        return dx * dx + dz * dz;
    }

    private int compareSubChunkRequests(final SubChunkPosition first, final SubChunkPosition second) {
        int result = Long.compare(this.distanceToCenterSquared(first.chunkX, first.chunkZ), this.distanceToCenterSquared(second.chunkX, second.chunkZ));
        if (result != 0) {
            return result;
        }
        result = Integer.compare(first.chunkX, second.chunkX);
        if (result != 0) {
            return result;
        }
        result = Integer.compare(first.chunkZ, second.chunkZ);
        if (result != 0) {
            return result;
        }
        return Integer.compare(first.subChunkY, second.subChunkY);
    }

    private Chunk remapChunk(final BedrockChunk chunk) {
        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);
        final int airId = this.bedrockAirId();

        final Chunk remappedChunk = new Chunk1_21_5(chunk.getX(), chunk.getZ(), new ChunkSection[chunk.getSections().length], new Heightmap[2], new ArrayList<>());

        final BedrockChunkSection[] bedrockSections = chunk.getSections();
        final ChunkSection[] remappedSections = remappedChunk.getSections();
        for (int idx = 0; idx < bedrockSections.length; idx++) {
            final BedrockChunkSection bedrockSection = bedrockSections[idx];
            final List<DataPalette> blockPalettes = bedrockSection.palettes(PaletteType.BLOCKS);
            final ChunkSection remappedSection = remappedSections[idx] = new ChunkSectionImpl(false);
            final DataPalette remappedBlockPalette = remappedSection.palette(PaletteType.BLOCKS);

            if (!blockPalettes.isEmpty()) {
                final DataPalette layer0 = blockPalettes.get(0);
                if (layer0.size() == 1) {
                    remappedBlockPalette.addId(layer0.idByIndex(0));
                } else {
                    this.transferPaletteData(layer0, remappedBlockPalette);
                }

                final String[] paletteIndexBlockStateTags = new String[layer0.size()];
                for (int i = 0; i < layer0.size(); i++) {
                    paletteIndexBlockStateTags[i] = blockStateRewriter.tag(layer0.idByIndex(i));
                }
                remappedBlockPalette.replaceIds(bedrockBlockState -> {
                    final int javaBlockState = blockStateRewriter.javaId(bedrockBlockState);
                    if (javaBlockState != -1) {
                        return javaBlockState;
                    } else {
                        this.mappingDiagnostics.missingBlock(bedrockBlockState);
                        return ProtocolConstants.JAVA_AIR_ID;
                    }
                });

                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            final String tag = paletteIndexBlockStateTags[layer0.paletteIndexAt(layer0.index(x, y, z))];
                            if (tag != null) {
                                if (tag.equals(CustomBlockTags.ITEM_FRAME)) {
                                    final BlockPosition position = new BlockPosition((chunk.getX() << 4) + x, this.minY + (idx << 4) + y, (chunk.getZ() << 4) + z);
                                    this.user().get(EntityTracker.class).spawnItemFrame(position, blockStateRewriter.blockState(layer0.idAt(x, y, z)));
                                } else if (BlockEntityRewriter.isBlockEntity(tag)) {
                                    final int absY = this.minY + (idx << 4) + y;
                                    final BlockPosition position = new BlockPosition((chunk.getX() << 4) + x, absY, (chunk.getZ() << 4) + z);
                                    final BedrockBlockEntity bedrockBlockEntity = chunk.getBlockEntityAt(position);
                                    if (bedrockBlockEntity != null) {
                                        final BlockEntity javaBlockEntity = BlockEntityRewriter.toJava(this.user(), layer0.idAt(x, y, z), bedrockBlockEntity);
                                        if (javaBlockEntity instanceof BlockEntityWithBlockState blockEntityWithBlockState) {
                                            remappedBlockPalette.setIdAt(x, y, z, blockEntityWithBlockState.blockState());
                                        }
                                        if (javaBlockEntity != null && javaBlockEntity.tag() != null) {
                                            remappedChunk.blockEntities().add(javaBlockEntity);
                                        }
                                    } else if (BedrockProtocol.MAPPINGS.getJavaBlockEntities().containsKey(tag)) {
                                        final int javaType = BedrockProtocol.MAPPINGS.getJavaBlockEntities().get(tag);
                                        final BlockEntity javaBlockEntity = new BlockEntityImpl(BlockEntity.pack(x, z), (short) absY, javaType, new CompoundTag());
                                        remappedChunk.blockEntities().add(javaBlockEntity);
                                    }
                                }
                            }
                        }
                    }
                }

                if (blockPalettes.size() > 1) {
                    final DataPalette layer1 = blockPalettes.get(1);
                    if (layer1.size() != 1 || layer1.idByIndex(0) != airId) {
                        for (int x = 0; x < 16; x++) {
                            for (int z = 0; z < 16; z++) {
                                for (int y = 0; y < 16; y++) {
                                    final int blockState1 = layer1.idAt(x, y, z);
                                    if (blockState1 == airId) {
                                        continue;
                                    }
                                    final int blockState0 = layer0.idAt(x, y, z);
                                    if (blockState0 == airId) {
                                        final int fluid = blockStateRewriter.fluidJavaId(blockState1);
                                        if (fluid != -1) {
                                            remappedBlockPalette.setIdAt(x, y, z, fluid);
                                        }
                                        continue;
                                    }

                                    if (CustomBlockTags.WATER.equals(blockStateRewriter.tag(blockState1))) { // Waterlogging
                                        final int waterloggedBlockState = blockStateRewriter.waterlog(remappedBlockPalette.idAt(x, y, z));
                                        if (waterloggedBlockState != -1) {
                                            remappedBlockPalette.setIdAt(x, y, z, waterloggedBlockState);
                                        } else {
                                            this.mappingDiagnostics.missingWaterloggedBlock(blockState0);
                                        }
                                    } else {
                                        this.mappingDiagnostics.invalidSecondaryLayer(blockState0, blockState1);
                                    }
                                }
                            }
                        }
                    }
                }

                final int sectionY = this.minY + (idx << 4);
                ConnectedBlockShapes.forEachCandidate(remappedBlockPalette, id -> {
                    final BlockState state = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(id);
                    return ConnectedBlockShapes.isConnected(state) || isUpperDoor(state);
                }, 0, 16, 0, 16, local -> {
                    final int x = local & 15;
                    final int y = local >> 8;
                    final int z = (local >> 4) & 15;
                    final BlockPosition position = new BlockPosition((chunk.getX() << 4) + x,
                            sectionY + y, (chunk.getZ() << 4) + z);
                    remappedBlockPalette.setIdAt(x, y, z, this.getJavaBlockState(position));
                });

                int nonAirBlockCount = 0;
                int fluidCount = 0;
                for (int i = 0; i < ChunkSection.SIZE; i++) {
                    final int javaBlockState = remappedBlockPalette.idAt(i);
                    if (javaBlockState != ProtocolConstants.JAVA_AIR_ID) {
                        nonAirBlockCount++;
                    }
                    if (BedrockProtocol.MAPPINGS.getJavaFluidBlockStates().contains(javaBlockState)) {
                        fluidCount++;
                    }
                }
                remappedSection.setNonAirBlocksCount(nonAirBlockCount);
                remappedSection.setFluidCount(fluidCount);
            } else {
                remappedBlockPalette.addId(ProtocolConstants.JAVA_AIR_ID);
            }

            final DataPalette biomePalette = bedrockSection.palette(PaletteType.BIOMES);
            final DataPalette remappedBiomePalette = new DataPaletteImpl(ChunkSection.BIOME_SIZE);
            remappedSection.addPalette(PaletteType.BIOMES, remappedBiomePalette);

            if (biomePalette != null) {
                if (biomePalette.size() == 1) {
                    remappedBiomePalette.addId(biomePalette.idByIndex(0));
                } else {
                    for (int x = 0; x < 4; x++) {
                        for (int z = 0; z < 4; z++) {
                            for (int y = 0; y < 4; y++) {
                                final BiomeAggregator subBiomes = new BiomeAggregator(4);
                                for (int subX = 0; subX < 4; subX++) {
                                    for (int subZ = 0; subZ < 4; subZ++) {
                                        for (int subY = 0; subY < 4; subY++) {
                                            subBiomes.record(biomePalette.idAt((x << 2) + subX, (y << 2) + subY, (z << 2) + subZ));
                                        }
                                    }
                                }
                                remappedBiomePalette.setIdAt(x, y, z, subBiomes.getMaxBiome());
                            }
                        }
                    }
                }

                remappedBiomePalette.replaceIds(bedrockBiome -> {
                    final String bedrockBiomeName = BedrockProtocol.MAPPINGS.getBedrockBiomes().inverse().get(bedrockBiome);
                    if (bedrockBiomeName != null) {
                        return BedrockProtocol.MAPPINGS.getJavaBiomes().get(bedrockBiomeName);
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing biome: " + bedrockBiome);
                        return BedrockProtocol.MAPPINGS.getJavaBiomes().get("the_void");
                    }
                });
            } else {
                remappedBiomePalette.addId(BedrockProtocol.MAPPINGS.getJavaBiomes().get("the_void"));
            }
        }

        final IntSet motionBlockingBlockStates = BedrockProtocol.MAPPINGS.getJavaHeightMapBlockStates().get("motion_blocking");
        final int[] worldSurface = new int[16 * 16];
        final int[] motionBlocking = new int[16 * 16];
        Arrays.fill(worldSurface, Integer.MIN_VALUE);
        Arrays.fill(motionBlocking, Integer.MIN_VALUE);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                final int index = (z << 4) + x;
                FIND_Y:
                for (int idx = remappedSections.length - 1; idx >= 0; idx--) {
                    final DataPalette blockPalette = remappedSections[idx].palette(PaletteType.BLOCKS);
                    if (blockPalette.size() == 1 && blockPalette.idByIndex(0) == ProtocolConstants.JAVA_AIR_ID) {
                        continue;
                    }

                    for (int y = 15; y >= 0; y--) {
                        final int blockState = blockPalette.idAt(x, y, z);
                        if (blockState != ProtocolConstants.JAVA_AIR_ID) {
                            final int value = (idx << 4) + y + 1;

                            if (worldSurface[index] == Integer.MIN_VALUE) {
                                worldSurface[index] = value;
                            }
                            if (motionBlocking[index] == Integer.MIN_VALUE && motionBlockingBlockStates.contains(blockState)) {
                                motionBlocking[index] = value;
                                break FIND_Y;
                            }
                        }
                    }
                }

                if (worldSurface[index] == Integer.MIN_VALUE) {
                    worldSurface[index] = this.minY;
                }
                if (motionBlocking[index] == Integer.MIN_VALUE) {
                    motionBlocking[index] = this.minY;
                }
            }
        }

        final int bitsPerEntry = MathUtil.ceilLog2(this.worldHeight + 1);
        remappedChunk.heightmaps()[0] = new Heightmap(HeightmapType.WORLD_SURFACE.ordinal(), CompactArrayUtil.createCompactArrayWithPadding(bitsPerEntry, worldSurface.length, i -> worldSurface[i]));
        remappedChunk.heightmaps()[1] = new Heightmap(HeightmapType.MOTION_BLOCKING.ordinal(), CompactArrayUtil.createCompactArrayWithPadding(bitsPerEntry, motionBlocking.length, i -> motionBlocking[i]));

        return remappedChunk;
    }

    private void resolvePersistentIds(final BedrockChunkSection bedrockSection) {
        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);

        final List<DataPalette> palettes = bedrockSection.palettes(PaletteType.BLOCKS);
        for (DataPalette palette : palettes) {
            if (palette instanceof BedrockDataPalette bedrockPalette) {
                if (bedrockPalette.usesPersistentIds()) {
                    bedrockPalette.resolvePersistentIds(bedrockBlockStateTag -> {
                        if (!(bedrockBlockStateTag instanceof CompoundTag)) {
                            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Invalid block state tag: Palette=" + bedrockPalette + " Tag=" + bedrockBlockStateTag);
                            return blockStateRewriter.bedrockId(BedrockBlockState.INFO_UPDATE);
                        }
                        final int bedrockBlockState = blockStateRewriter.bedrockId((CompoundTag) bedrockBlockStateTag);
                        if (bedrockBlockState != -1) {
                            return bedrockBlockState;
                        } else {
                            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state: " + bedrockBlockStateTag);
                            return blockStateRewriter.bedrockId(BedrockBlockState.INFO_UPDATE);
                        }
                    });
                }
            }
        }
    }

    private void replaceLegacyBlocks(final BedrockChunkSection bedrockSection) {
        final BlockStateRewriter blockStateRewriter = this.user().get(BlockStateRewriter.class);

        final List<DataPalette> palettes = bedrockSection.palettes(PaletteType.BLOCKS);
        for (DataPalette palette : palettes) {
            if (palette instanceof BedrockBlockArray) {
                final BedrockDataPalette newPalette = new BedrockDataPalette();
                this.transferPaletteData(palette, newPalette);
                newPalette.replaceIds(legacyBlockState -> {
                    final int bedrockBlockState = blockStateRewriter.bedrockId(legacyBlockState);
                    if (bedrockBlockState != -1) {
                        return bedrockBlockState;
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing legacy block state: " + legacyBlockState);
                        return this.bedrockAirId();
                    }
                });
                palettes.set(palettes.indexOf(palette), newPalette);
            }
        }
    }

    /**
     * Transfers the palette data between two different palette types.
     *
     * @param source The source palette
     * @param target The target palette
     */
    private void transferPaletteData(final DataPalette source, final DataPalette target) {
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    target.setIdAt(x, y, z, source.idAt(x, y, z));
                }
            }
        }
    }

    static final class LightUpdateTask implements AutoCloseable {

        private final Semaphore slots;
        private final AtomicBoolean completed = new AtomicBoolean();

        private LightUpdateTask(final Semaphore slots) {
            this.slots = slots;
        }

        static LightUpdateTask reserve(final Semaphore slots) {
            return slots.tryAcquire() ? new LightUpdateTask(slots) : null;
        }

        void execute(final Executor worker, final Executor completion, final Supplier<ChunkLight> calculation,
                     final BiConsumer<ChunkLight, Throwable> update) {
            try {
                worker.execute(() -> {
                    ChunkLight light = null;
                    Throwable failure = null;
                    try {
                        light = calculation.get();
                    } catch (final Throwable error) {
                        failure = error;
                    }
                    final ChunkLight result = light;
                    final Throwable error = failure;
                    try {
                        completion.execute(() -> {
                            try {
                                update.accept(result, error);
                            } finally {
                                this.close();
                            }
                        });
                    } catch (final RuntimeException | Error rejected) {
                        this.close();
                        throw rejected;
                    }
                });
            } catch (final RuntimeException | Error rejected) {
                this.close();
                throw rejected;
            }
        }

        @Override
        public void close() {
            if (this.completed.compareAndSet(false, true)) {
                this.slots.release();
            }
        }

    }

    private record LightSnapshot(int[][][] states, BitSet[][] secondaryWater) {
    }

    private record SubChunkPosition(int chunkX, int subChunkY, int chunkZ) {
    }

    private record LightPacketData(BitSet skyLightMask, BitSet blockLightMask, BitSet emptySkyLightMask, BitSet emptyBlockLightMask, List<byte[]> skyLightArrays, List<byte[]> blockLightArrays) {
    }

    private static final class BiomeAggregator {

        private int[] biome;
        private int[] count;
        private int size;

        private BiomeAggregator(final int capacity) {
            this.biome = new int[capacity];
            this.count = new int[capacity];
        }

        private void record(final int biome) {
            for (int i = 0; i < this.size; i++) {
                if (this.biome[i] == biome) {
                    this.count[i]++;
                    return;
                }
            }
            this.init(biome);
        }

        private int getMaxBiome() {
            int maxBiome = Integer.MIN_VALUE;
            int maxCount = Integer.MIN_VALUE;
            for (int i = 0; i < this.size; i++) {
                if (this.count[i] > maxCount) {
                    maxCount = this.count[i];
                    maxBiome = this.biome[i];
                }
            }
            return maxBiome;
        }

        private void init(final int biome) {
            if (this.size == this.biome.length) {
                final int[] newBiome = new int[this.size == 0 ? 2 : this.size * 2];
                final int[] newCount = new int[this.size == 0 ? 2 : this.size * 2];
                System.arraycopy(this.biome, 0, newBiome, 0, this.size);
                System.arraycopy(this.count, 0, newCount, 0, this.size);
                this.biome = newBiome;
                this.count = newCount;
            }
            this.biome[this.size] = biome;
            this.count[this.size] = 1;
            this.size++;
        }

    }

    public record Statistics(int queuedRequests, int pendingRequests, int loadedChunks) {
    }

}
