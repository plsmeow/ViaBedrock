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
import com.viaversion.viaversion.api.minecraft.GlobalBlockPosition;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Pair;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.util.EnumUtil;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ActorSwingPacketFactory;
import net.raphimc.viabedrock.protocol.data.generated.java.Attributes;
import net.raphimc.viabedrock.protocol.PlayerActionPacketFactory;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.*;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.model.EntityAttribute;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.api.model.PlayerInputPermissions;
import net.raphimc.viabedrock.api.model.PlayerMiningInput;
import net.raphimc.viabedrock.api.model.FlightMovementContext;
import net.raphimc.viabedrock.api.model.LastDeathLocation;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.rewriter.GameTypeRewriter;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.CommandsStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerInputStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerListStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerModeStorage;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

public class ClientPlayerEntity extends PlayerEntity {

    private static final float SPRINT_SPEED_BOOST = 0.3F;
    private static final double BEDROCK_ATTACK_SPEED = 20D;
    private static final double JAVA_ATTACK_SPEED = 4D;
    private static final double GEYSER_COOLDOWN_STEPS = 16D;

    private final AtomicInteger teleportId = new AtomicInteger(1);
    private final GameSessionStorage gameSession;

    // Initial spawn and respawning
    private boolean initiallySpawned;
    private LastDeathLocation lastDeathLocation = LastDeathLocation.NONE;
    private DimensionChangeInfo dimensionChangeInfo;
    private boolean showingCredits;
    private boolean wasInsideUnloadedChunk;

    // Position syncing
    private int pendingTeleportId;
    private int authoritativeTeleportId;
    private boolean waitingForPositionSync;
    private boolean serverSideTeleportConfirmed;

    // Server Authoritative Movement
    private Position3f prevPosition;
    private boolean prevOnGround;
    private final Set<PlayerAuthInputData> authInputData = EnumSet.noneOf(PlayerAuthInputData.class);
    private final List<AuthInputBlockAction> authInputBlockActions = new ArrayList<>();
    private final FoodUseFeed foodUseFeed = new FoodUseFeed();
    private final List<AuthInputBlockAction> nextAuthInputBlockActions = new ArrayList<>();
    private ItemStackRequestInfo authInputItemStackRequest;
    private BedrockInventoryTransaction authInputItemInteraction;
    private final Deque<BedrockInventoryTransaction> pendingFlightItemUses = new ArrayDeque<>();
    private Set<InputFlag> inputFlags = EnumSet.noneOf(InputFlag.class);
    private Set<InputFlag> prevInputFlags = EnumSet.noneOf(InputFlag.class);
    private boolean horizontalCollision;
    private boolean sneaking;
    private boolean bedrockSneaking;
    private InteractionHand shieldBlockingHand;
    private boolean sprinting;
    private boolean gliding;

    // Riding
    private boolean requestedDismount = false;
    private long predictedVehicleRuntimeId = -1;
    private Position3f previousVehiclePosition;
    private boolean paddlingLeft;
    private boolean paddlingRight;

    // Misc data
    private GameType gameType;
    private GameMode javaGameMode;
    private boolean cancelNextSwingPacket;
    private boolean flightLegacyFriction;
    private BlockBreakingInfo blockBreakingInfo;
    private BlockBreakingInfo blockBreakingAfterClose;
    private BlockBreakingInfo completedBlockBreaking;
    private boolean nativeMiningInput;
    private boolean closingCompletedBlockBreak;
    private double javaAttackSpeed = BEDROCK_ATTACK_SPEED;
    private int geyserCooldownProgress = -1;
    private int geyserCooldownSample;
    private long geyserCooldownSampleTime;

    public ClientPlayerEntity(final UserConnection user, final long runtimeId, final UUID javaUuid, final PlayerAbilities abilities) {
        super(user, runtimeId, 1, javaUuid, abilities);
        this.attributes.put("minecraft:movement", new EntityAttribute("minecraft:movement", 0.7F, 0F, Float.MAX_VALUE));
        this.attributes.put("minecraft:player.hunger", new EntityAttribute("minecraft:player.hunger", 20F, 0F, 20F));
        this.attributes.put("minecraft:player.saturation", new EntityAttribute("minecraft:player.saturation", 5F, 0F, 20F));
        this.attributes.put("minecraft:player.experience", new EntityAttribute("minecraft:player.experience", 0F, 0F, 1F));
        this.attributes.put("minecraft:player.level", new EntityAttribute("minecraft:player.level", 0F, 0F, 24791F));

        this.gameSession = user.get(GameSessionStorage.class);
    }

    public void sendStepHeight() {
        // Native 1.26.51 player initialization sets MaxAutoStepComponent to 9/16.
        // This is client simulation state, not a Bedrock network attribute.
        final PacketWrapper attributes = PacketWrapper.create(ClientboundPackets26_3.UPDATE_ATTRIBUTES, this.user);
        attributes.write(Types.VAR_INT, this.javaId); // entity id
        attributes.write(Types.VAR_INT, 1); // attribute count
        attributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.STEP_HEIGHT)); // attribute id
        attributes.write(Types.DOUBLE, 0.5625D); // base value
        attributes.write(Types.VAR_INT, 0); // modifier count
        attributes.send(BedrockProtocol.class);
    }

    /** Java does not derive these attributes from translated Bedrock abilities. */
    public void sendInteractionRanges() {
        final PacketWrapper attributes = PacketWrapper.create(ClientboundPackets26_3.UPDATE_ATTRIBUTES, this.user);
        attributes.write(Types.VAR_INT, this.javaId); // entity id
        attributes.write(Types.VAR_INT, 2); // attribute count
        attributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.BLOCK_INTERACTION_RANGE));
        attributes.write(Types.DOUBLE, (double) 5.7F);
        attributes.write(Types.VAR_INT, 0); // modifier count
        attributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.ENTITY_INTERACTION_RANGE));
        attributes.write(Types.DOUBLE, GameTypeRewriter.isCreativeMode(this.gameType, this.gameSession.getLevelGameType()) ? (double) 5.7F : 3D);
        attributes.write(Types.VAR_INT, 0); // modifier count
        attributes.send(BedrockProtocol.class);
    }

    @Override
    public void tick() {
        super.tick();

        this.prevPosition = this.position;
        this.prevOnGround = this.onGround;
        this.prevInputFlags = this.inputFlags;

        if (this.mountRuntimeId != -1 && this.sneaking && !this.requestedDismount
                && this.user.get(PlayerInputStorage.class).permissions().allows(PlayerInputPermissions.Control.DISMOUNT)) {
            PlayerActionPacketFactory.sendBedrockDismount(this.user, this.mountRuntimeId);
            this.requestedDismount = true;
        }
    }

    public void updateGeyserAttackCooldown(final int progress) {
        if (progress == -1) {
            this.geyserCooldownProgress = -1;
            return;
        }
        if (progress == this.geyserCooldownProgress) {
            return;
        }

        final long now = System.nanoTime();
        if (this.geyserCooldownProgress == -1 || progress < this.geyserCooldownProgress) {
            if (this.geyserCooldownSampleTime == 0L) {
                this.javaAttackSpeed = JAVA_ATTACK_SPEED;
                this.sendJavaAttackSpeed();
            }
            this.geyserCooldownSample = progress;
            this.geyserCooldownSampleTime = now;
        } else {
            final int steps = progress - this.geyserCooldownSample;
            final long elapsed = now - this.geyserCooldownSampleTime;
            if (steps >= 4 && elapsed >= 50_000_000L) {
                final double speedPerStep = 1_000_000_000D / (GEYSER_COOLDOWN_STEPS * elapsed);
                final double speed = Math.min(BEDROCK_ATTACK_SPEED, steps * speedPerStep);
                if (Math.abs(this.javaAttackSpeed - speed) > Math.max(0.25D, speedPerStep)) {
                    this.javaAttackSpeed = speed;
                    this.sendJavaAttackSpeed();
                }
            }
        }
        this.geyserCooldownProgress = progress;
    }

    public void sendJavaAttackSpeed() {
        final PacketWrapper attributes = PacketWrapper.create(ClientboundPackets26_3.UPDATE_ATTRIBUTES, this.user);
        attributes.write(Types.VAR_INT, this.javaId());
        attributes.write(Types.VAR_INT, 1);
        attributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.ATTACK_SPEED));
        attributes.write(Types.DOUBLE, this.javaAttackSpeed);
        attributes.write(Types.VAR_INT, 0);
        attributes.send(BedrockProtocol.class);
    }

    public void sendPlayerPositionPacketToClient(final Set<Relative> relatives) {
        final PacketWrapper playerPosition = PacketWrapper.create(ClientboundPackets26_3.PLAYER_POSITION, this.user);
        this.writePlayerPositionPacketToClient(playerPosition, relatives, true);
        playerPosition.send(BedrockProtocol.class);
    }

    public void writePlayerPositionPacketToClient(final PacketWrapper wrapper, final Set<Relative> relatives, final boolean fakeTeleport) {
        this.writePlayerPositionPacketToClient(wrapper, relatives, fakeTeleport, Position3f.ZERO);
    }

    public void writePlayerPositionPacketToClient(final PacketWrapper wrapper, final Set<Relative> relatives,
                                                  final boolean fakeTeleport, final Position3f velocity) {
        this.writePlayerPositionPacketToClient(wrapper, relatives, fakeTeleport, velocity, this.position);
    }

    public void writePlayerPositionPacketToClient(final PacketWrapper wrapper, final Set<Relative> relatives,
                                                  final boolean fakeTeleport, final Position3f velocity, final Position3f position) {
        this.serverSideTeleportConfirmed = false;
        this.pendingTeleportId = this.teleportId.getAndIncrement() * (fakeTeleport ? -1 : 1);
        if (!fakeTeleport) {
            this.authoritativeTeleportId = this.pendingTeleportId;
        }

        wrapper.write(Types.VAR_INT, this.pendingTeleportId); // teleport id
        wrapper.write(Types.DOUBLE, relatives.contains(Relative.X) ? 0D : (double) position.x()); // x
        wrapper.write(Types.DOUBLE, relatives.contains(Relative.Y) ? 0D : (double) (position.y() - this.eyeOffset())); // y
        wrapper.write(Types.DOUBLE, relatives.contains(Relative.Z) ? 0D : (double) position.z()); // z
        wrapper.write(Types.DOUBLE, (double) velocity.x()); // velocity x
        wrapper.write(Types.DOUBLE, (double) velocity.y()); // velocity y
        wrapper.write(Types.DOUBLE, (double) velocity.z()); // velocity z
        wrapper.write(Types.FLOAT, relatives.contains(Relative.Y_ROT) ? 0F : this.rotation.y()); // yaw
        wrapper.write(Types.FLOAT, relatives.contains(Relative.X_ROT) ? 0F : this.rotation.x()); // pitch
        wrapper.write(Types.INT, EnumUtil.getIntBitmaskFromEnumSet(relatives, Relative::ordinal)); // flags
    }

    public void sendPlayerActionPacketToServer(final PlayerActionType action) {
        this.sendPlayerActionPacketToServer(action, 0);
    }

    public void sendPlayerActionPacketToServer(final PlayerActionType action, final int direction) {
        this.sendPlayerActionPacketToServer(action, new BlockPosition(0, 0, 0), direction);
    }

    public void sendPlayerActionPacketToServer(final PlayerActionType action, final BlockPosition blockPosition, final int direction) {
        final PacketWrapper playerAction = PacketWrapper.create(ServerboundBedrockPackets.PLAYER_ACTION, this.user);
        playerAction.write(BedrockTypes.UNSIGNED_VAR_LONG, this.runtimeId); // entity runtime id
        playerAction.write(BedrockTypes.VAR_INT, action.getValue()); // action
        playerAction.write(BedrockTypes.BLOCK_POSITION, blockPosition); // block position
        playerAction.write(BedrockTypes.BLOCK_POSITION, new BlockPosition(0, 0, 0)); // result position
        playerAction.write(BedrockTypes.VAR_INT, direction); // facing
        playerAction.sendToServer(BedrockProtocol.class);
    }

    public void sendSwingPacketToServer() {
        ActorSwingPacketFactory.sendSwing(this.user, this.runtimeId, ActorSwingSource.Attack, HandSlot.Mainhand);
    }

    /** Apply a matching completed frame through the same admission gates as Java movement. */
    public boolean updatePredictionPosition(final Position3f javaPosition) {
        final Position3f newPosition = javaPosition.add(0F, this.eyeOffset(), 0F);
        if (!this.preMove(newPosition, null, this.onGround, false)) {
            return false;
        }
        this.position = newPosition;
        return true;
    }

    public void updatePlayerPosition(final short flags) {
        final boolean newOnGround = (flags & MovePlayerFlag.ON_GROUND.getBit()) != 0;

        if (!this.preMove(null, null, newOnGround)) {
            return;
        }

        this.onGround = newOnGround;
        this.horizontalCollision = (flags & MovePlayerFlag.HORIZONTAL_COLLISION.getBit()) != 0;
    }

    public void updatePlayerPosition(final double x, final double y, final double z, final short flags) {
        final Position3f newPosition = new Position3f((float) x, (float) y + this.eyeOffset(), (float) z);
        final boolean newOnGround = (flags & MovePlayerFlag.ON_GROUND.getBit()) != 0;

        if (!this.preMove(newPosition, null, newOnGround)) {
            return;
        }

        this.position = newPosition;
        this.onGround = newOnGround;
        this.horizontalCollision = (flags & MovePlayerFlag.HORIZONTAL_COLLISION.getBit()) != 0;
    }

    public void updatePlayerPosition(final double x, final double y, final double z, final float yaw, final float pitch, final short flags) {
        final Position3f newPosition = new Position3f((float) x, (float) y + this.eyeOffset(), (float) z);
        final Position3f newRotation = new Position3f(pitch, yaw, yaw);
        final boolean newOnGround = (flags & MovePlayerFlag.ON_GROUND.getBit()) != 0;

        if (!this.preMove(newPosition, newRotation, newOnGround)) {
            return;
        }

        this.position = newPosition;
        this.rotation = newRotation;
        this.onGround = newOnGround;
        this.horizontalCollision = (flags & MovePlayerFlag.HORIZONTAL_COLLISION.getBit()) != 0;
    }

    public void updatePlayerPosition(final float yaw, final float pitch, final short flags) {
        final Position3f newRotation = new Position3f(pitch, yaw, yaw);
        final boolean newOnGround = (flags & MovePlayerFlag.ON_GROUND.getBit()) != 0;

        if (!this.preMove(null, newRotation, newOnGround)) {
            return;
        }

        this.rotation = newRotation;
        this.onGround = newOnGround;
        this.horizontalCollision = (flags & MovePlayerFlag.HORIZONTAL_COLLISION.getBit()) != 0;
    }

    /** Completed mount physics cannot release the player's existing position synchronization wait. */
    public boolean canReportVehiclePrediction() {
        return !this.waitingForPositionSync && !this.wasInsideUnloadedChunk;
    }

    public void confirmTeleport(final int teleportId) {
        if (teleportId == 0) {
            return;
        }
        if (this.pendingTeleportId == teleportId) {
            this.pendingTeleportId = 0;
            this.waitingForPositionSync = false;
            if (teleportId > 0) {
                this.serverSideTeleportConfirmed = true;
            }
        }
        if (teleportId > 0 && this.authoritativeTeleportId == teleportId) {
            this.authoritativeTeleportId = 0;
            if (!this.initiallySpawned) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received teleport confirm for teleport id " + teleportId + " but player is not spawned yet");
            }
            this.authInputData.add(PlayerAuthInputData.HandledTeleport);
        }
    }

    public Position3f prevPosition() {
        return this.prevPosition;
    }

    public boolean prevOnGround() {
        return this.prevOnGround;
    }

    public Set<PlayerAuthInputData> authInputData() {
        return this.authInputData;
    }

    public void addAuthInputData(final PlayerAuthInputData data) {
        this.authInputData.add(data);
    }

    public void addAuthInputData(final PlayerAuthInputData... data) {
        this.authInputData.addAll(Arrays.asList(data));
    }

    /** Keeps only the input that a tick without PlayerAuthInput still owes the next sent tick. */
    public void discardUnsentAuthInput() {
        // A transition describes the tick that produced it. The first input after respawn must not
        // replay death-time pairs such as StartSprinting and StopSprinting. The teleport
        // acknowledgement and queued block actions still need delivery.
        this.authInputData.retainAll(EnumSet.of(PlayerAuthInputData.HandledTeleport, PlayerAuthInputData.PerformBlockActions));
    }

    public List<AuthInputBlockAction> authInputBlockActions() {
        return this.authInputBlockActions;
    }

    public void addAuthInputBlockAction(final AuthInputBlockAction blockAction) {
        this.authInputData.add(PlayerAuthInputData.PerformBlockActions);
        this.authInputBlockActions.add(blockAction);
    }

    public void addNextAuthInputBlockAction(final AuthInputBlockAction blockAction) {
        this.nextAuthInputBlockActions.add(blockAction);
    }

    public boolean hasNativeMiningInput() {
        final ChannelStorage channels = this.user.get(ChannelStorage.class);
        return this.nativeMiningInput && this.javaGameMode == GameMode.SURVIVAL && this.gameSession != null
                && this.gameSession.isBlockBreakingServerAuthoritative() && channels != null
                && channels.hasChannel(PlayerInputPermissions.CHANNEL);
    }

    public void retainCompletedBlockBreaking(final BlockBreakingInfo completed) {
        this.completedBlockBreaking = completed;
    }

    public boolean continueCompletedBlockBreaking(final BlockBreakingInfo next) {
        if (!this.hasNativeMiningInput() || this.completedBlockBreaking == null) {
            return false;
        }
        this.completedBlockBreaking = null;
        this.setBlockBreakingInfo(next);
        this.addAuthInputBlockAction(new AuthInputBlockAction(PlayerActionType.ContinueDestroyBlock,
                next.position(), next.direction().ordinal()));
        return true;
    }

    public void applyMiningInput(final PlayerMiningInput input) {
        this.nativeMiningInput = true;
        if (!input.continuing() || !this.hasNativeMiningInput()) {
            this.cancelCompletedBlockBreaking();
        }
    }

    public void disableNativeMiningInput() {
        this.nativeMiningInput = false;
        this.cancelCompletedBlockBreaking();
    }

    public void cancelCompletedBlockBreaking() {
        if (this.completedBlockBreaking == null) {
            return;
        }
        final BlockBreakingInfo completed = this.completedBlockBreaking;
        this.completedBlockBreaking = null;
        this.addAuthInputBlockAction(new AuthInputBlockAction(PlayerActionType.AbortDestroyBlock,
                completed.position(), completed.direction().ordinal()));
        // A fresh Start arriving in this input must follow the completed gesture's Abort.
        this.closingCompletedBlockBreak = true;
    }

    public void discardCompletedBlockBreaking() {
        this.completedBlockBreaking = null;
    }

    public boolean isClosingCompletedBlockBreak() {
        return this.closingCompletedBlockBreak || this.nextAuthInputBlockActions.stream()
                .anyMatch(action -> action.action() == PlayerActionType.AbortDestroyBlock);
    }

    public void startBlockBreakingAfterClose(final BlockBreakingInfo breaking) {
        this.blockBreakingInfo = null;
        this.blockBreakingAfterClose = breaking;
    }

    public void updateBlockBreakingAfterClose(final BlockPosition position, final Direction direction) {
        if (this.blockBreakingAfterClose != null && this.blockBreakingAfterClose.position().equals(position)) {
            this.blockBreakingAfterClose = new BlockBreakingInfo(position, direction);
        }
    }

    public void completeAuthInputFrame() {
        this.authInputData.clear();
        this.authInputBlockActions.clear();
        this.setAuthInputItemInteraction(null);
        this.setAuthInputItemStackRequest(null);
        this.closingCompletedBlockBreak = false;
        for (final AuthInputBlockAction action : this.nextAuthInputBlockActions) {
            this.addAuthInputBlockAction(action);
            this.closingCompletedBlockBreak |= action.action() == PlayerActionType.AbortDestroyBlock;
        }
        this.nextAuthInputBlockActions.clear();
        if (!this.closingCompletedBlockBreak && this.blockBreakingAfterClose != null) {
            this.blockBreakingInfo = this.blockBreakingAfterClose;
            this.blockBreakingAfterClose = null;
            this.addAuthInputBlockAction(new AuthInputBlockAction(PlayerActionType.StartDestroyBlock,
                    this.blockBreakingInfo.position(), this.blockBreakingInfo.direction().ordinal()));
        }
    }

    @Override
    public void setPosition(final Position3f position) {
        super.setPosition(position);
        this.prevPosition = position;
        final PlayerPredictionStorage predictions = this.user.get(PlayerPredictionStorage.class);
        if (predictions != null) {
            predictions.discardPending();
        }
    }

    @Override
    public void setOnGround(final boolean onGround) {
        super.setOnGround(onGround);
        this.prevOnGround = onGround;
    }

    @Override
    public String name() {
        final PlayerListStorage playerList = this.user.get(PlayerListStorage.class);
        final Pair<Long, String> entry = playerList.getPlayer(this.javaUuid);
        if (entry != null) {
            return entry.value();
        }

        return this.name;
    }

    @Override
    public void setAbilities(final PlayerAbilities abilities) {
        final PacketWrapper playerAbilities = PacketWrapper.create(ClientboundPackets26_3.PLAYER_ABILITIES, this.user);
        this.setAbilities(abilities, playerAbilities);
        playerAbilities.send(BedrockProtocol.class);
    }

    public void setAbilities(final PlayerAbilities abilities, final PacketWrapper javaAbilities) {
        final PlayerAbilities prevAbilities = this.abilities;
        super.setAbilities(abilities);

        if (abilities.commandPermission() != prevAbilities.commandPermission()) {
            final CommandsStorage commandsStorage = this.user.get(CommandsStorage.class);
            if (commandsStorage != null) {
                commandsStorage.updateCommandTree();
            }
        }

        final PlayerPermissionLevel playerPermission = PlayerPermissionLevel.getByValue(abilities.playerPermission());
        if (playerPermission == PlayerPermissionLevel.Operator || (playerPermission == PlayerPermissionLevel.Custom && abilities.getBooleanValue(AbilitiesIndex.OperatorCommands))) {
            PacketFactory.sendJavaEntityEvent(this.user, this, EntityEvent.PERMISSION_LEVEL_OWNERS);
        } else {
            PacketFactory.sendJavaEntityEvent(this.user, this, EntityEvent.PERMISSION_LEVEL_ALL);
        }

        byte flags = 0;
        if (abilities.getBooleanValue(AbilitiesIndex.Invulnerable)) {
            flags |= AbilitiesFlag.INVULNERABLE.getBit();
        }
        if (abilities.getBooleanValue(AbilitiesIndex.Flying)) {
            flags |= AbilitiesFlag.FLYING.getBit();
        }
        if (abilities.getBooleanValue(AbilitiesIndex.MayFly)) {
            flags |= AbilitiesFlag.CAN_FLY.getBit();
        }
        if (abilities.getBooleanValue(AbilitiesIndex.Instabuild)) {
            flags |= AbilitiesFlag.INSTABUILD.getBit();
        }
        javaAbilities.write(Types.BYTE, flags); // flags
        javaAbilities.write(Types.FLOAT, abilities.getFloatValue(AbilitiesIndex.FlySpeed)); // fly speed
        javaAbilities.write(Types.FLOAT, abilities.getFloatValue(AbilitiesIndex.WalkSpeed)); // walk speed
        this.sendFlightMovementSnapshot();
    }

    public void sendFlightMovementSnapshot() {
        this.sendFlightMovementSnapshot(true);
    }

    private void sendFlightMovementSnapshot(final boolean sendMode) {
        if (sendMode) {
            final PlayerModeStorage modes = this.user.get(PlayerModeStorage.class);
            if (modes != null) {
                modes.send(this.user, false, 0);
            }
        }
        if (this.user.getProtocolInfo().getServerState() != State.PLAY
                || !this.user.get(EntityTracker.class).nativeActorsJoined()
                || !this.user.get(ChannelStorage.class).hasChannel(FlightMovementContext.CHANNEL)) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
        packet.write(Types.STRING, FlightMovementContext.CHANNEL);
        packet.write(FlightMovementContext.TYPE, new FlightMovementContext(this.javaId, this.gameType.getValue(),
                this.gameSession.getLevelGameType().getValue(), this.abilities.getFloatValue(AbilitiesIndex.VerticalFlySpeed), this.entityFlags().contains(ActorFlags.USES_LEGACY_FRICTION),
                this.flightModifier("minecraft:friction_modifier"), this.flightModifier("minecraft:air_drag_modifier")));
        packet.send(BedrockProtocol.class);
    }

    private float flightModifier(final String name) {
        final EntityAttribute attribute = this.attributes.get(name);
        return attribute != null ? attribute.computeClampedValue() : 1F;
    }

    @Override
    protected void finishEntityDataUpdate(final List<EntityData> javaEntityData) {
        super.finishEntityDataUpdate(javaEntityData);
        final boolean legacy = this.entityFlags().contains(ActorFlags.USES_LEGACY_FRICTION);
        if (legacy != this.flightLegacyFriction) {
            this.flightLegacyFriction = legacy;
            this.sendFlightMovementSnapshot();
        }
        final LastDeathLocation lastDeathLocation = LastDeathLocation.fromActorData(this.entityData.get(ActorDataIds.PLAYER_LAST_DEATH_POS),
                this.entityData.get(ActorDataIds.PLAYER_LAST_DEATH_DIMENSION), this.entityData.get(ActorDataIds.PLAYER_HAS_DIED));
        if (!lastDeathLocation.equals(this.lastDeathLocation)) {
            this.lastDeathLocation = lastDeathLocation;
            this.sendLastDeathLocation();
        }
    }

    /** Java respawn and login packets carry this location; recreating the player resets it. */
    public GlobalBlockPosition lastDeathLocation() {
        return this.lastDeathLocation.position();
    }

    private void sendLastDeathLocation() {
        final ChannelStorage channels = this.user.get(ChannelStorage.class);
        if (this.user.getProtocolInfo().getServerState() != State.PLAY || channels == null || !channels.hasChannel(LastDeathLocation.CHANNEL)) {
            return;
        }
        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user);
        payload.write(Types.STRING, LastDeathLocation.CHANNEL);
        payload.write(LastDeathLocation.TYPE, this.lastDeathLocation);
        payload.send(BedrockProtocol.class);
    }

    public boolean isInitiallySpawned() {
        return this.initiallySpawned;
    }

    public void setInitiallySpawned() {
        this.initiallySpawned = true;
    }

    public boolean showingCredits() {
        return this.showingCredits;
    }

    public void setShowingCredits(final boolean showingCredits) {
        this.showingCredits = showingCredits;
    }

    public DimensionChangeInfo dimensionChangeInfo() {
        return this.dimensionChangeInfo;
    }

    public void setDimensionChangeInfo(final DimensionChangeInfo dimensionChangeInfo) {
        this.dimensionChangeInfo = dimensionChangeInfo;
        this.refreshVehiclePrediction();
    }

    public Set<InputFlag> inputFlags() {
        return this.inputFlags;
    }

    public void setInputFlags(final Set<InputFlag> inputFlags) {
        final int input = inputFlags.stream().mapToInt(InputFlag::getBit).reduce(0, (left, right) -> left | right);
        final int filtered = this.user.get(PlayerInputStorage.class).permissions().filterInput(input, this.mountEntityRuntimeId() != -1);
        this.inputFlags = EnumSet.noneOf(InputFlag.class);
        for (InputFlag flag : InputFlag.values()) {
            if ((filtered & flag.getBit()) != 0) {
                this.inputFlags.add(flag);
            }
        }
    }

    public Set<InputFlag> prevInputFlags() {
        return this.prevInputFlags;
    }

    public boolean horizontalCollision() {
        return this.horizontalCollision;
    }

    public void setHorizontalCollision(final boolean horizontalCollision) {
        this.horizontalCollision = horizontalCollision;
    }

    public boolean isSneaking() {
        return this.sneaking;
    }

    public void setSneaking(final boolean sneaking) {
        this.sneaking = sneaking;
    }

    public void dismountVehicle(final Entity vehicle) {
        if (this.mountRuntimeId != vehicle.runtimeId()) {
            return;
        }

        final Position3f vehiclePosition = vehicle.javaPosition();
        this.setPosition(vehiclePosition.add(0F, this.eyeOffset(), 0F));
        this.setMountEntityRuntimeId(-1);
        this.requestedDismount = false;
    }

    public void scheduleDismountPositionCorrection() {
        final PacketWrapper playerPosition = PacketWrapper.create(ClientboundPackets26_3.PLAYER_POSITION, this.user);
        this.writePlayerPositionPacketToClient(playerPosition, Relative.union(Relative.ROTATION, Relative.VELOCITY), true);
        playerPosition.scheduleSend(BedrockProtocol.class);
    }

    public boolean isShieldBlocking() {
        return this.shieldBlockingHand != null;
    }

    public InteractionHand shieldBlockingHand() {
        return this.shieldBlockingHand;
    }

    public void setShieldBlockingHand(final InteractionHand hand) {
        this.shieldBlockingHand = hand;
    }

    public boolean isBedrockSneaking() {
        return this.bedrockSneaking;
    }

    public void updateBedrockSneakingInput(final boolean postureSneaking) {
        if (this.sneaking || this.isShieldBlocking()) {
            this.addAuthInputData(PlayerAuthInputData.SneakDown, PlayerAuthInputData.WantDown);
        }
        final boolean shouldSneak = postureSneaking || this.isShieldBlocking();
        if (shouldSneak) {
            this.addAuthInputData(PlayerAuthInputData.Sneaking);
        }
        if (shouldSneak != this.bedrockSneaking) {
            this.addAuthInputData(shouldSneak ? PlayerAuthInputData.StartSneaking : PlayerAuthInputData.StopSneaking);
            this.bedrockSneaking = shouldSneak;
        }
    }

    public Position3f vehiclePositionDelta(final Entity vehicle) {
        final Position3f delta = this.predictedVehicleRuntimeId == vehicle.runtimeId() && this.previousVehiclePosition != null
                ? vehicle.position().subtract(this.previousVehiclePosition)
                : Position3f.ZERO;
        this.predictedVehicleRuntimeId = vehicle.runtimeId();
        this.previousVehiclePosition = vehicle.position();
        return delta;
    }

    public void resetPredictedVehicle() {
        this.predictedVehicleRuntimeId = -1;
        this.previousVehiclePosition = null;
        this.paddlingLeft = false;
        this.paddlingRight = false;
    }

    @Override
    public void setMountEntityRuntimeId(final long runtimeId) {
        if (this.mountRuntimeId != runtimeId) {
            this.resetPredictedVehicle();
        }
        super.setMountEntityRuntimeId(runtimeId);
    }

    public void setPaddling(final boolean left, final boolean right) {
        this.paddlingLeft = left;
        this.paddlingRight = right;
    }

    public void addPaddlingInput() {
        if (this.paddlingLeft) {
            this.addAuthInputData(PlayerAuthInputData.PaddlingLeft);
        }
        if (this.paddlingRight) {
            this.addAuthInputData(PlayerAuthInputData.PaddlingRight);
        }
        this.paddlingLeft = false;
        this.paddlingRight = false;
    }

    public boolean isSprinting() {
        return this.sprinting;
    }

    public void setSprinting(final boolean sprinting) {
        this.sprinting = sprinting;

        final EntityAttribute oldMovementAttribute = this.attributes.get("minecraft:movement");
        final List<EntityAttribute.Modifier> modifiers = new ArrayList<>(Arrays.asList(oldMovementAttribute.modifiers()));
        modifiers.removeIf(modifier -> modifier.id().equals("d208fc00-42aa-4aad-9276-d5446530de43") && modifier.name().equals("Sprinting speed boost") && modifier.operation() == AttributeModifierOperation.OPERATION_MULTIPLY_TOTAL);
        if (this.sprinting) {
            modifiers.add(new EntityAttribute.Modifier("d208fc00-42aa-4aad-9276-d5446530de43", "Sprinting speed boost", SPRINT_SPEED_BOOST, AttributeModifierOperation.OPERATION_MULTIPLY_TOTAL, AttributeOperands.OPERAND_CURRENT, false));
        }
        final EntityAttribute newMovementAttribute = oldMovementAttribute.withModifiers(modifiers.toArray(new EntityAttribute.Modifier[0]));
        // Compute the current value, as the client only updates it when a modifier is changed by itself
        this.updateAttributes(new EntityAttribute[]{newMovementAttribute.withValue(newMovementAttribute.computeCurrentValue())});
    }

    public boolean isGliding() {
        return this.gliding;
    }

    public void setGliding(final boolean gliding) {
        this.gliding = gliding;
    }

    public GameType gameType() {
        return this.gameType;
    }

    public void setGameType(final GameType gameType) {
        this.gameType = gameType;
        this.updateJavaGameMode();
    }

    public GameMode javaGameMode() {
        return this.javaGameMode;
    }

    public void updateJavaGameMode() {
        this.javaGameMode = GameTypeRewriter.getEffectiveGameMode(this.gameType, this.gameSession.getLevelGameType());
        if (this.initiallySpawned) {
            this.sendInteractionRanges();
        }
        final VehiclePredictionStorage vehicles = this.user.get(VehiclePredictionStorage.class);
        if (vehicles != null) {
            vehicles.invalidate(this);
        }

        this.abilities.applyGameType(this.gameType, this.gameSession.getLevelGameType());
        this.sendFlightMovementSnapshot(false);
    }

    public boolean checkCancelSwingPacket() {
        final boolean cancel = this.cancelNextSwingPacket;
        this.cancelNextSwingPacket = false;
        return cancel;
    }

    public void cancelNextSwingPacket() {
        this.cancelNextSwingPacket = true;
    }

    public BlockBreakingInfo blockBreakingInfo() {
        return this.blockBreakingInfo;
    }

    public void setBlockBreakingInfo(final BlockBreakingInfo blockBreakingInfo) {
        this.blockBreakingAfterClose = null;
        this.blockBreakingInfo = blockBreakingInfo;
    }

    public FoodUseFeed foodUseFeed() {
        return this.foodUseFeed;
    }

    public ItemStackRequestInfo authInputItemStackRequest() {
        return this.authInputItemStackRequest;
    }

    public void setAuthInputItemStackRequest(final ItemStackRequestInfo request) {
        this.authInputItemStackRequest = request;
        if (request != null) {
            this.authInputData.add(PlayerAuthInputData.PerformItemStackRequest);
        } else {
            this.authInputData.remove(PlayerAuthInputData.PerformItemStackRequest);
        }
    }

    public BedrockInventoryTransaction authInputItemInteraction() {
        return this.authInputItemInteraction;
    }

    public Deque<BedrockInventoryTransaction> pendingFlightItemUses() {
        return this.pendingFlightItemUses;
    }

    public void setAuthInputItemInteraction(final BedrockInventoryTransaction transaction) {
        this.authInputItemInteraction = transaction;
        if (transaction != null) {
            this.authInputData.add(PlayerAuthInputData.PerformItemInteraction);
        } else {
            this.authInputData.remove(PlayerAuthInputData.PerformItemInteraction);
        }
    }

    public void setRequestedDismount(final boolean requestedDismount) {
        this.requestedDismount = requestedDismount;
    }

    @Override
    protected boolean translateAttribute(final EntityAttribute attribute, final PacketWrapper javaAttributes, final AtomicInteger attributeCount, final List<EntityData> javaEntityData) {
        return switch (attribute.name()) {
            case "minecraft:movement" -> {
                javaAttributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.MOVEMENT_SPEED)); // attribute id
                // Preserve the effective Bedrock value, including its limits and server overrides.
                // Java replaces its local sprint modifier by id when sprint is reapplied.
                final double speed = attribute.computeClampedValue();
                javaAttributes.write(Types.DOUBLE, this.sprinting ? speed / (1D + SPRINT_SPEED_BOOST) : speed); // base value
                javaAttributes.write(Types.VAR_INT, this.sprinting ? 1 : 0); // modifier count
                if (this.sprinting) {
                    javaAttributes.write(Types.STRING, "minecraft:sprinting"); // modifier id
                    javaAttributes.write(Types.DOUBLE, (double) SPRINT_SPEED_BOOST); // amount
                    javaAttributes.write(Types.BYTE, (byte) 2); // add multiplied total
                }
                attributeCount.incrementAndGet();
                yield true;
            }
            case "minecraft:health", "minecraft:player.hunger", "minecraft:player.saturation" -> {
                final EntityAttribute health = this.attributes.get("minecraft:health");
                final EntityAttribute hunger = this.attributes.get("minecraft:player.hunger");
                final EntityAttribute saturation = this.attributes.get("minecraft:player.saturation");
                final PacketWrapper setHealth = PacketWrapper.create(ClientboundPackets26_3.SET_HEALTH, this.user);
                setHealth.write(Types.FLOAT, health.computeClampedValue()); // health
                setHealth.write(Types.VAR_INT, (int) hunger.computeClampedValue()); // food
                setHealth.write(Types.FLOAT, saturation.computeClampedValue()); // saturation
                setHealth.send(BedrockProtocol.class);

                if (attribute.name().equals("minecraft:health")) { // Call super to translate max health
                    yield super.translateAttribute(attribute, javaAttributes, attributeCount, javaEntityData);
                } else {
                    yield true;
                }
            }
            case "minecraft:player.experience", "minecraft:player.level" -> {
                final EntityAttribute experience = this.attributes.get("minecraft:player.experience");
                final EntityAttribute level = this.attributes.get("minecraft:player.level");
                final PacketWrapper setExperience = PacketWrapper.create(ClientboundPackets26_3.SET_EXPERIENCE, this.user);
                setExperience.write(Types.FLOAT, experience.computeClampedValue()); // bar progress
                setExperience.write(Types.VAR_INT, (int) level.computeClampedValue()); // experience level
                setExperience.write(Types.VAR_INT, 0); // total experience
                setExperience.send(BedrockProtocol.class);
                yield true;
            }
            case "minecraft:player.exhaustion" -> true; // Ignore exhaustion
            default -> super.translateAttribute(attribute, javaAttributes, attributeCount, javaEntityData);
        };
    }

    private boolean preMove(final Position3f newPosition, final Position3f newRotation, final boolean newOnGround) {
        return this.preMove(newPosition, newRotation, newOnGround, true);
    }

    private boolean preMove(final Position3f newPosition, final Position3f newRotation, final boolean newOnGround,
                            final boolean requireChange) {
        final ChunkTracker chunkTracker = this.user.get(ChunkTracker.class);

        // Allow position packet which is sent immediately after confirming a teleport
        if (this.serverSideTeleportConfirmed) {
            this.serverSideTeleportConfirmed = false;
            return true;
        }
        // Waiting for position sync
        if (this.waitingForPositionSync) {
            return false;
        }
        // Not spawned yet or respawning
        if (!this.initiallySpawned || this.dimensionChangeInfo != null) {
            if (!this.position.equals(newPosition)) {
                this.sendPlayerPositionPacketToClient(Relative.NONE);
            }
            return false;
        }
        // Is in unloaded chunk
        if (chunkTracker.isInUnloadedChunkSection(this.position)) {
            this.wasInsideUnloadedChunk = true;
            if (!this.position.equals(newPosition)) {
                this.waitingForPositionSync = true;
                this.sendPlayerPositionPacketToClient(Relative.ROTATION);
            }
            return false;
        } else if (this.wasInsideUnloadedChunk) {
            this.wasInsideUnloadedChunk = false;
            this.waitingForPositionSync = true;
            this.sendPlayerPositionPacketToClient(Relative.ROTATION);
            return false;
        }
        // Loaded -> Unloaded chunk
        if (newPosition != null && chunkTracker.isInUnloadedChunkSection(newPosition)) {
            this.waitingForPositionSync = true;
            this.sendPlayerPositionPacketToClient(Relative.ROTATION);
            return false;
        }

        return !requireChange || newPosition != null && !this.position.equals(newPosition)
                || newRotation != null && !this.rotation.equals(newRotation) || this.onGround != newOnGround;
    }

    public record DimensionChangeInfo(Long loadingScreenId) {
    }

    public record BlockBreakingInfo(BlockPosition position, Direction direction) {
    }

    public record AuthInputBlockAction(PlayerActionType action, BlockPosition position, int direction) {

        public AuthInputBlockAction(final PlayerActionType action) {
            this(action, null, -1);
        }

    }

}
