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
package net.raphimc.viabedrock.protocol.packet;

import com.google.common.collect.Lists;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.PaintingVariant;
import com.viaversion.viaversion.api.minecraft.Particle;
import com.viaversion.viaversion.api.minecraft.Vector3d;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.minecraft.item.data.EnumTypes;
import com.viaversion.viaversion.api.minecraft.item.data.SwingAnimation;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.NativeUiHurtEvent;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.ActorMotionCommand;
import net.raphimc.viabedrock.api.model.RemotePlayerMovement;
import net.raphimc.viabedrock.api.model.MovementCorrectionTiming;
import net.raphimc.viabedrock.api.model.NativeAnimationMessage;
import net.raphimc.viabedrock.api.model.VehiclePredictionContext;
import net.raphimc.viabedrock.api.model.NativeFishingEvent;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.CustomEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.LivingEntity;
import net.raphimc.viabedrock.api.resourcepack.definition.EntityDefinitions;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.RegistryUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ParticleType;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.AnimateAction;
import net.raphimc.viabedrock.protocol.data.enums.java.EntityEvent;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.data.generated.java.RegistryKeys;
import net.raphimc.viabedrock.protocol.model.*;
import net.raphimc.viabedrock.protocol.rewriter.EntityMetadataRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.EntityPropertyTracker;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.IntUnaryOperator;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

public final class EntityPackets {

    private static final int INTERPOLATION_STEP_TICKS = 3;
    private static final float PAINTING_POS_OFFSET = -0.46875F;
    // Vanilla Bedrock squid collision box, used when the server omits the box metadata.
    private static final float SQUID_SIZE = 0.95F;
    private static final int BALLOON_GAS_PARTICLES = 10;
    private static final int DRAGON_BREATH_RINGS = 8;
    private static final int DRAGON_BREATH_RING_PARTICLES = 6;
    private static final float DIAGONAL = 0.70710677F;
    // The native helper turns the breath direction by about 11.25 degrees per ring with these factors.
    private static final float BREATH_RING_COS = 0.98078525F;
    private static final float BREATH_RING_SIN = 0.19509032F;
    private static final SwingAnimation DEFAULT_SWING_ANIMATION = new SwingAnimation(EnumTypes.SWING_ANIMATION1_21_11.idFromName("whack"), 6);
    private static final PacketHandler SYNC_ENTITY_PROPERTY_HANDLER = wrapper -> {
        wrapper.cancel();
        if (!wrapper.user().get(EntityPropertyTracker.class).addFromTag(wrapper.read(BedrockTypes.NETWORK_TAG), null)) {
            ViaBedrock.getPlatform().getLogger().warning("Received invalid entity property definitions");
        }
    };

    static Position3f mergePosition(final Position3f current, final boolean hasX, final float x,
                                    final boolean hasY, final float y, final boolean hasZ, final float z) {
        return new Position3f(hasX ? x : current.x(), hasY ? y : current.y(), hasZ ? z : current.z());
    }

    private static void sendServerVehiclePosition(final PacketWrapper wrapper, final EntityTracker entityTracker, final Entity vehicle) {
        final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
        // The add-on stops simulating server-moved mounts and applies their entity moves, so it needs no correction.
        if (channels != null && channels.hasChannel(VehiclePredictionContext.CHANNEL)
                || !ClientPlayerPackets.isServerMovedVehicle(entityTracker, entityTracker.getClientPlayer(), vehicle)) {
            return;
        }
        final PacketWrapper moveVehicle = PacketWrapper.create(ClientboundPackets26_3.MOVE_VEHICLE, wrapper.user());
        moveVehicle.write(Types.DOUBLE, (double) vehicle.position().x()); // x
        moveVehicle.write(Types.DOUBLE, (double) vehicle.javaPosition().y()); // y
        moveVehicle.write(Types.DOUBLE, (double) vehicle.position().z()); // z
        moveVehicle.write(Types.FLOAT, vehicle.javaRotation().y()); // yaw
        moveVehicle.write(Types.FLOAT, vehicle.javaRotation().x()); // pitch
        moveVehicle.send(BedrockProtocol.class);
    }

    private static void sendAnimation(final UserConnection user,
                                      final AnimateEntity animation, final List<NativeAnimationMessage.Target> targets) {
        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        payload.write(Types.STRING, NativeAnimationMessage.CHANNEL);
        payload.write(NativeAnimationMessage.TYPE, new NativeAnimationMessage(animation.command(), targets));
        payload.send(BedrockProtocol.class);
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.ANIMATE_ENTITY, null, wrapper -> {
            wrapper.cancel();
            final AnimateEntity animation = wrapper.read(AnimateEntity.TYPE);
            final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
            final EntityTracker entities = wrapper.user().get(EntityTracker.class);
            if (!channels.hasChannel(NativeAnimationMessage.CHANNEL) || !NativeActorMessage.hasStateChannel(channels::hasChannel)
                    || !entities.nativeActorsJoined()) {
                return;
            }
            final List<NativeAnimationMessage.Target> targets = new ArrayList<>();
            for (final long id : animation.runtimeIds()) {
                final Entity entity = entities.getEntityByRid(id);
                if (entity == null) {
                    continue;
                }
                entity.sendNativeActorSnapshot();
                final var snapshot = entity.nativeActorSnapshot();
                targets.add(new NativeAnimationMessage.Target(snapshot.uuid(), snapshot.lifetime(), snapshot.localPlayer()));
                if (targets.size() == NativeAnimationMessage.MAX_TARGETS) {
                    sendAnimation(wrapper.user(), animation, targets);
                    targets.clear();
                }
            }
            if (!targets.isEmpty()) {
                sendAnimation(wrapper.user(), animation, targets);
            }
        });

        protocol.registerClientbound(ClientboundBedrockPackets.ADD_ENTITY, ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);

            final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final String type = Key.namespaced(wrapper.read(BedrockTypes.STRING)); // type
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f motion = wrapper.read(BedrockTypes.POSITION_3F); // motion
            final Position3f rotation = wrapper.read(BedrockTypes.POSITION_3F); // rotation
            wrapper.read(BedrockTypes.FLOAT_LE); // body rotation
            final EntityAttribute[] attributes = new EntityAttribute[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // attribute count
            for (int i = 0; i < attributes.length; i++) {
                final String name = wrapper.read(BedrockTypes.STRING); // name
                final float minValue = wrapper.read(BedrockTypes.FLOAT_LE); // min
                final float currentValue = wrapper.read(BedrockTypes.FLOAT_LE); // current
                final float maxValue = wrapper.read(BedrockTypes.FLOAT_LE); // max
                attributes[i] = new EntityAttribute(name, currentValue, minValue, maxValue);
            }
            final EntityData[] entityData = wrapper.read(BedrockTypes.ENTITY_DATA_ARRAY); // entity data
            final EntityProperties entityProperties = wrapper.read(BedrockTypes.ENTITY_PROPERTIES); // entity properties
            final EntityLink[] links = wrapper.read(BedrockTypes.ENTITY_LINK_ARRAY); // entity links
            final PassengerOfBlocks seat = wrapper.read(BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS); // passenger of blocks

            final Entity entity;
            final EntityTypes26_3 javaEntityType = BedrockProtocol.MAPPINGS.getBedrockToJavaEntities().get(type);
            if (javaEntityType != null) {
                entity = entityTracker.addEntity(entityUniqueId, entityRuntimeId, type, javaEntityType);
            } else if (gameSession.getAvailableEntityIdentifiers().contains(type)) {
                final ResourcePackStorage resourcePackStorage = wrapper.user().get(ResourcePackStorage.class);
                final EntityDefinitions.EntityDefinition entityDefinition = resourcePackStorage.getEntities().get(type);
                if (entityDefinition != null) {
                    if (resourcePackStorage.isLoadedOnJavaClient()) {
                        entity = new CustomEntity(wrapper.user(), entityUniqueId, entityRuntimeId, type, entityTracker.getNextJavaEntityId(), entityDefinition);
                        entityTracker.addEntity(entity);
                    } else {
                        entity = entityTracker.addEntity(entityUniqueId, entityRuntimeId, type, EntityTypes26_3.PIG);
                    }
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing bedrock entity type: " + type);
                    wrapper.cancel();
                    return;
                }
            } else {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock entity type: " + type);
                wrapper.cancel();
                return;
            }
            entity.setPosition(position);
            entity.setRotation(rotation);
            final Position3f velocity;
            if (seat != null) {
                // The native client seats the actor right after creating it, which also stops its motion.
                PassengerOfBlockPackets.seat(entity, seat);
                velocity = Position3f.ZERO;
            } else {
                velocity = motion;
            }

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.UUID, entity.javaUuid()); // uuid
            wrapper.write(Types.VAR_INT, entity.javaType().getId()); // type id
            wrapper.write(Types.DOUBLE, (double) entity.javaPosition().x()); // x
            wrapper.write(Types.DOUBLE, (double) entity.javaPosition().y()); // y
            wrapper.write(Types.DOUBLE, (double) entity.javaPosition().z()); // z
            wrapper.write(Types.LOW_PRECISION_VECTOR, new Vector3d(velocity.x(), velocity.y(), velocity.z())); // velocity
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.javaRotation().x())); // pitch
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.javaRotation().y())); // yaw
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.javaRotation().z())); // head yaw
            wrapper.write(Types.VAR_INT, entity.javaType() == EntityTypes26_3.FALLING_BLOCK
                    ? fallingBlockState(entityData, wrapper.user().get(BlockStateRewriter.class)::javaId)
                    : entityTracker.references().projectileSpawnData(entity, entityData)); // data
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();
            entityTracker.entitySpawned(entity);

            if (entity instanceof LivingEntity livingEntity) {
                livingEntity.updateAttributes(attributes);
            }
            entity.updateEntityData(entityData, entityProperties);
            for (EntityLink link : links) {
                entityTracker.applyEntityLink(link);
            }
            InteractionPackets.sendPassengerUpdates(wrapper, entityTracker);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.ADD_ITEM_ENTITY, ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);

            final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // item
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f motion = wrapper.read(BedrockTypes.POSITION_3F); // motion
            final EntityData[] entityData = wrapper.read(BedrockTypes.ENTITY_DATA_ARRAY); // entity data
            wrapper.read(Types.BOOLEAN); // from fishing

            final Entity entity = entityTracker.addEntity(entityUniqueId, entityRuntimeId, "minecraft:item", EntityTypes26_3.ITEM);
            entity.setPosition(position);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.UUID, entity.javaUuid()); // uuid
            wrapper.write(Types.VAR_INT, entity.javaType().getId()); // type id
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.LOW_PRECISION_VECTOR, new Vector3d(motion.x(), motion.y(), motion.z())); // velocity
            wrapper.write(Types.BYTE, (byte) 0); // pitch
            wrapper.write(Types.BYTE, (byte) 0); // yaw
            wrapper.write(Types.BYTE, (byte) 0); // head yaw
            wrapper.write(Types.VAR_INT, 0); // data
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();
            entityTracker.entitySpawned(entity);

            final List<EntityData> javaEntityData = new ArrayList<>();
            entity.updateEntityData(entityData, javaEntityData);
            javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.ITEM), VersionedTypes.V26_3.entityDataTypes.itemType, itemRewriter.javaItem(item)));
            final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, wrapper.user());
            setEntityData.write(Types.VAR_INT, entity.javaId()); // entity id
            setEntityData.write(VersionedTypes.V26_3.entityDataList, javaEntityData); // entity data
            setEntityData.send(BedrockProtocol.class);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOVE_ENTITY_ABSOLUTE, ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final short flags = wrapper.read(Types.UNSIGNED_BYTE); // flags
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final float pitch = MathUtil.byte2Float(wrapper.read(Types.BYTE)); // pitch
            final float yaw = MathUtil.byte2Float(wrapper.read(Types.BYTE)); // yaw
            final float headYaw = MathUtil.byte2Float(wrapper.read(Types.BYTE)); // head yaw
            final boolean onGround = (flags & 1) != 0;
            final boolean teleported = (flags & 2) != 0; // If the position shouldn't be interpolated
            final boolean forceMoveLocalEntity = (flags & 4) != 0;

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }

            entity.retainSpatialUpdate(position, new Position3f(pitch, yaw, headYaw), flags, 0);

            if (!teleported && !forceMoveLocalEntity
                    && (entity == entityTracker.getClientPlayer() || entityTracker.isLocallyControlledVehicle(entity))) {
                wrapper.cancel();
                return;
            }
            if (entity == entityTracker.getClientPlayer()) {
                entity.admitSpatialUpdate(position, flags, 0);
                entity.setPosition(position);

                if (teleported) {
                    wrapper.setPacketType(ClientboundPackets26_3.PLAYER_POSITION);
                    entityTracker.getClientPlayer().writePlayerPositionPacketToClient(wrapper, Relative.union(Relative.ROTATION, Relative.VELOCITY), true);
                } else { // force move local entity
                    wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
                    wrapper.write(Types.VAR_INT, 1); // Stepped
                    wrapper.write(Types.VAR_INT, 1); // 1 step
                    wrapper.write(Types.DOUBLE, (double) entity.position().x()); // x
                    wrapper.write(Types.DOUBLE, (double) entity.javaPosition().y()); // y
                    wrapper.write(Types.DOUBLE, (double) entity.position().z()); // z
                    wrapper.write(Types.VAR_INT, INTERPOLATION_STEP_TICKS);
                    wrapper.write(Types.FLOAT, entity.javaRotation().y()); // yaw
                    wrapper.write(Types.FLOAT, entity.javaRotation().x()); // pitch
                    wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
                }
                return;
            }

            entity.admitSpatialUpdate(position, flags, 0);
            entity.setPosition(position);
            entity.setRotation(new Position3f(pitch, yaw, headYaw));
            entity.setOnGround(onGround);
            entity.sendRemotePlayerMovement(RemotePlayerMovement.ACTOR, false, flags, 0);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.VAR_INT, 1); // Stepped
            wrapper.write(Types.VAR_INT, 1); // 1 step
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) entity.javaPosition().y()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.VAR_INT, INTERPOLATION_STEP_TICKS);
            wrapper.write(Types.FLOAT, entity.javaRotation().y()); // yaw
            wrapper.write(Types.FLOAT, pitch); // pitch
            wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground

            PacketFactory.sendJavaRotateHead(wrapper.user(), entity);
            sendServerVehiclePosition(wrapper, entityTracker, entity);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOVE_ENTITY_DELTA, ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final boolean hasX = wrapper.read(Types.BOOLEAN);
            final float x = hasX ? wrapper.read(BedrockTypes.FLOAT_LE) : 0;
            final boolean hasY = wrapper.read(Types.BOOLEAN);
            final float y = hasY ? wrapper.read(BedrockTypes.FLOAT_LE) : 0;
            final boolean hasZ = wrapper.read(Types.BOOLEAN);
            final float z = hasZ ? wrapper.read(BedrockTypes.FLOAT_LE) : 0;
            final boolean hasPitch = wrapper.read(Types.BOOLEAN);
            final byte pitch = hasPitch ? wrapper.read(Types.BYTE) : 0;
            final boolean hasYaw = wrapper.read(Types.BOOLEAN);
            final byte yaw = hasYaw ? wrapper.read(Types.BYTE) : 0;
            final boolean hasHeadYaw = wrapper.read(Types.BOOLEAN);
            final byte headYaw = hasHeadYaw ? wrapper.read(Types.BYTE) : 0;
            final boolean onGround = wrapper.read(Types.BOOLEAN);
            final boolean teleported = wrapper.read(Types.BOOLEAN); // If the position shouldn't be interpolated
            final boolean forceMoveLocalEntity = wrapper.read(Types.BOOLEAN);
            final boolean forceCompletion = wrapper.read(Types.BOOLEAN);
            final long interpolationTicks = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }

            final Position3f position = mergePosition(entity.lastReceivedPosition(), hasX, x, hasY, y, hasZ, z);
            final Position3f previousRotation = entity.lastReceivedRotation();
            final Position3f rotation = new Position3f(
                    hasPitch ? MathUtil.byte2Float(pitch) : previousRotation.x(),
                    hasYaw ? MathUtil.byte2Float(yaw) : previousRotation.y(),
                    hasHeadYaw ? MathUtil.byte2Float(headYaw) : previousRotation.z());
            // The native delta handler builds an absolute payload with its reserved flag bits set.
            final short flags = (short) (0xF0 | (onGround ? 1 : 0) | (teleported ? 2 : 0)
                    | (forceMoveLocalEntity ? 4 : 0) | (forceCompletion ? 8 : 0));
            entity.retainSpatialUpdate(position, rotation, flags, interpolationTicks);

            if (!teleported && !forceMoveLocalEntity
                    && (entity == entityTracker.getClientPlayer() || entityTracker.isLocallyControlledVehicle(entity))) {
                wrapper.cancel();
                return;
            }
            if (entity == entityTracker.getClientPlayer()) {
                entity.admitSpatialUpdate(position, flags, interpolationTicks);
                entity.setPosition(position);
                if (teleported) {
                    wrapper.setPacketType(ClientboundPackets26_3.PLAYER_POSITION);
                    entityTracker.getClientPlayer().writePlayerPositionPacketToClient(wrapper, Relative.union(Relative.ROTATION, Relative.VELOCITY), true);
                } else { // force move local entity
                    wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
                    wrapper.write(Types.VAR_INT, 1); // Stepped
                    wrapper.write(Types.VAR_INT, 1); // 1 step
                    wrapper.write(Types.DOUBLE, (double) entity.position().x()); // x
                    wrapper.write(Types.DOUBLE, (double) entity.javaPosition().y()); // y
                    wrapper.write(Types.DOUBLE, (double) entity.position().z()); // z
                    wrapper.write(Types.VAR_INT, INTERPOLATION_STEP_TICKS);
                    wrapper.write(Types.FLOAT, entity.javaRotation().y()); // yaw
                    wrapper.write(Types.FLOAT, entity.javaRotation().x()); // pitch
                    wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
                }
                return;
            }

            entity.admitSpatialUpdate(position, flags, interpolationTicks);
            entity.setPosition(position);
            entity.setRotation(rotation);
            if (hasHeadYaw) {
                PacketFactory.sendJavaRotateHead(wrapper.user(), entity);
            }
            entity.setOnGround(onGround);
            entity.sendRemotePlayerMovement(RemotePlayerMovement.ACTOR, false, flags, interpolationTicks);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.VAR_INT, 1); // Stepped
            wrapper.write(Types.VAR_INT, 1); // 1 step
            wrapper.write(Types.DOUBLE, (double) entity.position().x()); // x
            wrapper.write(Types.DOUBLE, (double) entity.javaPosition().y()); // y
            wrapper.write(Types.DOUBLE, (double) entity.position().z()); // z
            wrapper.write(Types.VAR_INT, INTERPOLATION_STEP_TICKS);
            wrapper.write(Types.FLOAT, entity.javaRotation().y()); // yaw
            wrapper.write(Types.FLOAT, entity.javaRotation().x()); // pitch
            wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
            sendServerVehiclePosition(wrapper, entityTracker, entity);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_ENTITY_MOTION, ClientboundPackets26_3.SET_ENTITY_MOTION, wrapper -> {
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final Position3f motion = wrapper.read(BedrockTypes.POSITION_3F); // motion
            final long tick = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);
            writeTickedEntityMotion(wrapper, entityRuntimeId, motion, tick);
        });
        // The Bedrock client only looks up the actor and marks this packet as handled. It ignores the motion and ground state.
        protocol.cancelClientbound(ClientboundBedrockPackets.MOTION_PREDICTION_HINTS);
        protocol.registerClientbound(ClientboundBedrockPackets.REMOVE_ENTITY, ClientboundPackets26_3.REMOVE_ENTITIES, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id

            final Entity entity = entityTracker.getEntityByUid(entityUniqueId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            final ClientPlayerEntity clientPlayer = entityTracker.getClientPlayer();
            final boolean dismountingPlayer = clientPlayer != null && clientPlayer.mountEntityRuntimeId() == entity.runtimeId();
            if (entity instanceof LivingEntity livingEntity) {
                // The server can remove a dying actor before this client's animation ends; keep its cloud.
                livingEntity.flushDeathCloud();
            }
            entityTracker.removeEntity(entity);

            wrapper.write(Types.VAR_INT_ARRAY_PRIMITIVE, new int[]{entity.javaId()}); // entity ids
            if (dismountingPlayer) {
                clientPlayer.scheduleDismountPositionCorrection();
            }
            InteractionPackets.sendPassengerUpdates(wrapper, entityTracker);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.ADD_PAINTING, ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);
            final CompoundTag paintingRegistry = gameSession.getJavaRegistries().getCompoundTag(RegistryKeys.PAINTING_VARIANT);

            final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Direction direction = Direction.getFromHorizontalId(wrapper.read(BedrockTypes.VAR_INT), Direction.NORTH); // direction
            final String motive = wrapper.read(BedrockTypes.STRING); // motive

            String javaIdentifier = BedrockProtocol.MAPPINGS.getBedrockToJavaPaintings().get(motive);
            if (javaIdentifier == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock painting motive: " + motive);
                javaIdentifier = "minecraft:kebab";
            }
            final CompoundTag paintingEntry = paintingRegistry.getCompoundTag(javaIdentifier);
            final Holder<PaintingVariant> paintingHolder = Holder.of(RegistryUtil.getRegistryIndex(paintingRegistry, paintingEntry));
            final int width = paintingEntry.getInt("width");
            final int height = paintingEntry.getInt("height");
            final float widthOffset = width % 2 == 0 ? 0.5F : 0;
            final float heightOffset = height % 2 == 0 ? 0.5F : 0;
            Position3f positionOffset = new Position3f(-0.5F, -0.5F, -0.5F);
            positionOffset = switch (direction) {
                case NORTH -> positionOffset.subtract(-widthOffset, heightOffset, -PAINTING_POS_OFFSET);
                case EAST -> positionOffset.subtract(PAINTING_POS_OFFSET, heightOffset, -widthOffset);
                case SOUTH -> positionOffset.subtract(widthOffset, heightOffset, PAINTING_POS_OFFSET);
                case WEST -> positionOffset.subtract(-PAINTING_POS_OFFSET, heightOffset, widthOffset);
                default -> positionOffset;
            };

            final Entity entity = entityTracker.addEntity(entityUniqueId, entityRuntimeId, "minecraft:painting", EntityTypes26_3.PAINTING);
            entity.setPosition(position);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.UUID, entity.javaUuid()); // uuid
            wrapper.write(Types.VAR_INT, entity.javaType().getId()); // type id
            wrapper.write(Types.DOUBLE, (double) position.x() + positionOffset.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y() + positionOffset.y()); // y
            wrapper.write(Types.DOUBLE, (double) position.z() + positionOffset.z()); // z
            wrapper.write(Types.LOW_PRECISION_VECTOR, Vector3d.ZERO); // velocity
            wrapper.write(Types.BYTE, (byte) 0); // pitch
            wrapper.write(Types.BYTE, (byte) 0); // yaw
            wrapper.write(Types.BYTE, (byte) 0); // head yaw
            wrapper.write(Types.VAR_INT, direction.verticalId()); // data
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();
            entityTracker.entitySpawned(entity);

            final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, wrapper.user());
            setEntityData.write(Types.VAR_INT, entity.javaId()); // entity id
            setEntityData.write(VersionedTypes.V26_3.entityDataList, Lists.newArrayList(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PAINTING_VARIANT), VersionedTypes.V26_3.entityDataTypes.paintingVariantType, paintingHolder))); // entity data
            setEntityData.send(BedrockProtocol.class);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.ENTITY_EVENT, ClientboundPackets26_3.ENTITY_EVENT, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final short rawEvent = wrapper.read(Types.UNSIGNED_BYTE); // event
            final ActorEvent event = ActorEvent.getByValue(rawEvent);
            if (event == null) {
                wrapper.cancel();
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown ActorEvent: " + rawEvent);
                return;
            }
            final int data = wrapper.read(BedrockTypes.VAR_INT); // data
            wrapper.read(BedrockTypes.OPTIONAL_POSITION_3F); // fire at position

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
            if (entity == entityTracker.getClientPlayer() && NativeUiHurtEvent.isHurt(rawEvent)
                    && channels.hasChannel(NativeUiHurtEvent.CHANNEL) && NativeActorMessage.hasStateChannel(channels::hasChannel)) {
                final PacketWrapper hurt = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                hurt.write(Types.STRING, NativeUiHurtEvent.CHANNEL);
                hurt.write(NativeUiHurtEvent.TYPE, new NativeUiHurtEvent(entity.nativeActorSnapshot().lifetime(), rawEvent, data));
                hurt.send(BedrockProtocol.class);
            }
            switch (event) {
                case FISHHOOK_FISHPOS, FISHHOOK_HOOKTIME, FISHHOOK_TEASE -> {
                    wrapper.cancel();
                    if (entity.javaType() == EntityTypes26_3.FISHING_BOBBER) {
                        final NativeFishingEvent feedback = NativeFishingEvent.fromMetadata(entity.javaId(), entity.javaUuid(),
                                NativeFishingEvent.Kind.fromId(rawEvent), entity.entityData());
                        final boolean nativeFeedback = wrapper.user().get(ChannelStorage.class).hasChannel(NativeFishingEvent.CHANNEL);
                        if (nativeFeedback) {
                            final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                            payload.write(Types.STRING, NativeFishingEvent.CHANNEL);
                            payload.write(NativeFishingEvent.TYPE, feedback);
                            payload.send(BedrockProtocol.class);
                        }
                        if (feedback.kind() == NativeFishingEvent.Kind.BITE) {
                            entity.playSound("splash");
                        }
                        if (!nativeFeedback) {
                            final Position3f position = entity.javaPosition();
                            final Position3f waterPosition = feedback.waterPosition(position, position.y());
                            final var block = wrapper.user().get(BlockStateRewriter.class).blockState(
                                    wrapper.user().get(ChunkTracker.class).getBlockState(new BlockPosition(
                                            (int) waterPosition.x(), (int) waterPosition.y(), (int) waterPosition.z())));
                            final boolean water = block != null && (block.namespacedIdentifier().equals("minecraft:water")
                                    || block.namespacedIdentifier().equals("minecraft:flowing_water"));
                            final float sample = feedback.kind() == NativeFishingEvent.Kind.APPROACH
                                    ? ThreadLocalRandom.current().nextFloat() : 0F;
                            for (final NativeFishingEvent.Emission emission : feedback.particles(position, position.y(), 0.15F, sample, water)) {
                                final var particle = BedrockProtocol.MAPPINGS.getBedrockToJavaParticles().get(emission.identifier());
                                if (particle != null) {
                                    final var direction = emission.direction();
                                    final var directed = new BedrockMappingData.JavaParticle(
                                            particle.particle(), direction.x(), direction.y(), direction.z(), 1F, 0);
                                    PacketFactory.sendJavaLevelParticles(wrapper.user(), emission.origin(), directed);
                                }
                            }
                        }
                    }
                }
                case HURT -> {
                    final CompoundTag damageTypeRegistry = gameSession.getJavaRegistries().getCompoundTag(RegistryKeys.DAMAGE_TYPE);
                    final SharedTypes_Legacy_ActorDamageCause damageCause = SharedTypes_Legacy_ActorDamageCause.getByValue(data, SharedTypes_Legacy_ActorDamageCause.Override);
                    final CompoundTag damageTypeEntry = damageTypeRegistry.getCompoundTag(BedrockProtocol.MAPPINGS.getBedrockToJavaDamageCauses().get(damageCause));

                    wrapper.setPacketType(ClientboundPackets26_3.DAMAGE_EVENT);
                    wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
                    wrapper.write(Types.VAR_INT, RegistryUtil.getRegistryIndex(damageTypeRegistry, damageTypeEntry)); // source type
                    wrapper.write(Types.OPTIONAL_VAR_INT, null); // source cause id
                    wrapper.write(Types.OPTIONAL_VAR_INT, null); // source direct id
                    wrapper.write(Types.BOOLEAN, false); // has source position
                    if (entity != entityTracker.getClientPlayer()) {
                        entity.playSound("hurt");
                    }
                }
                case DEATH -> {
                    wrapper.cancel();
                    final boolean wasAlive = entity instanceof LivingEntity livingEntity && !livingEntity.isDead();
                    if (entity instanceof LivingEntity livingEntity) {
                        livingEntity.setHealth(0F);
                        livingEntity.sendAttribute("minecraft:health");
                        if (wasAlive) {
                            // Native spawns the death cloud when the 20-tick death animation ends, for the local player too.
                            livingEntity.startDeath();
                        }
                    }
                    if (entity == entityTracker.getClientPlayer()) {
                        PacketFactory.sendJavaLocalDeath(wrapper.user(), wasAlive);
                    }
                    if (entity != entityTracker.getClientPlayer()) {
                        entity.playSound("death");
                        if (!(entity instanceof LivingEntity)) {
                            PacketFactory.sendJavaEntityEvent(wrapper.user(), entity, EntityEvent.POOF);
                        }
                    }
                }
                case SQUID_FLEEING -> {
                    wrapper.cancel();
                    final SquidInk ink = squidInk(entity.javaType(), entity.entityFlags().contains(ActorFlags.BABY));
                    if (ink != null) {
                        entity.playSound(ink.soundEvent());
                        final Position3f position = entity.position().subtract(0F, entity.eyeOffset(), 0F);
                        final float width = actorBoxDimension(entity, ActorDataIds.RESERVED_053, SQUID_SIZE);
                        final float height = actorBoxDimension(entity, ActorDataIds.RESERVED_054, SQUID_SIZE);
                        // The native emitter starts a quarter block behind the squid's view vector and fills its box above y + 0.5.
                        final Position3f behind = viewVector(entity.rotation(), -0.25F);
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), new Position3f(position.x() + behind.x(), position.y() + behind.y() + 0.5F + height / 2F, position.z() + behind.z()),
                                new BedrockMappingData.JavaParticle(new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get(ink.particle())), width / 2F, height / 4F, width / 2F, 0.1F, ink.count())); // Java squids spread ink at speed 0.1
                    }
                }
                case FEED -> {
                    wrapper.cancel();
                    // Java already draws the local player's own eating crumbs, and nothing suppresses them.
                    if (entity == entityTracker.getClientPlayer()) {
                        return;
                    }
                    // The native client spawns five Food particles for every FEED event, whatever the use-item flag says.
                    final BedrockItem bedrockItem = new BedrockItem(data >> 16, (short) data, (byte) 1);
                    final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:item"));
                    particle.add(VersionedTypes.V26_3.item, wrapper.user().get(ItemRewriter.class).javaItem(bedrockItem)); // item
                    final Position3f position = entity.position().subtract(0F, entity.eyeOffset(), 0F);
                    final float height = actorBoxDimension(entity, ActorDataIds.RESERVED_054, 0F);
                    PacketFactory.sendJavaLevelParticles(wrapper.user(), new Position3f(position.x(), position.y() + height * 0.85F, position.z()),
                            new BedrockMappingData.JavaParticle(particle, 0.1F, 0.1F, 0.1F, 0.05F, 5));
                }
                case BABY_AGE -> {
                    wrapper.cancel();
                    // The native client spawns seven VillagerHappy particles at random points of the actor's box.
                    final Position3f position = entity.position().subtract(0F, entity.eyeOffset(), 0F);
                    final float width = actorBoxDimension(entity, ActorDataIds.RESERVED_053, 0F);
                    final float height = actorBoxDimension(entity, ActorDataIds.RESERVED_054, 0F);
                    PacketFactory.sendJavaLevelParticles(wrapper.user(), new Position3f(position.x(), position.y() + 0.5F + height / 2F, position.z()),
                            new BedrockMappingData.JavaParticle(new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:happy_villager")),
                                    width / 2F, height / 4F, width / 2F, 0F, 7));
                }
                case DRINK_MILK -> {
                    wrapper.cancel();
                    entity.playSound("drink.milk");
                }
                case HURT_WITHOUT_RECEIVING_DAMAGE -> {
                    wrapper.cancel();
                    // The native hurt path also starts the hurt time, but marks the actor to skip the red flash.
                    // Java has no hurt animation without the flash, so only the hurt sound plays.
                    if (entity != entityTracker.getClientPlayer()) {
                        entity.playSound("hurt");
                    }
                }
                case DRINK_POTION -> {
                    wrapper.cancel();
                    entity.playSound("drink");
                }
                case SPAWN_ALIVE -> {
                    wrapper.cancel();
                    // The native mob restores a dead actor's health to its maximum and clears its death state.
                    if (entity != entityTracker.getClientPlayer() && entity instanceof LivingEntity livingEntity && livingEntity.isDead()) {
                        livingEntity.setHealth(livingEntity.attributes().get("minecraft:health").computeMaxValue());
                        livingEntity.sendAttribute("minecraft:health");
                    }
                }
                case PUKE -> {
                    wrapper.cancel();
                    final BedrockMappingData.JavaParticle breath = BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEventParticles().get(ParticleType.DragonBreathFire);
                    if (breath != null) {
                        // The native dragon aims its breath at a fixed -45 degree pitch while it sits.
                        final Position3f rotation = entity.entityFlags().contains(ActorFlags.SITTING) ? new Position3f(-45F, entity.rotation().y(), 0F) : entity.rotation();
                        final Position3f head = headPosition(entity);
                        for (final DirectedParticle particle : dragonBreath(viewVector(rotation, 1F), head, ThreadLocalRandom.current()::nextGaussian)) {
                            PacketFactory.sendJavaLevelParticles(wrapper.user(), particle.position(), new BedrockMappingData.JavaParticle(
                                    breath.particle(), particle.velocity().x(), particle.velocity().y(), particle.velocity().z(), 1F, 0));
                        }
                    }
                }
                case BALLOON_POP -> {
                    wrapper.cancel();
                    final BedrockMappingData.JavaParticle gas = BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEventParticles().get(ParticleType.BalloonGas);
                    if (gas != null) {
                        final ThreadLocalRandom random = ThreadLocalRandom.current();
                        final Position3f feet = entity.position().subtract(0F, entity.eyeOffset(), 0F);
                        final float width = actorBoxDimension(entity, ActorDataIds.RESERVED_053, 0F);
                        final float height = actorBoxDimension(entity, ActorDataIds.RESERVED_054, 0F);
                        // Ten gas particles at random points of the actor's box, each with a velocity of up to 0.2 per axis.
                        for (int i = 0; i < BALLOON_GAS_PARTICLES; i++) {
                            final Position3f position = new Position3f(feet.x() + (random.nextFloat() - 0.5F) * width,
                                    feet.y() + random.nextFloat() * height, feet.z() + (random.nextFloat() - 0.5F) * width);
                            PacketFactory.sendJavaLevelParticles(wrapper.user(), position, new BedrockMappingData.JavaParticle(gas.particle(),
                                    random.nextFloat() * 0.4F - 0.2F, random.nextFloat() * 0.4F - 0.2F, random.nextFloat() * 0.4F - 0.2F, 1F, 0));
                        }
                    }
                    entity.playSound("balloonpop");
                }
                case DRAGON_START_DEATH_ANIM -> {
                    wrapper.cancel();
                    // The native dragon sets its health to the minimum, which starts its death animation; Java plays it from zero health.
                    if (entity.javaType() == EntityTypes26_3.ENDER_DRAGON && entity instanceof LivingEntity livingEntity && !livingEntity.isDead()) {
                        livingEntity.setHealth(0F);
                        livingEntity.sendAttribute("minecraft:health");
                    }
                }
                case LEASH_DESTROYED -> {
                    wrapper.cancel();
                    dropLeash(wrapper.user(), entity);
                }
                default -> {
                    final EntityEvent javaEvent = javaEntityEvent(event, entity.javaType());
                    if (javaEvent == null) {
                        wrapper.cancel();
                    } else {
                        wrapper.write(Types.INT, entity.javaId()); // entity id
                        wrapper.write(Types.BYTE, javaEvent.getValue()); // event
                    }
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.UPDATE_ATTRIBUTES, ClientboundPackets26_3.UPDATE_ATTRIBUTES, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final EntityAttribute[] attributes = new EntityAttribute[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // attribute count
            for (int i = 0; i < attributes.length; i++) {
                final float minValue = wrapper.read(BedrockTypes.FLOAT_LE); // min value
                final float maxValue = wrapper.read(BedrockTypes.FLOAT_LE); // max value
                final float currentValue = wrapper.read(BedrockTypes.FLOAT_LE); // current value
                final float defaultMinValue = wrapper.read(BedrockTypes.FLOAT_LE); // default min value
                final float defaultMaxValue = wrapper.read(BedrockTypes.FLOAT_LE); // default max value
                final float defaultValue = wrapper.read(BedrockTypes.FLOAT_LE); // default value
                final String name = wrapper.read(BedrockTypes.STRING); // name
                final EntityAttribute.Modifier[] modifiers = new EntityAttribute.Modifier[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // modifier count
                for (int j = 0; j < modifiers.length; j++) {
                    final String id = wrapper.read(BedrockTypes.STRING); // id
                    final String modifierName = wrapper.read(BedrockTypes.STRING); // name
                    final float amount = wrapper.read(BedrockTypes.FLOAT_LE); // amount
                    final AttributeModifierOperation operation = AttributeModifierOperation.getByValue(wrapper.read(BedrockTypes.INT_LE), AttributeModifierOperation.OPERATION_INVALID); // operation
                    final AttributeOperands operand = AttributeOperands.getByValue(wrapper.read(BedrockTypes.INT_LE), AttributeOperands.OPERAND_INVALID); // operand
                    final boolean isSerializable = wrapper.read(Types.BOOLEAN); // is serializable
                    modifiers[j] = new EntityAttribute.Modifier(id, modifierName, amount, operation, operand, isSerializable);
                }
                attributes[i] = new EntityAttribute(name, currentValue, minValue, maxValue, defaultValue, defaultMinValue, defaultMaxValue, modifiers);
            }
            wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // tick

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity instanceof LivingEntity livingEntity) {
                final boolean wasAlive = !livingEntity.isDead();
                livingEntity.updateAttributes(attributes, wrapper);
                if (entity == entityTracker.getClientPlayer() && livingEntity.isDead()) {
                    PacketFactory.sendJavaLocalDeath(wrapper.user(), wasAlive);
                }
            } else {
                wrapper.cancel();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_ENTITY_DATA, ClientboundPackets26_3.SET_ENTITY_DATA, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final EntityData[] entityData = wrapper.read(BedrockTypes.ENTITY_DATA_ARRAY); // entity data
            final EntityProperties entityProperties = wrapper.read(BedrockTypes.ENTITY_PROPERTIES); // entity properties
            wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // tick

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }

            final List<EntityData> javaEntityData = new ArrayList<>();
            entity.updateEntityData(entityData, javaEntityData);
            entity.translateEntityProperties(entityProperties, javaEntityData);
            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(VersionedTypes.V26_3.entityDataList, javaEntityData); // entity data
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOB_EFFECT, ClientboundPackets26_3.UPDATE_MOB_EFFECT, wrapper -> {
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final MobEffectPacketPayload_Event event = MobEffectPacketPayload_Event.getByValue(wrapper.read(Types.BYTE), MobEffectPacketPayload_Event.Invalid); // event id
            final int effectId = wrapper.read(BedrockTypes.VAR_INT); // effect id
            final int amplifier = wrapper.read(BedrockTypes.VAR_INT); // amplifier
            final boolean showParticles = wrapper.read(Types.BOOLEAN); // show particles
            final int duration = wrapper.read(BedrockTypes.VAR_INT); // duration
            wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // tick
            final boolean ambient = wrapper.read(Types.BOOLEAN); // ambient

            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(entityRuntimeId);
            if (!(entity instanceof LivingEntity livingEntity) || effectId == 0) {
                wrapper.cancel();
                return;
            }

            final String bedrockIdentifier = BedrockProtocol.MAPPINGS.getBedrockEffects().inverse().get(effectId);
            if (bedrockIdentifier == null) {
                // An unmapped effect cannot exist in the translated entity's retained state.
                if (event == MobEffectPacketPayload_Event.Remove) {
                    wrapper.cancel();
                    return;
                }
                throw new IllegalStateException("Unknown bedrock effect: " + effectId);
            }
            final EntityEffect effect = new EntityEffect(bedrockIdentifier, amplifier, duration, showParticles, ambient);
            switch (event) {
                case Invalid -> wrapper.cancel();
                case Add, Update -> livingEntity.updateEffect(effect, wrapper);
                case Remove -> {
                    wrapper.setPacketType(ClientboundPackets26_3.REMOVE_MOB_EFFECT);
                    livingEntity.removeEffect(bedrockIdentifier, wrapper);
                }
                default -> throw new IllegalStateException("Unhandled MobEffectPacketPayload_Event: " + event);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.ANIMATE, ClientboundPackets26_3.ANIMATE, wrapper -> {
            final AnimatePacketPayload_Action action = AnimatePacketPayload_Action.getByValue(wrapper.read(Types.UNSIGNED_BYTE), AnimatePacketPayload_Action.NoAction); // action
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            wrapper.read(BedrockTypes.FLOAT_LE); // data
            wrapper.read(BedrockTypes.OPTIONAL_STRING); // swing source
            final HandSlot hand = HandSlot.getByValue(wrapper.read(Types.BYTE), HandSlot.Mainhand); // hand

            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            switch (action) {
                case NoAction -> wrapper.cancel();
                case Swing -> {
                    wrapper.setPacketType(ClientboundPackets26_3.SWING_ANIMATION);
                    wrapper.write(Types.VAR_INT, hand.getValue()); // hand
                    wrapper.write(SwingAnimation.TYPE, DEFAULT_SWING_ANIMATION);
                }
                case WakeUp -> wrapper.write(Types.UNSIGNED_BYTE, (short) AnimateAction.WAKE_UP.ordinal()); // action
                case CriticalHit -> wrapper.write(Types.UNSIGNED_BYTE, (short) AnimateAction.CRITICAL_HIT.ordinal()); // action
                case MagicCriticalHit -> wrapper.write(Types.UNSIGNED_BYTE, (short) AnimateAction.MAGIC_CRITICAL_HIT.ordinal()); // action
                default -> throw new IllegalStateException("Unhandled AnimatePacket_Action: " + action);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOB_ARMOR_EQUIPMENT, ClientboundPackets26_3.SET_EQUIPMENT, wrapper -> {
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final BedrockItem head = wrapper.read(itemRewriter.newItemType()); // head
            final BedrockItem chest = wrapper.read(itemRewriter.newItemType()); // chest
            final BedrockItem legs = wrapper.read(itemRewriter.newItemType()); // legs
            final BedrockItem feet = wrapper.read(itemRewriter.newItemType()); // feet
            final BedrockItem body = wrapper.read(itemRewriter.newItemType()); // body

            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(entityRuntimeId);
            if (entity == null || entity instanceof ClientPlayerEntity) {
                wrapper.cancel();
                return;
            }

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.BYTE, (byte) (EquipmentSlot.FEET.ordinal() | Byte.MIN_VALUE)); // slot
            wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(feet)); // item
            wrapper.write(Types.BYTE, (byte) (EquipmentSlot.LEGS.ordinal() | Byte.MIN_VALUE)); // slot
            wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(legs)); // item
            wrapper.write(Types.BYTE, (byte) (EquipmentSlot.CHEST.ordinal() | Byte.MIN_VALUE)); // slot
            wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(chest)); // item
            wrapper.write(Types.BYTE, (byte) (EquipmentSlot.HEAD.ordinal() | Byte.MIN_VALUE)); // slot
            wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(head)); // item
            wrapper.write(Types.BYTE, (byte) EquipmentSlot.BODY.ordinal()); // slot
            wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(body)); // item
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOB_EQUIPMENT, ClientboundPackets26_3.SET_EQUIPMENT, wrapper -> {
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // item
            final byte slot = wrapper.read(Types.BYTE); // slot
            final byte selectedSlot = wrapper.read(Types.BYTE); // selected slot
            final byte containerId = wrapper.read(Types.BYTE); // container id

            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            if (entity instanceof ClientPlayerEntity) {
                final var inventory = wrapper.user().get(InventoryTracker.class).getInventoryContainer();
                if (containerId == inventory.containerId() && slot == selectedSlot
                        && inventory.setSelectedHotbarSlot(selectedSlot)) {
                    wrapper.setPacketType(ClientboundPackets26_3.SET_HELD_SLOT);
                    wrapper.write(Types.VAR_INT, (int) selectedSlot);
                } else {
                    wrapper.cancel();
                }
                return;
            }

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            if (containerId == ContainerID.CONTAINER_ID_INVENTORY.getValue() && slot >= 0 && slot < 9 && (slot == selectedSlot || selectedSlot < 0)) {
                wrapper.write(Types.BYTE, (byte) EquipmentSlot.MAINHAND.ordinal()); // slot
                wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(item)); // item
                if (entity.javaType() == EntityTypes26_3.ENDERMAN) {
                    // Native query.is_carrying_block (0x142cb9210) and the carried block render read the enderman's
                    // held block item. Java draws the carried block from CARRY_STATE instead of the hand.
                    final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, wrapper.user());
                    setEntityData.write(Types.VAR_INT, entity.javaId()); // entity id
                    setEntityData.write(VersionedTypes.V26_3.entityDataList, List.of(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.CARRY_STATE),
                            VersionedTypes.V26_3.entityDataTypes().optionalBlockStateType, EntityMetadataRewriter.carriedBlockState(item, wrapper.user().get(BlockStateRewriter.class)::javaId)))); // entity data
                    setEntityData.scheduleSend(BedrockProtocol.class);
                }
            } else if (containerId == ContainerID.CONTAINER_ID_OFFHAND.getValue()) {
                final boolean offhandShield = item.identifier() == itemRewriter.getItems().getOrDefault("minecraft:shield", -1);
                final boolean shieldChanged = entity.isOffhandShield() != offhandShield;
                entity.setOffhandShield(offhandShield);
                wrapper.write(Types.BYTE, (byte) EquipmentSlot.OFFHAND.ordinal()); // slot
                wrapper.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(item)); // item
                if (shieldChanged && entity.javaType().isOrHasParent(EntityTypes26_3.LIVING_ENTITY)
                        && (entity.entityFlags().contains(ActorFlags.BLOCKING) || entity.entityFlags().contains(ActorFlags.USINGITEM))) {
                    final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, wrapper.user());
                    setEntityData.write(Types.VAR_INT, entity.javaId()); // entity id
                    setEntityData.write(VersionedTypes.V26_3.entityDataList, List.of(EntityMetadataRewriter.livingUseMetadata(entity))); // entity data
                    setEntityData.scheduleSend(BedrockProtocol.class);
                }
            } else {
                wrapper.cancel();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.TAKE_ITEM_ENTITY, ClientboundPackets26_3.TAKE_ITEM_ENTITY, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final long itemEntityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // item entity runtime id
            final long collectorEntityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // collector entity runtime id

            final Entity itemEntity = entityTracker.getEntityByRid(itemEntityRuntimeId);
            final Entity collectorEntity = entityTracker.getEntityByRid(collectorEntityRuntimeId);
            if (itemEntity == null || collectorEntity == null || itemEntity.javaType() != EntityTypes26_3.ITEM) {
                wrapper.cancel();
                return;
            }
            wrapper.write(Types.VAR_INT, itemEntity.javaId()); // item entity id
            wrapper.write(Types.VAR_INT, collectorEntity.javaId()); // collector entity id
            wrapper.write(Types.VAR_INT, 0); // amount
        });
        protocol.registerClientboundTransition(ClientboundBedrockPackets.SYNC_ENTITY_PROPERTY,
            State.CONFIGURATION, SYNC_ENTITY_PROPERTY_HANDLER,
            State.PLAY, SYNC_ENTITY_PROPERTY_HANDLER
        );
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_UPDATE_ENTITY_OVERRIDES, null, wrapper -> {
            wrapper.cancel();
            final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // target id
            final int propertyIndex = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // property index
            final UpdateType updateType = UpdateType.getByValue(wrapper.read(Types.UNSIGNED_BYTE)); // update type
            if (updateType == null) {
                ViaBedrock.getPlatform().getLogger().warning("Received invalid entity property override update type");
                return;
            }
            final Number value = switch (updateType) {
                case SetIntOverride -> wrapper.read(BedrockTypes.INT_LE); // int value
                case SetFloatOverride -> wrapper.read(BedrockTypes.FLOAT_LE); // float value
                default -> null;
            };
            if (!applyPropertyOverride(wrapper.user().get(EntityPropertyTracker.class), entityUniqueId, propertyIndex, updateType, value)) {
                ViaBedrock.getPlatform().getLogger().warning("Received non-finite entity property override");
            }
        });
    }

    /**
     * Stores a per-player property override like the native client does. The native handler only updates its store;
     * the next property sync for the actor applies the value. The native packet schema rejects a non-finite float,
     * so this returns false and keeps the store unchanged for one.
     */
    static boolean applyPropertyOverride(final EntityPropertyTracker tracker, final long entityUniqueId, final int propertyIndex,
                                         final UpdateType updateType, final Number value) {
        switch (updateType) {
            case ClearOverrides -> tracker.clearOverrides(entityUniqueId);
            case RemoveOverride -> tracker.removeOverride(entityUniqueId, propertyIndex);
            case SetIntOverride, SetFloatOverride -> {
                if (value instanceof Float floatValue && !Float.isFinite(floatValue)) {
                    return false;
                }
                tracker.setOverride(entityUniqueId, propertyIndex, value);
            }
        }
        return true;
    }

    private static void writeTickedEntityMotion(final PacketWrapper wrapper, final long runtimeId, final Position3f motion, final long tick) {
        final EntityTracker tracker = wrapper.user().get(EntityTracker.class);
        final Entity entity = tracker.getEntityByRid(runtimeId);
        final PlayerPredictionStorage predictions = wrapper.user().get(PlayerPredictionStorage.class);
        final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
        if (entity == null || tick == 0 || predictions == null || predictions.inputFrame() < 0
                || channels == null || !channels.hasChannel(ActorMotionCommand.CHANNEL)
                || entity != tracker.getClientPlayer() && !tracker.isLocallyControlledVehicle(entity)) {
            writeEntityMotion(wrapper, runtimeId, motion);
            return;
        }
        long vehicleEpoch = -1;
        if (entity != tracker.getClientPlayer()) {
            final VehiclePredictionStorage vehicles = wrapper.user().get(VehiclePredictionStorage.class);
            final var context = vehicles == null ? null : vehicles.context();
            if (context == null || context.vehicle() == null || context.vehicle().javaId() != entity.javaId()
                    || context.vehicle().runtimeId() != entity.runtimeId() || context.vehicle().uniqueId() != entity.uniqueId()
                    || !context.vehicle().javaUuid().equals(entity.javaUuid())
                    || !context.vehicle().lifetime().equals(entity.nativeActorSnapshot().lifetime())) {
                writeEntityMotion(wrapper, runtimeId, motion);
                return;
            }
            vehicleEpoch = context.epoch();
        }
        final long retainedTick = Long.compareUnsigned(tick, predictions.oldestInputTick()) < 0 ? predictions.oldestInputTick() : tick;
        final var timing = new MovementCorrectionTiming(tick, predictions.inputTick(), predictions.inputFrame(),
                predictions.oldestInputTick(), predictions.clientFrame(retainedTick + 1));
        wrapper.setPacketType(ClientboundPackets26_3.CUSTOM_PAYLOAD);
        wrapper.write(Types.STRING, ActorMotionCommand.CHANNEL);
        wrapper.write(ActorMotionCommand.TYPE, new ActorMotionCommand(entity.javaId(), entity.javaUuid(),
                entity.nativeActorSnapshot().lifetime(), vehicleEpoch, timing, motion));
    }

    private static void writeEntityMotion(final PacketWrapper wrapper, final long runtimeId, final Position3f motion) {
        final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(runtimeId);
        if (entity == null) {
            wrapper.cancel();
            return;
        }
        wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
        wrapper.write(Types.LOW_PRECISION_VECTOR, new Vector3d(motion.x(), motion.y(), motion.z())); // velocity
    }

    /**
     * The native actor handler clears the holder with the same setter as a server update: LEASHED off and LEASH_HOLDER -1.
     * Its only other effect is on the native rope simulation, which Java does not have.
     */
    static void dropLeash(final UserConnection user, final Entity entity) {
        final EntityData flags = entity.entityData().get(ActorDataIds.RESERVED_0);
        if (flags != null && flags.value() instanceof Long mask) {
            entity.entityData().put(ActorDataIds.RESERVED_0, new EntityData(flags.id(), flags.dataType(), mask & ~(1L << ActorFlags.LEASHED.getValue())));
        }
        final List<EntityData> javaEntityData = new ArrayList<>();
        entity.updateEntityData(new EntityData[]{new EntityData(ActorDataIds.LEASH_HOLDER.getValue(), EntityDataTypesBedrock.LONG, -1L)}, javaEntityData);
        if (!javaEntityData.isEmpty()) {
            final PacketWrapper setEntityData = PacketWrapper.create(ClientboundPackets26_3.SET_ENTITY_DATA, user);
            setEntityData.write(Types.VAR_INT, entity.javaId()); // entity id
            setEntityData.write(VersionedTypes.V26_3.entityDataList, javaEntityData); // entity data
            setEntityData.send(BedrockProtocol.class);
        }
    }

    /**
     * Native Squid and GlowSquid handle only the fleeing event: an ink emitter of 15 particles, or 8 for a baby, five
     * ink bubbles, and the class's ink squirt sound. Java ink particles stand in for both emitters.
     */
    static SquidInk squidInk(final EntityTypes26_3 javaEntityType, final boolean baby) {
        final int count = (baby ? 8 : 15) + 5;
        if (javaEntityType == EntityTypes26_3.GLOW_SQUID) {
            return new SquidInk("minecraft:glow_squid_ink", "glow_squid.ink_squirt", count);
        } else if (javaEntityType == EntityTypes26_3.SQUID) {
            return new SquidInk("minecraft:squid_ink", "squid.ink_squirt", count);
        }
        return null;
    }

    private static Position3f viewVector(final Position3f rotation, final float scale) {
        final double pitch = Math.toRadians(rotation.x());
        final double yaw = Math.toRadians(rotation.y());
        return new Position3f((float) (-Math.sin(yaw) * Math.cos(pitch) * scale), (float) (-Math.sin(pitch) * scale), (float) (Math.cos(yaw) * Math.cos(pitch) * scale));
    }

    /** Box metadata holds the unscaled collision size; the native AABB multiplies it by the actor scale. */
    private static float actorBoxDimension(final Entity entity, final ActorDataIds id, final float fallback) {
        final EntityData dimension = entity.entityData().get(id);
        final EntityData scale = entity.entityData().get(ActorDataIds.RESERVED_038);
        final float size = dimension != null && dimension.value() instanceof Number number ? number.floatValue() : fallback;
        final float factor = scale != null && scale.value() instanceof Number number ? number.floatValue() : 1F;
        final float scaled = size * factor;
        return Float.isFinite(scaled) && scaled > 0F ? scaled : 0F;
    }

    /**
     * The native breath helper spawns eight rings of six particles. Each ring starts at one Gaussian offset, added to
     * all three axes, from the head. The horizontal view direction turns 45 degrees right, then 11.25 degrees left
     * after each ring, and the j-th particle of a ring moves 0.08 * j along it.
     */
    static List<DirectedParticle> dragonBreath(final Position3f view, final Position3f head, final DoubleSupplier gaussian) {
        final float length = (float) Math.sqrt(view.x() * view.x() + view.y() * view.y() + view.z() * view.z());
        final Position3f direction = length < 1.0E-4F ? new Position3f(0F, 0F, 0F) : new Position3f(view.x() / length, view.y() / length, view.z() / length);
        final float x = direction.x() * DIAGONAL;
        final float z = direction.z() * DIAGONAL;
        float a = x - z;
        float b = x + z;
        final float velocityY = direction.y() * -0.6F;
        final List<DirectedParticle> particles = new ArrayList<>(DRAGON_BREATH_RINGS * DRAGON_BREATH_RING_PARTICLES);
        for (int ring = 0; ring < DRAGON_BREATH_RINGS; ring++) {
            final float offset = (float) gaussian.getAsDouble() * 0.5F;
            final Position3f position = new Position3f(head.x() + offset, head.y() + offset, head.z() + offset);
            for (int j = 0; j < DRAGON_BREATH_RING_PARTICLES; j++) {
                particles.add(new DirectedParticle(position, new Position3f(a * 0.08F * j, velocityY, b * 0.08F * j)));
            }
            final float nextA = a * BREATH_RING_COS + b * BREATH_RING_SIN;
            b = b * BREATH_RING_COS - a * BREATH_RING_SIN;
            a = nextA;
        }
        return particles;
    }

    /** Approximates the native head attach point at 85 percent of the actor's box height. */
    private static Position3f headPosition(final Entity entity) {
        final Position3f feet = entity.position().subtract(0F, entity.eyeOffset(), 0F);
        return new Position3f(feet.x(), feet.y() + actorBoxDimension(entity, ActorDataIds.RESERVED_054, 0F) * 0.85F, feet.z());
    }

    static EntityEvent javaEntityEvent(final ActorEvent event, final EntityTypes26_3 javaEntityType) {
        return switch (event) {
            case TAMING_FAILED -> EntityEvent.TAMING_FAILED;
            case TAMING_SUCCEEDED -> EntityEvent.TAMING_SUCCEEDED;
            case SHAKE_WETNESS -> EntityEvent.SHAKE_WETNESS;
            case EAT_GRASS -> EntityEvent.EAT_GRASS;
            case ZOMBIE_CONVERTING -> EntityEvent.ZOMBIE_CONVERTING;
            case START_OFFER_FLOWER -> EntityEvent.OFFER_FLOWER;
            case STOP_OFFER_FLOWER -> EntityEvent.STOP_OFFER_FLOWER;
            case LOVE_HEARTS -> javaEntityType.is(EntityTypes26_3.VILLAGER) ? EntityEvent.LOVE_HEARTS : EntityEvent.IN_LOVE_HEARTS;
            case VILLAGER_ANGRY -> EntityEvent.VILLAGER_ANGRY;
            case VILLAGER_HAPPY -> EntityEvent.VILLAGER_HAPPY;
            case WITCH_HAT_MAGIC -> EntityEvent.WITCH_HAT_MAGIC;
            case FIREWORKS_EXPLODE -> EntityEvent.FIREWORKS_EXPLODE;
            case SILVERFISH_MERGE_ANIM -> EntityEvent.SILVERFISH_MERGE_ANIM;
            case GUARDIAN_ATTACK_SOUND -> EntityEvent.GUARDIAN_ATTACK_SOUND;
            case AIR_SUPPLY -> EntityEvent.DROWN_PARTICLES;
            case SHAKE -> EntityEvent.SHAKE;
            case INSTANT_DEATH -> EntityEvent.POOF;
            case TALISMAN_ACTIVATE -> EntityEvent.PROTECTED_FROM_DEATH;
            case TREASURE_HUNT -> EntityEvent.DOLPHIN_LOOKING_FOR_TREASURE;
            case VIBRATION_DETECTED -> EntityEvent.TENDRILS_SHIVER;
            case START_ATTACKING -> EntityEvent.START_ATTACKING;
            case SHAKE_WETNESS_STOP -> EntityEvent.CANCEL_SHAKE_WETNESS;
            default -> null;
        };
    }

    private EntityPackets() {
    }

    /**
     * Bedrock carries a falling block's block runtime ID in its VARIANT field; Java reads the block state from the
     * spawn data. An unknown ID keeps Java's default block.
     */
    static int fallingBlockState(final EntityData[] entityData, final IntUnaryOperator javaBlockState) {
        for (final EntityData field : entityData) {
            if (field.id() == ActorDataIds.VARIANT.getValue() && field.value() instanceof Number variant) {
                return Math.max(javaBlockState.applyAsInt(variant.intValue()), 0);
            }
        }
        return 0;
    }

    record SquidInk(String particle, String soundEvent, int count) {
    }

    record DirectedParticle(Position3f position, Position3f velocity) {
    }

}
