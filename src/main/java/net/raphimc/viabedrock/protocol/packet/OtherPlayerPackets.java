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

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.minecraft.GameProfile;
import com.viaversion.viaversion.api.minecraft.Vector3d;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.MovementCorrectionTiming;
import net.raphimc.viabedrock.api.model.PlayerCorrection;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.util.BitSets;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.StringUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PositionMode;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerLocationPacketType;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.PlayerInfoUpdateAction;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.EntityLink;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.PassengerOfBlocks;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.provider.SkinProvider;
import net.raphimc.viabedrock.protocol.provider.EmoteProvider;
import net.raphimc.viabedrock.protocol.rewriter.GameTypeRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerListStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerWaypointTracker;
import net.raphimc.viabedrock.protocol.storage.ScoreboardTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.UUID;
import java.util.logging.Level;

public final class OtherPlayerPackets {

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.LOCATOR_BAR, null, wrapper -> {
            wrapper.cancel();
            wrapper.user().get(PlayerWaypointTracker.class).applyLocatorUpdates(wrapper.read(BedrockTypes.LOCATOR_BAR));
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_LOCATION, null, wrapper -> {
            wrapper.cancel();
            final PlayerLocation location = readPlayerLocation(wrapper);
            if (location == null) {
                return;
            }
            final var player = wrapper.user().get(PlayerListStorage.class).getPlayer(location.uniqueId());
            if (player == null) {
                return;
            }

            final PlayerWaypointTracker waypoints = wrapper.user().get(PlayerWaypointTracker.class);
            if (location.position() != null) {
                waypoints.update(player.key(), location.uniqueId(), location.position());
            } else {
                waypoints.remove(player.key());
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.ADD_PLAYER, ClientboundPackets26_3.ADD_ENTITY, wrapper -> {
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final UUID uuid = wrapper.read(BedrockTypes.UUID); // uuid
            final String username = wrapper.read(BedrockTypes.STRING); // username
            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final String platformOnlineId = wrapper.read(BedrockTypes.STRING); // platform online id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f motion = wrapper.read(BedrockTypes.POSITION_3F); // motion
            final Position3f rotation = wrapper.read(BedrockTypes.POSITION_3F); // rotation
            final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // held item
            final GameType gameType = GameType.getByValue(wrapper.read(BedrockTypes.VAR_INT), GameType.Undefined); // game type
            final EntityData[] entityData = wrapper.read(BedrockTypes.ENTITY_DATA_ARRAY); // entity data
            final EntityProperties entityProperties = wrapper.read(BedrockTypes.ENTITY_PROPERTIES); // entity properties
            final PlayerAbilities abilities = wrapper.read(BedrockTypes.PLAYER_ABILITIES); // abilities
            final EntityLink[] links = wrapper.read(BedrockTypes.ENTITY_LINK_ARRAY); // entity links
            final PassengerOfBlocks seat = wrapper.read(BedrockTypes.OPTIONAL_PASSENGER_OF_BLOCKS); // passenger of blocks
            final String deviceId = wrapper.read(BedrockTypes.STRING); // device id
            final int buildPlatform = wrapper.read(BedrockTypes.INT_LE); // build platform

            final PlayerListStorage playerList = wrapper.user().get(PlayerListStorage.class);
            final var listed = playerList.getPlayer(uuid);
            final String listedName = listed != null && listed.key() == abilities.entityUniqueId() ? StringUtil.cleanPlayerName(listed.value()) : "";
            final String name = listedName.isEmpty() ? StringUtil.cleanPlayerName(username) : listedName;
            String profileSource = name;
            if (profileSource.isEmpty()) {
                for (EntityData data : entityData) {
                    if (data.id() == ActorDataIds.NAME.getValue() && data.getValue() instanceof String tag) {
                        profileSource = StringUtil.cleanPlayerName(tag);
                        break;
                    }
                }
            }
            final String profileName = playerList.getOrCreateJavaProfileName(uuid, profileSource);
            final PlayerEntity entity = new PlayerEntity(wrapper.user(), entityRuntimeId, entityTracker.getNextJavaEntityId(), uuid, abilities);
            entity.setName(name);
            // AddPlayer supplies feet rather than MovePlayer's eye origin.
            entity.setJavaPosition(position);
            entity.setRotation(rotation);
            // AddPlayer does not seed the separate absolute/delta actor movement cache.
            entity.retainSpatialUpdate(Position3f.ZERO, Position3f.ZERO,
                    entity.lastReceivedMovementFlags(), entity.lastReceivedInterpolationTicks());
            final Position3f javaPosition;
            final Position3f velocity;
            if (seat != null) {
                // The native client seats the player right after creating it, which also stops its motion.
                PassengerOfBlockPackets.seat(entity, seat);
                javaPosition = entity.javaPosition();
                velocity = Position3f.ZERO;
            } else {
                javaPosition = position;
                velocity = motion;
            }
            entityTracker.addEntity(entity);
            playerList.setGameType(uuid, abilities.entityUniqueId(), gameType);
            wrapper.user().get(ScoreboardTracker.class).updatePlayerEntries(wrapper.user(), abilities.entityUniqueId());

            final boolean needsProfile = listed == null;
            final PacketWrapper playerInfoUpdate = PacketWrapper.create(ClientboundPackets26_3.PLAYER_INFO_UPDATE, wrapper.user());
            playerInfoUpdate.write(Types.PROFILE_ACTIONS_ENUM1_21_4, needsProfile
                    ? BitSets.create(8, PlayerInfoUpdateAction.ADD_PLAYER, PlayerInfoUpdateAction.UPDATE_GAME_MODE)
                    : BitSets.create(8, PlayerInfoUpdateAction.UPDATE_GAME_MODE));
            playerInfoUpdate.write(Types.VAR_INT, 1); // length
            playerInfoUpdate.write(Types.UUID, uuid); // uuid
            if (needsProfile) {
                playerInfoUpdate.write(Types.STRING, profileName); // username
                playerInfoUpdate.write(Types.PROFILE_PROPERTY_ARRAY, new GameProfile.Property[]{
                    new GameProfile.Property("platform_online_id", platformOnlineId),
                    new GameProfile.Property("device_id", deviceId),
                    new GameProfile.Property("device_os", Integer.toString(buildPlatform))
                }); // properties
            }
            playerInfoUpdate.write(Types.VAR_INT, GameTypeRewriter.getEffectiveGameMode(gameType, gameSession.getLevelGameType()).ordinal()); // game mode
            playerInfoUpdate.send(BedrockProtocol.class);

            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.UUID, uuid); // uuid
            wrapper.write(Types.VAR_INT, EntityTypes26_3.PLAYER.getId()); // type id
            wrapper.write(Types.DOUBLE, (double) javaPosition.x()); // x
            wrapper.write(Types.DOUBLE, (double) javaPosition.y()); // y
            wrapper.write(Types.DOUBLE, (double) javaPosition.z()); // z
            wrapper.write(Types.LOW_PRECISION_VECTOR, new Vector3d(velocity.x(), velocity.y(), velocity.z())); // velocity
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.rotation().x())); // pitch
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.rotation().y())); // yaw
            wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.rotation().z())); // head yaw
            wrapper.write(Types.VAR_INT, 0); // data
            wrapper.send(BedrockProtocol.class);
            wrapper.cancel();
            entityTracker.entitySpawned(entity);

            final PacketWrapper setEquipment = PacketWrapper.create(ClientboundPackets26_3.SET_EQUIPMENT, wrapper.user());
            setEquipment.write(Types.VAR_INT, entity.javaId()); // entity id
            setEquipment.write(Types.BYTE, (byte) EquipmentSlot.MAINHAND.ordinal()); // slot
            setEquipment.write(VersionedTypes.V26_3.item, itemRewriter.javaItem(item)); // item
            setEquipment.send(BedrockProtocol.class);

            entity.sendInitialEntityData();
            entity.sendAttribute("minecraft:health");
            entity.updateEntityData(entityData, entityProperties);
            for (EntityLink link : links) {
                entityTracker.applyEntityLink(link);
            }
            InteractionPackets.sendPassengerUpdates(wrapper, entityTracker);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.MOVE_PLAYER, ClientboundPackets26_3.ENTITY_POSITION_SYNC, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            final long entityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // entity runtime id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final Position3f rotation = wrapper.read(BedrockTypes.POSITION_3F); // rotation
            final PositionMode mode = PositionMode.getByValue(wrapper.read(Types.BYTE), PositionMode.OnlyHeadRot); // mode
            final boolean onGround = wrapper.read(Types.BOOLEAN); // on ground
            final long ridingEntityRuntimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // riding entity runtime id
            if (wrapper.read(Types.BOOLEAN) && mode == PositionMode.Teleport) {
                wrapper.read(BedrockTypes.INT_LE); // teleportation cause
                wrapper.read(BedrockTypes.INT_LE); // entity type
            }
            final long tick = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG); // tick

            final Entity entity = entityTracker.getEntityByRid(entityRuntimeId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }
            if (!entity.javaType().isOrHasParent(EntityTypes26_3.PLAYER)) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received move player packet for non-player entity: " + entity.javaType());
                wrapper.cancel();
                return;
            }
            if (mode == PositionMode.OnlyHeadRot) {
                entity.setRotation(new Position3f(rotation.x(), entity.rotation().y(), entity.rotation().z()));
                entity.sendRemotePlayerMovement(mode.getValue(), ridingEntityRuntimeId != 0
                        && entityTracker.getEntityByRid(ridingEntityRuntimeId) != null, (short) (onGround ? 1 : 0), 0, position, rotation);
                wrapper.setPacketType(ClientboundPackets26_3.MOVE_ENTITY_ROT);
                wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
                wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground
                wrapper.write(Types.BYTE, MathUtil.float2Byte(entity.rotation().y())); // yaw
                wrapper.write(Types.BYTE, MathUtil.float2Byte(rotation.x())); // pitch
                return;
            }

            if (mode == PositionMode.Teleport && ridingEntityRuntimeId == 0 && entity instanceof ClientPlayerEntity clientPlayer
                    && replaysNearTeleport(wrapper, clientPlayer, position, tick)) {
                clientPlayer.setRotation(rotation);
                final PlayerPredictionStorage predictions = wrapper.user().get(PlayerPredictionStorage.class);
                final MovementCorrectionTiming timing = new MovementCorrectionTiming(tick, predictions.inputTick(),
                        predictions.inputFrame(), predictions.oldestInputTick(), predictions.clientFrame(tick + 1));
                wrapper.setPacketType(ClientboundPackets26_3.PLAYER_POSITION);
                clientPlayer.writePlayerPositionPacketToClient(wrapper, Relative.NONE, false, Position3f.ZERO, position);
                final PacketWrapper state = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                state.write(Types.STRING, PlayerCorrection.CHANNEL);
                state.write(PlayerCorrection.TYPE, PlayerCorrection.teleport(clientPlayer.javaId(), clientPlayer.javaUuid(),
                        clientPlayer.nativeActorSnapshot().lifetime(), wrapper.get(Types.VAR_INT, 0), timing, position, clientPlayer.eyeOffset(),
                        onGround));
                state.send(BedrockProtocol.class);
                predictions.discardPending();
                return;
            }

            entity.setPosition(position);
            entity.setRotation(rotation);
            entity.setOnGround(onGround);
            if (entity instanceof PlayerEntity && !(entity instanceof ClientPlayerEntity) && (mode == PositionMode.Teleport || mode == PositionMode.Respawn)
                    && (ridingEntityRuntimeId == 0 || entityTracker.getEntityByRid(ridingEntityRuntimeId) == null)) {
                entity.clearSpatialInterpolation();
            }

            if ((mode == PositionMode.Teleport || mode == PositionMode.Respawn) && entity instanceof ClientPlayerEntity clientPlayer) {
                wrapper.setPacketType(ClientboundPackets26_3.PLAYER_POSITION);
                clientPlayer.writePlayerPositionPacketToClient(wrapper, Relative.NONE, mode == PositionMode.Respawn);
                return;
            }

            entity.sendRemotePlayerMovement(mode.getValue(), ridingEntityRuntimeId != 0
                    && entityTracker.getEntityByRid(ridingEntityRuntimeId) != null, (short) (onGround ? 1 : 0), 3);
            wrapper.write(Types.VAR_INT, entity.javaId()); // entity id
            wrapper.write(Types.VAR_INT, 1); // Stepped
            wrapper.write(Types.VAR_INT, 1); // 1 step
            wrapper.write(Types.DOUBLE, (double) position.x()); // x
            wrapper.write(Types.DOUBLE, (double) position.y() - entity.eyeOffset()); // y
            wrapper.write(Types.DOUBLE, (double) position.z()); // z
            wrapper.write(Types.VAR_INT, 3); // INTERPOLATION_STEP_TICKS
            wrapper.write(Types.FLOAT, rotation.y()); // yaw
            wrapper.write(Types.FLOAT, rotation.x()); // pitch
            wrapper.write(Types.BOOLEAN, entity.isOnGround()); // on ground

            PacketFactory.sendJavaRotateHead(wrapper.user(), entity);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_SKIN, null, wrapper -> {
            wrapper.cancel();
            final UUID uuid = wrapper.read(BedrockTypes.UUID); // uuid
            final SkinData skin = wrapper.read(BedrockTypes.SKIN); // skin
            wrapper.read(BedrockTypes.STRING); // new skin name
            wrapper.read(BedrockTypes.STRING); // old skin name

            Via.getManager().getProviders().get(SkinProvider.class).setSkin(wrapper.user(), uuid, skin);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.EMOTE, null, wrapper -> {
            wrapper.cancel();
            final var emote = wrapper.read(BedrockTypes.EMOTE);
            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(emote.runtimeId());
            if (!(entity instanceof PlayerEntity) || Long.compareUnsigned(emote.lengthTicks(), 12000) > 0) {
                return;
            }
            Via.getManager().getProviders().get(EmoteProvider.class).play(wrapper.user(), entity.javaUuid(), emote.emoteId(), emote.lengthTicks(), emote.flags());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.EMOTE_LIST, null, wrapper -> {
            wrapper.cancel();
            final long runtimeId = wrapper.read(BedrockTypes.UNSIGNED_VAR_LONG);
            final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
            if (count < 0 || count > 256) {
                return;
            }
            final UUID[] emotes = new UUID[count];
            for (int i = 0; i < count; i++) {
                emotes[i] = wrapper.read(BedrockTypes.UUID);
            }
            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByRid(runtimeId);
            if (!(entity instanceof PlayerEntity)) {
                return;
            }
            Via.getManager().getProviders().get(EmoteProvider.class).setAvailable(wrapper.user(), entity.javaUuid(), emotes);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.UPDATE_ABILITIES, ClientboundPackets26_3.PLAYER_ABILITIES, wrapper -> {
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
            final PlayerAbilities abilities = wrapper.read(BedrockTypes.PLAYER_ABILITIES); // abilities
            final Entity entity = entityTracker.getEntityByUid(abilities.entityUniqueId());
            if (entity instanceof ClientPlayerEntity clientPlayer) {
                clientPlayer.setAbilities(abilities, wrapper);
            } else if (entity instanceof PlayerEntity player) {
                player.setAbilities(abilities);
                wrapper.cancel();
            } else {
                wrapper.cancel();
            }
        });
    }

    /**
     * Native receiver 0x1410ca380 queues a mode-2 MovePlayer below 16 blocks into retained history.
     * Exactly 16 or more, mode 1 and missing history reset or bypass it instead.
     */
    static boolean replaysNearTeleport(final PacketWrapper wrapper, final ClientPlayerEntity player, final Position3f target, final long tick) {
        final PlayerPredictionStorage predictions = wrapper.user().get(PlayerPredictionStorage.class);
        if (predictions == null || predictions.inputFrame() < 0 || !predictions.acceptsCorrectionTick(tick)
                || !wrapper.user().get(ChannelStorage.class).hasChannel(PlayerCorrection.CHANNEL)) {
            return false;
        }
        return nearTeleport(player.position(), target);
    }

    static boolean nearTeleport(final Position3f current, final Position3f target) {
        final float x = target.x() - current.x();
        final float y = target.y() - current.y();
        final float z = target.z() - current.z();
        return (float) Math.sqrt((x * x + y * y) + z * z) < 16F;
    }

    static PlayerLocation readPlayerLocation(final PacketWrapper wrapper) {
        final long uniqueId = wrapper.read(BedrockTypes.VAR_LONG); // target actor unique id
        final int variant = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
        final PlayerLocationPacketType type = PlayerLocationPacketType.getByValue(wrapper.read(BedrockTypes.VAR_INT));
        if (type == null || variant != type.getValue()) {
            return null;
        }
        return new PlayerLocation(uniqueId, type == PlayerLocationPacketType.PLAYER_LOCATION_COORDINATES
            ? wrapper.read(BedrockTypes.POSITION_3F) : null);
    }

    private OtherPlayerPackets() {
    }

    record PlayerLocation(long uniqueId, Position3f position) {
    }

}
