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
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import net.raphimc.viabedrock.api.model.NativeActorBoundsMessage;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.resourcepack.definition.SoundDefinitions;
import net.raphimc.viabedrock.api.model.MovementEffect;
import net.raphimc.viabedrock.api.model.ActorSpatialCommand;
import net.raphimc.viabedrock.api.model.RemotePlayerMovement;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.NativeActorHitboxes;
import net.raphimc.viabedrock.api.model.NativeBlockGeometry;
import net.raphimc.viabedrock.api.util.EnumUtil;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.packet.HudPackets;
import net.raphimc.viabedrock.protocol.storage.NativeHudBossBars;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.DataItemType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.MovementEffectType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.BossEventOperationType;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.rewriter.EntityMetadataRewriter;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;

import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import static net.raphimc.viabedrock.protocol.storage.EntityTracker.removeEntityReferences;

public class Entity {

    private static final java.util.Set<ActorDataIds> NATIVE_NUMERIC_DATA = java.util.EnumSet.of(ActorDataIds.AERIAL_ATTACK,
            ActorDataIds.OWNER, ActorDataIds.SITTING_AMOUNT, ActorDataIds.SITTING_AMOUNT_PREVIOUS,
            ActorDataIds.LAYING_AMOUNT, ActorDataIds.LAYING_AMOUNT_PREVIOUS, ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION,
            ActorDataIds.SEAT_LOCK_PASSENGER_ROTATION_DEGREES, ActorDataIds.SEAT_ROTATION_OFFSET_DEGREES,
            ActorDataIds.SEAT_THIRD_PERSON_CAMERA_RADIUS, ActorDataIds.ROW_TIME_LEFT, ActorDataIds.ROW_TIME_RIGHT);

    /**
     * Actors whose constructors add UsesDefaultStepSoundComponent (REA: chicken 0x149a7f860, parrot 0x149a89c80, iron golem
     * 0x149a86a40, llamas 0x149a874a0, pig 0x149a8add0, silverfish 0x1484250e0, spiders 0x148428a90, copper golem 0x149a7fd60).
     */
    private static final Set<String> DEFAULT_STEP_SOUND_ACTORS = Set.of("minecraft:chicken", "minecraft:parrot", "minecraft:iron_golem",
            "minecraft:llama", "minecraft:trader_llama", "minecraft:pig", "minecraft:silverfish", "minecraft:spider", "minecraft:cave_spider",
            "minecraft:copper_golem");
    /** Native horse types of the actors that the horse constructor (REA: 0x149a835a0) gives GallopSoundCounterComponent. */
    private static final Map<String, Integer> GALLOP_HORSE_TYPES = Map.of("minecraft:horse", 0, "minecraft:donkey", 1, "minecraft:mule", 2,
            "minecraft:skeleton_horse", 3, "minecraft:zombie_horse", 4);
    /** Actors with CamelFlagComponent (REA: constructor 0x149a7e180). */
    private static final Set<String> CAMEL_STEP_ACTORS = Set.of("minecraft:camel", "minecraft:camel_husk");
    /** The strider factory (REA: 0x142bfe450) adds MakesLavaStepSoundComponent. */
    private static final String LAVA_STEP_ACTOR = "minecraft:strider";
    private static final Set<String> AMETHYST_CHIME_BLOCKS = Set.of("minecraft:amethyst_block", "minecraft:budding_amethyst");

    private static final BigInteger UNSIGNED_LONG_MASK = BigInteger.ONE.shiftLeft(Long.SIZE).subtract(BigInteger.ONE);

    protected final UserConnection user;
    protected final long uniqueId;
    protected final long runtimeId;
    private final Map<MovementEffectType, MovementEffect> movementEffects = new EnumMap<>(MovementEffectType.class);
    protected final String type;
    protected final int javaId;
    protected final UUID javaUuid;
    protected final EntityTypes26_3 javaType;

    /**
     * x, y, z
     */
    protected Position3f position;
    private Position3f lastReceivedPosition;
    private Position3f lastReceivedRotation;
    private short lastReceivedMovementFlags = 0xFF;
    private long lastReceivedInterpolationTicks;
    private Position3f admittedPosition;
    private ActorSpatialCommand.Action spatialAction = ActorSpatialCommand.Action.MOVE;
    private short admittedMovementFlags = 0xFF;
    private long admittedInterpolationTicks;
    private long spatialRevision;
    private ActorSpatialCommand publishedSpatialCommand;
    /**
     * pitch, yaw, headYaw
     */
    protected Position3f rotation = Position3f.ZERO;
    protected boolean onGround;
    protected final Map<ActorDataIds, EntityData> entityData = new EnumMap<>(ActorDataIds.class);
    private final UUID nativeLifetime = UUID.randomUUID();
    private NativeActorMessage.Snapshot publishedNativeState;
    private NativeActorBoundsMessage publishedNativeBounds;
    private String publishedNativeChannel;
    private final Map<String, Object> entityProperties = new HashMap<>();
    protected String name;
    protected int age;
    private final ClientActorSounds clientSounds = new ClientActorSounds();
    private final ActorStepSounds stepSounds = new ActorStepSounds();
    protected boolean hasBossBar;
    protected boolean hasNectar;

    // Mounting
    protected List<Long> passengers = new ArrayList<>();
    protected long mountRuntimeId = -1;
    private boolean offhandShield;
    private Boolean javaSaddled;

    public Entity(final UserConnection user, final long uniqueId, final long runtimeId, final String type, final int javaId, final UUID javaUuid, final EntityTypes26_3 javaType) {
        this.user = user;
        this.uniqueId = uniqueId;
        this.runtimeId = runtimeId;
        this.type = type;
        this.javaId = javaId;
        this.javaUuid = javaUuid;
        this.javaType = javaType;
    }

    /** The retained native actor scale; metadata index 38 defaults to one. */
    public final float scale() {
        final EntityData scaleData = this.entityData.get(ActorDataIds.RESERVED_038);
        return scaleData == null ? 1F : ((Number) scaleData.value()).floatValue();
    }

    /** Native collision-box metadata stores base dimensions; the AABB applies actor scale. */
    public final BoundingBoxDimensions boundingBoxDimensions() {
        return new BoundingBoxDimensions(this.boundingBoxDimension(ActorDataIds.RESERVED_053), this.boundingBoxDimension(ActorDataIds.RESERVED_054));
    }

    public final List<NativeActorHitboxes.Box> pickingHitboxes() {
        return NativeActorHitboxes.read(this.entityData.get(ActorDataIds.HITBOX));
    }

    private Optional<Float> boundingBoxDimension(final ActorDataIds id) {
        final EntityData data = this.entityData.get(id);
        if (data == null || !(data.value() instanceof Number number)) {
            return Optional.empty();
        }
        try {
            return Optional.of(NativeActorBoundsMessage.scaledDimension(number.floatValue(), this.scale()));
        } catch (final IllegalArgumentException unavailableDimensions) {
            return Optional.empty();
        }
    }

    public final Map<String, Object> entityProperties() {
        return Map.copyOf(this.entityProperties);
    }

    public final void retainEntityProperties(final Map<String, Object> properties) {
        boolean changed = false;
        for (Map.Entry<String, Object> entry : properties.entrySet()) {
            changed |= !Objects.equals(this.entityProperties.put(entry.getKey(), entry.getValue()), entry.getValue());
        }
        if (changed) {
            this.onEntityDataChanged();
        }
    }

    public void tick() {
        this.age++;
        this.tickClientSounds();
    }

    /** Plays the ambient and heartbeat sounds that the native client times itself from synchronized actor data. */
    private void tickClientSounds() {
        // Decoding the flag set allocates, so the ambient and step requests share one decode per tick.
        final Set<ActorFlags> flags = this.entityFlags();
        final boolean immobile = flags.contains(ActorFlags.NOAI) || this instanceof LivingEntity living && living.isDead();
        final ClientActorSounds.Sounds sounds = this.clientSounds.tick(this.entityData, this.age, this.age == 1, immobile, ThreadLocalRandom.current()::nextInt);
        if (sounds.ambient() != null) {
            this.playSound(sounds.ambient());
        }
        if (sounds.heartbeat() != null) {
            this.playSound(sounds.heartbeat());
        }
        this.tickStepSounds(flags);
    }

    /**
     * Plays the movement sounds that the native client requests for every ticked actor (see {@link ActorStepSounds}).
     */
    private void tickStepSounds(final Set<ActorFlags> flags) {
        final ChunkTracker chunkTracker = this.user.get(ChunkTracker.class);
        final BlockStateRewriter blockStateRewriter = this.user.get(BlockStateRewriter.class);
        if (chunkTracker == null || blockStateRewriter == null || this.position == null) {
            return;
        }
        final Position3f feet = this.javaPosition();
        final BlockPosition feetBlock = new BlockPosition(MathUtil.floor(feet.x()), MathUtil.floor(feet.y()), MathUtil.floor(feet.z()));
        final boolean inWater = CustomBlockTags.WATER.equals(blockStateRewriter.tag(chunkTracker.getBlockState(0, feetBlock)))
                || CustomBlockTags.WATER.equals(blockStateRewriter.tag(chunkTracker.getBlockState(1, feetBlock)));
        final EntityData offsetData = this.entityData.get(ActorDataIds.MOVEMENT_SOUND_DISTANCE_OFFSET);
        final float offset = offsetData != null && offsetData.value() instanceof Number number ? number.floatValue() : ActorStepSounds.DEFAULT_DISTANCE_OFFSET;
        final ActorStepSounds.BlockLookup identifiers = position -> {
            final BlockState state = blockStateRewriter.blockState(chunkTracker.getBlockState(position));
            return state != null ? state.namespacedIdentifier() : null;
        };
        final BlockPosition climbed = ActorStepSounds.climbs(flags.contains(ActorFlags.CANCLIMB), this.position, feet.y(), identifiers);
        final boolean flying = this instanceof PlayerEntity player && player.abilities() != null && player.abilities().getBooleanValue(AbilitiesIndex.Flying);
        final ActorStepSounds.Movement movement = this.stepSounds.tick(this.position, climbed != null, flags.contains(ActorFlags.IN_SCAFFOLDING),
                inWater, this.onGround, flying, offset);
        if (movement == null) {
            return;
        }
        switch (movement.mode()) {
            // MovementSoundRequestSystem plays the climbed block's step without the baby variant.
            case LADDER -> this.playMovementSound("step", chunkTracker.getBlockState(climbed), flags);
            case SCAFFOLDING -> this.playMovementSound("block.scaffolding.climb", -1, flags);
            case SWIM -> this.playMovementSound("swim", movement.data(), flags);
            case FLY -> {
                // In the air, an actor with MakesLavaStepSoundComponent requests a step instead when it stands on lava.
                final BlockPosition standing = LAVA_STEP_ACTOR.equals(Key.namespaced(this.type)) ? this.standingBlock(feet, chunkTracker, blockStateRewriter) : null;
                if (standing != null && ActorStepSounds.LAVA_BLOCKS.contains(identifiers.identifier(standing))) {
                    this.playStepSound(standing, chunkTracker.getBlockState(standing), chunkTracker, identifiers, flags);
                } else {
                    this.playMovementSound("fly", -1, flags);
                }
            }
            case STEP -> {
                final BlockPosition standing = this.standingBlock(feet, chunkTracker, blockStateRewriter);
                final int block = chunkTracker.getBlockState(standing);
                // MovementSoundRequestSystem (REA: 0x14337b780) requests a step only on a block other than air.
                if (block != chunkTracker.bedrockAirId()) {
                    this.playStepSound(standing, block, chunkTracker, identifiers, flags);
                }
            }
        }
    }

    /** The block that CurrentlyStandingOnBlockSystem finds under the actor's collision box (see {@link ActorStepSounds#standingBlock}). */
    private BlockPosition standingBlock(final Position3f feet, final ChunkTracker chunkTracker, final BlockStateRewriter blockStateRewriter) {
        final float halfWidth = this.boundingBoxDimensions().width().orElse(0F) / 2F;
        return ActorStepSounds.standingBlock(this.position, feet.x() - halfWidth, feet.y(), feet.z() - halfWidth, feet.x() + halfWidth,
                feet.z() + halfWidth, (x, y, z) -> {
                    final int bedrockState = chunkTracker.getBlockState(new BlockPosition(x, y, z));
                    final NativeBlockGeometry geometry = blockStateRewriter.blockGeometry(bedrockState);
                    if (geometry != null) {
                        final var boxes = geometry.collisionBoxes();
                        if (boxes.isEmpty()) {
                            return null;
                        }
                        final var offset = geometry.randomOffset().at(x, y, z);
                        final int offsetX = (int) Math.floor(offset.x());
                        final int offsetY = (int) Math.floor(offset.y());
                        final int offsetZ = (int) Math.floor(offset.z());
                        final float[] result = new float[boxes.size() * 6];
                        for (int i = 0; i < boxes.size(); i++) {
                            final var box = boxes.get(i);
                            final int base = i * 6;
                            result[base] = (float) (box.minX() + x + offsetX);
                            result[base + 1] = (float) (box.minY() + y + offsetY);
                            result[base + 2] = (float) (box.minZ() + z + offsetZ);
                            result[base + 3] = (float) (box.maxX() + x + offsetX);
                            result[base + 4] = (float) (box.maxY() + y + offsetY);
                            result[base + 5] = (float) (box.maxZ() + z + offsetZ);
                        }
                        return result;
                    }
                    return BedrockProtocol.MAPPINGS.getJavaCollisionBoxes(blockStateRewriter.javaId(bedrockState));
                });
    }

    /**
     * The step systems that serve a step request (REA: 0x14337b780). PlayActorStepSoundSystem (REA: exclude list
     * 0x14f18e6d8) leaves out actors that one of the other systems serves.
     */
    private void playStepSound(final BlockPosition standing, final int block, final ChunkTracker chunkTracker, final ActorStepSounds.BlockLookup identifiers,
                               final Set<ActorFlags> flags) {
        final String type = Key.namespaced(this.type);
        final String identifier = identifiers.identifier(standing);
        final BlockPosition above = new BlockPosition(standing.x(), standing.y() + 1, standing.z());
        final String aboveIdentifier = identifiers.identifier(above);
        if (DEFAULT_STEP_SOUND_ACTORS.contains(type)) {
            // PlayDefaultStepSoundSystem (REA: 0x143388260) plays the actor's own step without block data.
            this.playMovementSound("step", -1, flags);
            return;
        }
        final Integer horseType = GALLOP_HORSE_TYPES.get(type);
        if (horseType != null) {
            // PlayGallopSoundSystem (REA: 0x143389530) checks the block above for liquid and snow layers.
            if (ActorStepSounds.LIQUID_MATERIAL_BLOCKS.contains(aboveIdentifier)) {
                return;
            }
            final int data = "minecraft:snow_layer".equals(aboveIdentifier) ? chunkTracker.getBlockState(above) : block;
            for (String soundEvent : this.stepSounds.gallop(!this.passengers.isEmpty(), horseType, ThreadLocalRandom.current()::nextInt)) {
                this.playMovementSound(soundEvent, "breathe".equals(soundEvent) ? -1 : data, flags);
            }
            return;
        }
        if (CAMEL_STEP_ACTORS.contains(type)) {
            this.playMovementSound(ActorStepSounds.CAMEL_SAND_BLOCKS.contains(identifier) ? "step_sand" : "step", block, flags);
            return;
        }
        if (LAVA_STEP_ACTOR.equals(type)) {
            // PlayLavaStepSoundSystem (REA: 0x1433912a0).
            this.playMovementSound(ActorStepSounds.LAVA_BLOCKS.contains(identifier) ? "step_lava" : "step", block, flags);
            return;
        }
        // PlayActorStepSoundSystem (REA: 0x14337d170) plays nothing on a liquid.
        if (ActorStepSounds.LIQUID_MATERIAL_BLOCKS.contains(identifier)) {
            return;
        }
        if (AMETHYST_CHIME_BLOCKS.contains(identifier)) {
            final ActorStepSounds.Chime chime = this.stepSounds.chime(this.age, flags.contains(ActorFlags.SILENT), ThreadLocalRandom.current()::nextFloat);
            if (chime != null) {
                this.playJavaLevelSound("chime.amethyst_block", chime.volume(), chime.pitch());
            }
        }
        if (ActorStepSounds.STEP_ON_ABOVE_BLOCKS.contains(aboveIdentifier)) {
            this.playMovementSound("step", chunkTracker.getBlockState(above), flags);
            return;
        }
        this.playMovementSound(flags.contains(ActorFlags.BABY) ? "step.baby" : "step", block, flags);
    }

    /** Native sound requests (REA: 0x142cdc360) are dropped for silent actors and carry the baby flag. */
    private void playMovementSound(final String soundEvent, final int data, final Set<ActorFlags> flags) {
        if (flags.contains(ActorFlags.SILENT)) {
            return;
        }
        final PacketWrapper levelSoundEvent = PacketWrapper.create(ClientboundBedrockPackets.LEVEL_SOUND_EVENT, this.user);
        levelSoundEvent.write(BedrockTypes.STRING, soundEvent); // event
        levelSoundEvent.write(BedrockTypes.POSITION_3F, this.position); // position
        levelSoundEvent.write(BedrockTypes.VAR_INT, data); // data
        levelSoundEvent.write(BedrockTypes.STRING, this.type); // entity identifier
        levelSoundEvent.write(Types.BOOLEAN, flags.contains(ActorFlags.BABY)); // is baby mob
        levelSoundEvent.write(Types.BOOLEAN, false); // is global sound
        levelSoundEvent.write(BedrockTypes.LONG_LE, this.uniqueId); // entity unique id
        levelSoundEvent.write(BedrockTypes.OPTIONAL_POSITION_3F, null); // fire at position
        levelSoundEvent.send(BedrockProtocol.class, false);
    }

    /** Plays a level sound with the volume and pitch that the native request carries instead of the definition's range. */
    private void playJavaLevelSound(final String soundEvent, final float volume, final float pitch) {
        final Map<String, SoundDefinitions.ConfiguredSound> sounds = BedrockProtocol.MAPPINGS.getBedrockLevelSoundEvents().get(soundEvent);
        final SoundDefinitions.ConfiguredSound sound = sounds != null ? sounds.get("") : null;
        final BedrockMappingData.JavaSound javaSound = sound != null ? BedrockProtocol.MAPPINGS.getJavaSoundForLevelSoundEvent(soundEvent, sound.sound()) : null;
        if (javaSound == null) {
            return;
        }
        final PacketWrapper soundPacket = PacketWrapper.create(ClientboundPackets26_3.SOUND, this.user);
        soundPacket.write(Types.SOUND_EVENT, Holder.of(javaSound.id())); // sound id
        soundPacket.write(Types.VAR_INT, javaSound.category().ordinal()); // category
        soundPacket.write(Types.INT, (int) (this.position.x() * 8F)); // x
        soundPacket.write(Types.INT, (int) (this.position.y() * 8F)); // y
        soundPacket.write(Types.INT, (int) (this.position.z() * 8F)); // z
        soundPacket.write(Types.FLOAT, volume); // volume
        soundPacket.write(Types.FLOAT, pitch); // pitch
        soundPacket.write(Types.LONG, ThreadLocalRandom.current().nextLong()); // seed
        soundPacket.send(BedrockProtocol.class);
    }

    public void remove() {
        if (this.publishedNativeState != null && this.nativeStateAvailable()) {
            this.sendNativeActorMessage(new NativeActorMessage.Remove(this.javaUuid(), this.nativeLifetime, this instanceof ClientPlayerEntity));
            this.publishedNativeState = null;
            this.publishedNativeBounds = null;
            this.publishedSpatialCommand = null;
        }
        if (this.hasBossBar) {
            this.hasBossBar = false;
            final PacketWrapper bossEvent = PacketWrapper.create(ClientboundPackets26_3.BOSS_EVENT, this.user);
            bossEvent.write(Types.UUID, this.javaUuid()); // uuid
            bossEvent.write(Types.VAR_INT, BossEventOperationType.REMOVE.ordinal()); // operation
            bossEvent.send(BedrockProtocol.class);
        }
        final NativeHudBossBars bossBars = this.user.get(NativeHudBossBars.class);
        if (bossBars != null && bossBars.remove(this.uniqueId) != null) {
            HudPackets.presentBossBars(this.user);
        }
        removeEntityReferences(this.user, this);
    }

    public final void updateEntityData(final EntityData[] entityData) {
        final List<EntityData> javaEntityData = new ArrayList<>();
        this.updateEntityData(entityData, javaEntityData);
        final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, this.user);
        setEntityData.write(Types.VAR_INT, this.javaId); // entity id
        setEntityData.write(VersionedTypes.V26_3.entityDataList, javaEntityData); // entity data
        setEntityData.send(BedrockProtocol.class);
    }

    public final void updateEntityData(final EntityData[] entityData, final EntityProperties properties) {
        final List<EntityData> javaEntityData = new ArrayList<>();
        this.updateEntityData(entityData, javaEntityData);
        this.translateEntityProperties(properties, javaEntityData);
        if (!javaEntityData.isEmpty()) {
            final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, this.user);
            setEntityData.write(Types.VAR_INT, this.javaId); // entity id
            setEntityData.write(VersionedTypes.V26_3.entityDataList, javaEntityData); // entity data
            setEntityData.send(BedrockProtocol.class);
        }
    }

    public final void updateEntityData(final EntityData[] entityData, final List<EntityData> javaEntityData) {
        for (EntityData data : entityData) {
            final ActorDataIds dataId = ActorDataIds.getByValue(data.id());
            if (dataId == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown ActorDataIDs: " + data.id());
                continue;
            }
            final DataItemType expectedType = BedrockProtocol.MAPPINGS.getBedrockEntityDataTypes().get(dataId);
            if (expectedType != null && expectedType != ((EntityDataTypesBedrock) data.dataType()).dataItemType()) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Discarding entity data " + dataId + " for entity type " + this.type + " due to unexpected data type: " + data.dataType());
                continue;
            }
            this.entityData.put(dataId, data);
            if (!this.translateEntityData(dataId, data, javaEntityData)) {
                // TODO: Log warning when entity data translation is fully implemented
                // ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received unknown entity data: " + dataId + " for entity type: " + this.type);
            }
        }
        this.finishEntityDataUpdate(javaEntityData);
        this.onEntityDataChanged();
    }

    public final void translateEntityProperties(final EntityProperties properties, final List<EntityData> javaEntityData) {
        EntityMetadataRewriter.rewriteProperties(this.user, this, properties, javaEntityData);
    }

    public void playSound(final String soundEvent) {
        final Set<ActorFlags> flags = this.entityFlags();
        if (flags.contains(ActorFlags.SILENT)) {
            return;
        }
        final PacketWrapper levelSoundEvent = PacketWrapper.create(ClientboundBedrockPackets.LEVEL_SOUND_EVENT, this.user);
        levelSoundEvent.write(BedrockTypes.STRING, soundEvent); // event
        levelSoundEvent.write(BedrockTypes.POSITION_3F, this.position); // position
        levelSoundEvent.write(BedrockTypes.VAR_INT, -1); // no block sound data
        levelSoundEvent.write(BedrockTypes.STRING, this.type); // entity identifier
        levelSoundEvent.write(Types.BOOLEAN, flags.contains(ActorFlags.BABY)); // is baby mob
        levelSoundEvent.write(Types.BOOLEAN, false); // is global sound
        levelSoundEvent.write(BedrockTypes.LONG_LE, this.uniqueId); // entity unique id
        levelSoundEvent.write(BedrockTypes.OPTIONAL_POSITION_3F, null); // fire at position
        levelSoundEvent.send(BedrockProtocol.class, false);
    }

    /** The native passenger anchor, in vehicle-local coordinates and native actor-origin units. */
    public final Optional<Position3f> riderSeatPosition() {
        final EntityData data = this.entityData.get(ActorDataIds.RESERVED_056);
        if (data == null || !(data.value() instanceof Position3f seatPosition)
                || !Float.isFinite(seatPosition.x()) || !Float.isFinite(seatPosition.y()) || !Float.isFinite(seatPosition.z())) {
            return Optional.empty();
        }
        return Optional.of(seatPosition);
    }

    public float eyeOffset() {
        return 0F;
    }

    public long uniqueId() {
        return this.uniqueId;
    }

    public void setMovementEffect(final MovementEffect effect) {
        final MovementEffectType type = MovementEffectType.getByValue(effect.type());
        if (type != null) {
            // Native commands can force a transition from an older tick. Retain packet arrival order;
            // the client's prediction timeline decides admission against locally predicted state.
            this.movementEffects.put(type, effect);
        }
    }

    public void sendMovementEffectSnapshot() {
        if (!this.user.get(ChannelStorage.class).hasChannel(MovementEffect.CHANNEL)) {
            return;
        }
        for (final MovementEffect effect : this.movementEffects.values()) {
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
            packet.write(Types.STRING, MovementEffect.CHANNEL);
            packet.write(MovementEffect.TYPE, effect);
            packet.send(BedrockProtocol.class);
        }
    }

    public MovementEffect movementEffect(final MovementEffectType type) {
        return this.movementEffects.get(type);
    }

    public long runtimeId() {
        return this.runtimeId;
    }

    public String type() {
        return this.type;
    }

    public int javaId() {
        return this.javaId;
    }

    public UUID nativeLifetime() {
        return this.nativeLifetime;
    }

    public UUID javaUuid() {
        return this.javaUuid;
    }

    public EntityTypes26_3 javaType() {
        return this.javaType;
    }

    public boolean hasNectar() {
        return this.hasNectar;
    }

    public void setHasNectar(final boolean hasNectar) {
        this.hasNectar = hasNectar;
    }

    public Position3f position() {
        return this.position;
    }

    /** Packet state is independent of later prediction and live actor updates. */
    public Position3f lastReceivedPosition() {
        return this.lastReceivedPosition;
    }

    public Position3f lastReceivedRotation() {
        return this.lastReceivedRotation == null ? Position3f.ZERO : this.lastReceivedRotation;
    }

    public short lastReceivedMovementFlags() {
        return this.lastReceivedMovementFlags;
    }

    /** The native packet carries an unsigned 64-bit duration; preserve its complete bit pattern. */
    public long lastReceivedInterpolationTicks() {
        return this.lastReceivedInterpolationTicks;
    }

    public void retainSpatialUpdate(final Position3f position, final Position3f rotation, final short flags, final long interpolationTicks) {
        this.lastReceivedPosition = position;
        this.lastReceivedRotation = rotation;
        this.lastReceivedMovementFlags = flags;
        this.lastReceivedInterpolationTicks = interpolationTicks;
    }

    /** Retain admitted network movement independently of ignored updates and live simulation. */
    public void admitSpatialUpdate(final Position3f position, final short flags, final long interpolationTicks) {
        this.spatialAction = ActorSpatialCommand.Action.MOVE;
        this.admittedPosition = position;
        this.admittedMovementFlags = flags;
        this.admittedInterpolationTicks = interpolationTicks;
        this.spatialRevision = Math.incrementExact(this.spatialRevision);
        this.sendNativeSpatialCommand(false);
    }

    /** Retire interpolation independently of the absolute/delta receive cache and admitted history. */
    public final void clearSpatialInterpolation() {
        this.spatialAction = ActorSpatialCommand.Action.CLEAR_INTERPOLATION;
        this.spatialRevision = Math.incrementExact(this.spatialRevision);
        this.sendNativeSpatialCommand(false);
    }

    public Position3f javaPosition() {
        return this.position.subtract(0F, this.eyeOffset(), 0F);
    }

    public void setJavaPosition(final Position3f position) {
        this.setPosition(position.add(0F, this.eyeOffset(), 0F));
    }

    /** Local vehicle movement must not invalidate authority-owned mount epochs. */
    public void setPredictedJavaPosition(final Position3f position) {
        this.updatePosition(position.add(0F, this.eyeOffset(), 0F));
    }

    public void setPosition(final Position3f position) {
        if (this.lastReceivedPosition == null) {
            this.lastReceivedPosition = position;
            this.admittedPosition = position;
        }
        this.updatePosition(position);
        final VehiclePredictionStorage vehicles = this.user != null ? this.user.get(VehiclePredictionStorage.class) : null;
        if (vehicles != null) {
            vehicles.invalidate(this);
        }
    }

    private void updatePosition(final Position3f position) {
        this.position = position;
        this.refreshPickingHitboxes();
    }

    public Position3f rotation() {
        return this.rotation;
    }

    public Position3f javaRotation() {
        return this.rotation;
    }

    public void setJavaRotation(final Position3f rotation) {
        this.setRotation(rotation);
    }

    public void setRotation(final Position3f rotation) {
        if (this.lastReceivedRotation == null) {
            this.lastReceivedRotation = new Position3f(receivedAngle(rotation.x()), receivedAngle(rotation.y()), receivedAngle(rotation.z()));
        }
        this.rotation = rotation;
    }

    private static float receivedAngle(final float angle) {
        float wrapped = (angle + 180F) % 360F;
        if (wrapped < 0F) {
            wrapped += 360F;
        }
        // The native spawn cache packs normalized angles with division before multiplication.
        return MathUtil.byte2Float((byte) ((wrapped - 180F) / 360F * 256F));
    }

    public boolean isOnGround() {
        return this.onGround;
    }

    public void setOnGround(final boolean onGround) {
        this.onGround = onGround;
    }

    public Map<ActorDataIds, EntityData> entityData() {
        return this.entityData;
    }

    public Set<ActorFlags> entityFlags() {
        BigInteger combinedFlags = BigInteger.ZERO;
        if (this.entityData.containsKey(ActorDataIds.RESERVED_0)) {
            combinedFlags = combinedFlags.or(BigInteger.valueOf(this.entityData.get(ActorDataIds.RESERVED_0).<Long>value()).and(UNSIGNED_LONG_MASK));
        }
        if (this.entityData.containsKey(ActorDataIds.RESERVED_092)) {
            combinedFlags = combinedFlags.or(BigInteger.valueOf(this.entityData.get(ActorDataIds.RESERVED_092).<Long>value()).and(UNSIGNED_LONG_MASK).shiftLeft(Long.SIZE));
        }
        if (this.entityData.containsKey(ActorDataIds.RESERVED_139)) {
            combinedFlags = combinedFlags.or(BigInteger.valueOf(this.entityData.get(ActorDataIds.RESERVED_139).<Long>value()).and(UNSIGNED_LONG_MASK).shiftLeft(Long.SIZE * 2));
        }
        return EnumUtil.getEnumSetFromBitmask(ActorFlags.class, combinedFlags, ActorFlags::getValue);
    }

    public String name() {
        return this.name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public int age() {
        return this.age;
    }

    public boolean hasBossBar() {
        return this.hasBossBar;
    }

    public void setHasBossBar(final boolean hasBossBar) {
        this.hasBossBar = hasBossBar;
    }

    public void addPassenger(final long passengerRuntimeId) {
        if (!this.passengers.contains(passengerRuntimeId)) {
            this.passengers.add(passengerRuntimeId);
            this.refreshVehiclePrediction();
        }
    }

    public void addPrimaryPassenger(final long passengerUniqueId) {
        this.passengers.remove(passengerUniqueId);
        this.passengers.add(0, passengerUniqueId);
        this.refreshVehiclePrediction();
    }

    public void removePassenger(final long passengerRuntimeId) {
        this.passengers.remove(passengerRuntimeId);
        this.refreshVehiclePrediction();
    }

    public List<Long> passengers() {
        return Collections.unmodifiableList(this.passengers);
    }

    public void setMountEntityRuntimeId(final long runtimeId) {
        this.mountRuntimeId = runtimeId;
        this.refreshVehiclePrediction();
    }

    protected final void refreshVehiclePrediction() {
        final VehiclePredictionStorage vehicles = this.user != null ? this.user.get(VehiclePredictionStorage.class) : null;
        if (vehicles != null) {
            vehicles.refresh();
        }
        this.sendNativeSpatialCommand(false);
    }

    public long mountEntityRuntimeId() {
        return this.mountRuntimeId;
    }

    public void setOffhandShield(final boolean offhandShield) {
        this.offhandShield = offhandShield;
    }

    /** The saddle last sent to Java, or null before the first saddle state. */
    public Boolean javaSaddled() {
        return this.javaSaddled;
    }

    public void setJavaSaddled(final Boolean javaSaddled) {
        this.javaSaddled = javaSaddled;
    }

    public boolean isOffhandShield() {
        return this.offhandShield;
    }

    public final int getJavaEntityDataIndex(final String fieldName) {
        final int index = BedrockProtocol.MAPPINGS.getJavaEntityDataFields().get(this.javaType).indexOf(fieldName);
        if (index == -1) {
            throw new IllegalStateException("Unknown java entity data field: " + fieldName + " for entity type: " + this.javaType);
        }
        return index;
    }

    protected boolean translateEntityData(final ActorDataIds id, final EntityData entityData, final List<EntityData> javaEntityData) {
        return EntityMetadataRewriter.rewrite(this.user, this, id, entityData, javaEntityData);
    }

    /** Append metadata that depends on the final state of a sparse native update. */
    protected void finishEntityDataUpdate(final List<EntityData> javaEntityData) {
    }

    protected void onEntityDataChanged() {
        this.refreshVehiclePrediction();
        this.sendNativeActorSnapshot();
        this.refreshPickingHitboxes();
    }

    private void refreshPickingHitboxes() {
        if (this.user != null && this.user.get(EntityTracker.class) != null) {
            this.user.get(EntityTracker.class).refreshPickingHitboxes(this);
        }
    }

    public final NativeActorMessage.Snapshot nativeActorSnapshot() {
        final var name = this.entityData.get(ActorDataIds.NAME);
        final String nativeName = name != null && name.dataType() == EntityDataTypesBedrock.STRING
                && name.value() instanceof String text ? text : "";
        final var spell = this.entityData.get(ActorDataIds.DATA_SPELL_CASTING_COLOR);
        final Integer spellColor = spell != null && spell.dataType() == EntityDataTypesBedrock.INT
                && spell.value() instanceof Integer color ? color : null;
        return new NativeActorMessage.Snapshot(this.javaUuid(), this.nativeLifetime, this instanceof ClientPlayerEntity,
                this.runtimeId(), this.type == null ? "" : this.type, nativeName, this.scale(), this.entityFlags(),
                this.nativeMetadataInt(ActorDataIds.VARIANT), this.nativeMetadataInt(ActorDataIds.MARK_VARIANT), spellColor, this.entityProperties(), this.uniqueId(), this.nativeTargetId(), this.nativeIntegerMetadata(), this.nativeColors(), this.nativeNumericMetadata());
    }

    public final void sendNativeActorSnapshot() {
        this.sendNativeActorSnapshot(false);
    }

    /** Capability replay must publish even when the retained actor inputs did not change. */
    public final void sendNativeActorSnapshot(final boolean force) {
        if (!this.nativeStateAvailable() || this.user.get(EntityTracker.class).getEntityByUid(this.uniqueId()) != this) {
            return;
        }
        final var snapshot = this.nativeActorSnapshot();
        if (force || !snapshot.equals(this.publishedNativeState) || !this.nativeActorChannel().equals(this.publishedNativeChannel)) {
            this.sendNativeActorMessage(snapshot);
            this.publishedNativeState = snapshot;
            this.publishedNativeChannel = this.nativeActorChannel();
        }
        if (this.user.get(ChannelStorage.class).hasChannel(NativeActorBoundsMessage.CHANNEL)) {
            final var bounds = this.nativeActorBounds();
            if (force || !bounds.equals(this.publishedNativeBounds)) {
                final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
                payload.write(Types.STRING, NativeActorBoundsMessage.CHANNEL);
                payload.write(NativeActorBoundsMessage.TYPE, bounds);
                payload.send(BedrockProtocol.class);
                this.publishedNativeBounds = bounds;
            }
        }
        this.sendNativeSpatialCommand(force);
    }

    public final void sendNativeSpatialCommand(final boolean force) {
        if (this.publishedNativeState == null || !this.nativeStateAvailable() || this.admittedPosition == null
                || !this.user.get(ChannelStorage.class).hasChannel(ActorSpatialCommand.CHANNEL)
                || this.user.get(EntityTracker.class).getEntityByUid(this.uniqueId()) != this) {
            return;
        }
        final var command = this.nativeSpatialCommand();
        if (force || !command.equals(this.publishedSpatialCommand)) {
            final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
            payload.write(Types.STRING, ActorSpatialCommand.CHANNEL);
            payload.write(ActorSpatialCommand.TYPE, command);
            payload.send(BedrockProtocol.class);
            this.publishedSpatialCommand = command;
        }
    }

    /** Preserve the source mode without changing the legacy Java translation or actor receive cache. */
    public final void sendRemotePlayerMovement(final int mode, final boolean riding, final short flags, final long duration) {
        this.sendRemotePlayerMovement(mode, riding, flags, duration, this.position, this.rotation);
    }

    public final void sendRemotePlayerMovement(final int mode, final boolean riding, final short flags, final long duration, final Position3f sourcePosition, final Position3f sourceRotation) {
        final var channels = this.user == null ? null : this.user.get(ChannelStorage.class);
        if (!(this instanceof PlayerEntity) || this instanceof ClientPlayerEntity || channels == null
                || !channels.hasChannel(RemotePlayerMovement.CHANNEL)
                || !this.nativeStateAvailable() || !RemotePlayerMovement.finite(this.position) || !RemotePlayerMovement.finite(sourcePosition)
                || !RemotePlayerMovement.finite(sourceRotation)
                || this.user.get(EntityTracker.class).getEntityByUid(this.uniqueId()) != this) {
            return;
        }
        this.sendNativeActorSnapshot();
        final boolean position = mode != 3;
        final double y = mode == RemotePlayerMovement.ACTOR ? this.javaPosition().y() : (double) this.position.y() - this.eyeOffset();
        final var target = new RemotePlayerMovement.JavaTarget(position, position ? this.position.x() : 0, position ? y : 0, position ? this.position.z() : 0,
                position ? this.javaRotation().y() : MathUtil.byte2Float(MathUtil.float2Byte(this.rotation.y())),
                position ? this.javaRotation().x() : MathUtil.byte2Float(MathUtil.float2Byte(this.rotation.x())), this.isOnGround());
        final var movement = new RemotePlayerMovement(this.javaId(), this.javaUuid(),
                this.nativeLifetime, mode, riding, sourcePosition, sourceRotation, this.eyeOffset(), flags, duration, this.isOnGround(), target);
        final var payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
        payload.write(Types.STRING, RemotePlayerMovement.CHANNEL);
        payload.write(RemotePlayerMovement.TYPE, movement);
        payload.send(BedrockProtocol.class);
    }

    public final ActorSpatialCommand nativeSpatialCommand() {
        final var tracker = this.user == null ? null : this.user.get(EntityTracker.class);
        // The horse writer sets VehicleInputIntent.mIsClientPredicted only for a saddled, tamed local controller.
        final boolean clientPredicted = tracker != null && this instanceof AbstractHorseEntity && tracker.isLocallyControlledVehicle(this);
        return new ActorSpatialCommand(this.spatialAction, this.javaId(), this.javaUuid(), this.nativeLifetime,
                this instanceof ClientPlayerEntity, this.spatialRevision, this.admittedPosition,
                this.admittedMovementFlags, this.admittedInterpolationTicks, !(this instanceof PlayerEntity),
                this instanceof LivingEntity, clientPredicted, this.eyeOffset());
    }

    public final NativeActorBoundsMessage nativeActorBounds() {
        return new NativeActorBoundsMessage(this.javaUuid(), this.nativeLifetime, this instanceof ClientPlayerEntity,
                this.nativeDimension(ActorDataIds.RESERVED_053), this.nativeDimension(ActorDataIds.RESERVED_054));
    }

    private Float nativeDimension(final ActorDataIds id) {
        final var data = this.entityData.get(id);
        return data != null && data.dataType() == EntityDataTypesBedrock.FLOAT && data.value() instanceof Float value ? value : null;
    }

    private boolean nativeStateAvailable() {
        return this.user != null && this.user.get(EntityTracker.class) != null
                && this.user.get(ChannelStorage.class) != null
                && this.user.getProtocolInfo().getServerState() == State.PLAY
                && this.nativeActorChannel() != null
                && this.user.get(EntityTracker.class).nativeActorsJoined();
    }

    private String nativeActorChannel() {
        final var channels = this.user.get(ChannelStorage.class);
        return NativeActorMessage.preferredChannel(channels::hasChannel);
    }

    /** Molang has_target reads a typed LONG slot, independently of target actor availability. */
    public final long nativeTargetId() {
        final var target = this.entityData.get(ActorDataIds.TARGET);
        return target != null && target.dataType() == EntityDataTypesBedrock.LONG
                && target.value() instanceof Long id ? id : 0L;
    }

    /** Retain raw signed values only when the native metadata entry is actually an INT. */
    protected final java.util.Map<ActorDataIds, Integer> nativeIntegerMetadata() {
        final java.util.Map<ActorDataIds, Integer> values = new java.util.EnumMap<>(ActorDataIds.class);
        this.entityData.forEach((id, data) -> {
            if (data.dataType() == EntityDataTypesBedrock.INT && data.value() instanceof Integer value) {
                values.put(id, value);
            }
        });
        return java.util.Map.copyOf(values);
    }

    /**
     * Byte, short, long and float actor data that native 1.26.60.5 queries read with their own type checks: the wither's
     * AERIAL_ATTACK short (query.is_shield_powered), the OWNER long (query.has_owner) and the panda's sitting and laying floats
     * (query.sit_amount and query.lie_amount). Seats add the rider's rotation lock byte, its limit and offset floats, and
     * the third-person camera radius float. Boats add their ROW_TIME_LEFT and ROW_TIME_RIGHT floats, which the native
     * paddle animation (REA: 0x1458a8330) turns by -20 times. Other slots stay out so their changes do not republish the
     * snapshot.
     */
    protected final java.util.Map<ActorDataIds, Number> nativeNumericMetadata() {
        final java.util.Map<ActorDataIds, Number> values = new java.util.EnumMap<>(ActorDataIds.class);
        this.entityData.forEach((id, data) -> {
            if (!NATIVE_NUMERIC_DATA.contains(id)) {
                return;
            }
            if (data.dataType() == EntityDataTypesBedrock.BYTE && data.value() instanceof Byte
                    || data.dataType() == EntityDataTypesBedrock.SHORT && data.value() instanceof Short
                    || data.dataType() == EntityDataTypesBedrock.LONG && data.value() instanceof Long
                    || data.dataType() == EntityDataTypesBedrock.FLOAT && data.value() instanceof Float) {
                values.put(id, (Number) data.value());
            }
        });
        return java.util.Map.copyOf(values);
    }

    protected final NativeActorMessage.Colors nativeColors() {
        return new NativeActorMessage.Colors(this.nativePaletteIndex(ActorDataIds.COLOR_INDEX),
                this.nativePaletteIndex(ActorDataIds.COLOR_2_INDEX));
    }

    private int nativePaletteIndex(final ActorDataIds id) {
        final var data = this.entityData.get(id);
        return data != null && data.dataType() == EntityDataTypesBedrock.BYTE && data.value() instanceof Byte value
                ? Byte.toUnsignedInt(value) : 0;
    }

    private int nativeMetadataInt(final ActorDataIds id) {
        final var value = this.entityData.get(id);
        return value != null && value.value() instanceof Number number ? number.intValue() : 0;
    }

    private void sendNativeActorMessage(final NativeActorMessage message) {
        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
        final String channel = this.nativeActorChannel();
        payload.write(Types.STRING, channel);
        payload.write(NativeActorMessage.type(channel), message);
        payload.send(BedrockProtocol.class);
    }

    public record BoundingBoxDimensions(Optional<Float> width, Optional<Float> height) {
    }

}
