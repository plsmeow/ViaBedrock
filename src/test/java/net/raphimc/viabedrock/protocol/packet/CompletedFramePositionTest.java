/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 ViaVersion and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.ViaManager;
import com.viaversion.viaversion.api.platform.providers.ViaProviders;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.PlayerInputPermissions;
import net.raphimc.viabedrock.api.model.PlayerPosture;
import net.raphimc.viabedrock.api.model.PlayerPrediction;
import net.raphimc.viabedrock.api.model.PlayerCorrection;
import net.raphimc.viabedrock.api.model.NativeActorMessage;
import net.raphimc.viabedrock.api.model.VehiclePrediction;
import net.raphimc.viabedrock.api.model.VehiclePredictionContext;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.BoatEntity;
import net.raphimc.viabedrock.api.model.entity.AbstractHorseEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.Position2f;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.AbilitiesIndex;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.SerializedAbilitiesData_SerializedAbilitiesLayer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;
import net.raphimc.viabedrock.protocol.data.enums.java.AbilitiesFlag;
import net.raphimc.viabedrock.protocol.data.enums.java.InputFlag;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.EntityLink;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ActorLinkType;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.provider.EmoteProvider;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.NativeSkinStorage;
import net.raphimc.viabedrock.protocol.storage.HudVisibilityStorage;
import net.raphimc.viabedrock.protocol.storage.CameraEffectsStorage;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.PlayerInputStorage;
import net.raphimc.viabedrock.protocol.storage.PlayerPredictionStorage;
import net.raphimc.viabedrock.protocol.storage.VehiclePredictionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class CompletedFramePositionTest {

    @Test
    void nativeTeleportAndCompletedFramesRetainTheSamePlayerAnchor() throws Exception {
        try (Fixture fixture = new Fixture()) {
            // BDS 1.26.51.1 sends these Y bits after ScriptAPI teleports the feet to Y 70.
            final Position3f nativePosition = new Position3f(.5F, Float.intBitsToFloat(0x428F3D72), 4.5F);
            fixture.player.setPosition(nativePosition);
            final PacketWrapper teleport = new PacketWrapperImpl(null, null, fixture.user);
            fixture.player.writePlayerPositionPacketToClient(teleport, Relative.NONE, false);
            final Position3f feet = new Position3f(teleport.get(Types.DOUBLE, 0).floatValue(),
                    teleport.get(Types.DOUBLE, 1).floatValue(), teleport.get(Types.DOUBLE, 2).floatValue());
            assertEquals(new Position3f(.5F, 70F, 4.5F), feet);
            fixture.player.confirmTeleport(teleport.get(Types.VAR_INT, 0));

            for (int frame = 1; frame <= 4; frame++) {
                fixture.accept(prediction(frame, feet));
                assertEquals(nativePosition, fixture.tick().position());
            }
        }
    }

    @Test
    void completedPhysicsUsesItsCurrentPositionWhenJavaOmitsSubthresholdMovement() throws Exception {
        try (Fixture fixture = new Fixture()) {
            final Position3f feet = new Position3f(0.0001F, 64F, -0.0001F);
            final Position3f velocity = new Position3f(0.00009F, -0.03125F, -0.00009F);
            fixture.accept(new PlayerPrediction(4, feet, velocity, PlayerPosture.STANDING,
                    false, false, false, false, 1F));
            final Input input = fixture.tick();
            assertEquals(velocity, input.velocity());
            assertEquals(new Position3f(feet.x(), feet.y() + fixture.player.eyeOffset(), feet.z()), input.position());
            assertEquals(4, fixture.predictions.clientFrame(input.tick()));
        }

    }

    @Test
    void idleReversalMissingAndReplayedFramesKeepCurrentHistoryAndClockIdentity() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.player.abilities().abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Flying, true);
            final Position3f initial = fixture.player.position();
            final PlayerPrediction forward = prediction(10, new Position3f(0.0001F, 64F, 0F));
            fixture.accept(forward);
            assertEquals(forward.motion(), fixture.tick().velocity());
            assertEquals(fixture.player.position(), fixture.player.prevPosition());
            fixture.accept(prediction(11, new Position3f(-0.0001F, 64F, 0F)));
            assertEquals(-0.0001F, fixture.tick().position().x());
            fixture.accept(prediction(12, fixture.player.javaPosition()));
            assertEquals(prediction(12, fixture.player.javaPosition()).motion(), fixture.tick().velocity());
            fixture.accept(forward);
            final Input replay = fixture.tick();
            assertEquals(-0.0001F, replay.position().x());
            assertEquals(Position3f.ZERO, replay.velocity());
            assertEquals(-1, fixture.predictions.clientFrame(replay.tick()));
            assertEquals(10, fixture.predictions.clientFrame(1));
            fixture.accept(prediction(13, new Position3f(2F, 64F, 0F)));
            final Input foreign = fixture.tick();
            assertEquals(replay.position(), foreign.position());
            assertEquals(-1, fixture.predictions.clientFrame(foreign.tick()));
            fixture.move(new Position3f(0.5F, 64F, 0F));
            final Input missing = fixture.tick();
            assertEquals(0.5F, missing.position().x());
            assertEquals(new Position3f(0.5001F, 0F, 0F), missing.velocity());
            assertEquals(-1, fixture.predictions.clientFrame(missing.tick()));
            assertEquals(initial.y(), missing.position().y());
        }

    }

    @Test
    void omittedMoveCannotCrossAnUnloadedBoundaryOrReleaseCorrectionWait() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.player.setPosition(new Position3f(15.9999F, 65.62F, 0F));
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenAnswer(call ->
                    ((Position3f) call.getArgument(0)).x() >= 16F);
            final Position3f original = fixture.player.position();
            fixture.accept(prediction(1, new Position3f(16.0001F, 64F, 0F)));
            final Input rejected = fixture.tick();
            assertEquals(original, rejected.position());
            assertNotEquals(prediction(1, fixture.player.javaPosition()).motion(), rejected.velocity());
            final int correction = fixture.corrections.getLast().get(Types.VAR_INT, 0);
            doReturn(false).when(fixture.chunks).isInUnloadedChunkSection(any());
            fixture.player.confirmTeleport(-correction);
            fixture.accept(prediction(2, new Position3f(16.0001F, 64F, 0F)));
            assertEquals(original, fixture.tick().position());
            fixture.player.confirmTeleport(correction);
            fixture.accept(prediction(3, new Position3f(16.0001F, 64F, 0F)));
            assertEquals(16.0001F, fixture.tick().position().x());
            assertEquals(3, fixture.predictions.clientFrame(3));
        }

    }

    @Test
    void authoritativeTeleportKeepsItsSingleExistingMovementAdmissionException() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.player.setPosition(new Position3f(15.9999F, 65.62F, 0F));
            final PacketWrapper teleport = new PacketWrapperImpl(null, null, fixture.user);
            fixture.player.writePlayerPositionPacketToClient(teleport, Relative.NONE, false);
            fixture.player.confirmTeleport(teleport.get(Types.VAR_INT, 0));
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenReturn(true);
            fixture.accept(prediction(1, new Position3f(16.0001F, 64F, 0F)));
            final Input admitted = fixture.tick();
            assertEquals(16.0001F, admitted.position().x());
            assertEquals(prediction(1, fixture.player.javaPosition()).motion(), admitted.velocity());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            final Input rejected = fixture.tick();
            assertEquals(admitted.position(), rejected.position());
            assertNotEquals(admitted.velocity(), rejected.velocity());
        }

    }

    @Test
    void loadedAfterCurrentChunkLossRequiresTheExistingResynchronization() throws Exception {
        try (Fixture fixture = new Fixture()) {
            final Position3f original = fixture.player.position();
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenReturn(true);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            assertEquals(original, fixture.tick().position());
            doReturn(false).when(fixture.chunks).isInUnloadedChunkSection(any());
            fixture.accept(prediction(2, new Position3f(0.0001F, 64F, 0F)));
            assertEquals(original, fixture.tick().position());
            assertEquals(1, fixture.corrections.size());
            fixture.player.confirmTeleport(fixture.corrections.getLast().get(Types.VAR_INT, 0));
            fixture.accept(prediction(3, new Position3f(0.0001F, 64F, 0F)));
            assertEquals(0.0001F, fixture.tick().position().x());
        }

    }

    @Test
    void dimensionMountAndServerCorrectionRetainTheirOwnPositionContracts() throws Exception {
        try (Fixture fixture = new Fixture()) {
            final Position3f original = fixture.player.position();
            fixture.player.setDimensionChangeInfo(new ClientPlayerEntity.DimensionChangeInfo(8L));
            fixture.accept(prediction(1, new Position3f(0.0001F, 64F, 0F)));
            assertEquals(original, fixture.tick().position());
            assertEquals(1, fixture.predictions.clientFrame(1));
            fixture.player.setDimensionChangeInfo(null);
            final Entity boat = fixture.tracker.addEntity(new Entity(fixture.user, 2, 3,
                    "minecraft:boat", 2, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT), false);
            boat.setPosition(new Position3f(2F, 64F, 4F));
            boat.addPassenger(fixture.player.uniqueId());
            fixture.player.setMountEntityRuntimeId(boat.runtimeId());
            fixture.accept(prediction(2, new Position3f(0.0001F, 64F, 0F)));
            assertEquals(boat.position(), fixture.tick().position());
            assertEquals(original, fixture.player.position());
            assertEquals(-1, fixture.predictions.clientFrame(2));
            fixture.player.setMountEntityRuntimeId(-1);
            fixture.accept(prediction(3, new Position3f(0.0001F, 64F, 0F)));
            final Position3f corrected = new Position3f(3F, 67.62F, -1F);
            fixture.correct(corrected);
            final Input stale = fixture.tick();
            assertEquals(corrected, stale.position());
            assertEquals(-1, fixture.predictions.clientFrame(stale.tick()));
            fixture.accept(prediction(4, fixture.player.javaPosition().add(0.0001F, 0F, 0F)));
            final Input fresh = fixture.tick();
            assertEquals(3.0001F, fresh.position().x());
            assertEquals(4, fixture.predictions.clientFrame(fresh.tick()));
        }

    }

    @Test
    void aTinyServerCorrectionDiscardsPendingPhysicsButRetainsConsumedClockHistory() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.accept(prediction(4, new Position3f(0.0001F, 64F, 0F)));
            final Input before = fixture.tick();
            final PlayerPrediction pending = prediction(5, fixture.player.javaPosition());
            fixture.accept(pending);
            final Position3f corrected = fixture.player.position().add(0.0001F, 0F, 0F);
            fixture.correct(corrected);
            final Input after = fixture.tick();
            assertEquals(corrected, after.position());
            assertNotEquals(pending.motion(), after.velocity());
            assertEquals(-1, fixture.predictions.clientFrame(after.tick()));
            assertEquals(4, fixture.predictions.clientFrame(before.tick()));
            fixture.accept(pending);
            assertEquals(corrected, fixture.tick().position());
            fixture.accept(prediction(6, fixture.player.javaPosition().add(0.0001F, 0F, 0F)));
            final Input fresh = fixture.tick();
            assertEquals(corrected.x() + 0.0001F, fresh.position().x());
            assertEquals(6, fixture.predictions.clientFrame(fresh.tick()));
        }

    }

    @Test
    void modeChangesKeepCompletedPositionAndMotionPaired() throws Exception {
        try (Fixture fixture = new Fixture()) {
            long frame = 0;
            for (GameType mode : List.of(GameType.Survival, GameType.Creative, GameType.Spectator, GameType.Survival)) {
                fixture.player.setGameType(mode);
                final PlayerPrediction prediction = prediction(++frame, new Position3f((frame & 1) == 0 ? -0.0001F : 0.0001F, 64F, 0F));
                fixture.accept(prediction);
                final Input input = fixture.tick();
                assertEquals(prediction.position().x(), input.position().x());
                assertEquals(prediction.motion(), input.velocity());
            }
        }

    }

    @Test
    void deadAndUnspawnedPlayersCannotApplyCompletedPositions() throws Exception {
        try (Fixture fixture = new Fixture(true, false)) {
            final Position3f original = fixture.player.position();
            fixture.accept(prediction(1, new Position3f(0.0001F, 64F, 0F)));
            assertNull(fixture.tick());
            assertEquals(original, fixture.player.position());
            fixture.player.setInitiallySpawned();
            fixture.player.setHealth(0F);
            fixture.accept(prediction(2, new Position3f(0.0001F, 64F, 0F)));
            assertNull(fixture.tick());
            assertEquals(original, fixture.player.position());
        }

    }

    @Test
    void respawnInputOmitsTransitionsFromTicksThatSentNoInput() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.player.setHealth(0F);
            fixture.abilities(AbilitiesFlag.FLYING.getBit());
            fixture.input(InputFlag.JUMP.getBit());
            assertNull(fixture.tick());
            fixture.abilities((byte) 0);
            fixture.input((byte) 0);
            final PacketWrapper teleport = new PacketWrapperImpl(null, null, fixture.user);
            fixture.player.writePlayerPositionPacketToClient(teleport, Relative.NONE, false);
            fixture.player.confirmTeleport(teleport.get(Types.VAR_INT, 0));
            assertNull(fixture.tick());

            fixture.player.setHealth(20F);
            final Set<PlayerAuthInputData> flags = fixture.tick().flags();
            assertTrue(flags.contains(PlayerAuthInputData.HandledTeleport));
            for (PlayerAuthInputData stale : List.of(PlayerAuthInputData.StartFlying, PlayerAuthInputData.StopFlying,
                    PlayerAuthInputData.StartJumping, PlayerAuthInputData.JumpPressedRaw, PlayerAuthInputData.JumpReleasedRaw)) {
                assertFalse(flags.contains(stale), stale.name());
            }
        }

    }

    @Test
    void sneakReleasedWhileDeadDoesNotSurviveRespawn() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.input(InputFlag.SHIFT.getBit());
            assertTrue(fixture.tick().flags().contains(PlayerAuthInputData.SneakDown));
            fixture.player.setHealth(0F);
            // Java releases held keys when the death screen opens.
            fixture.input((byte) 0);
            assertNull(fixture.tick());

            fixture.player.setHealth(20F);
            final Set<PlayerAuthInputData> flags = fixture.tick().flags();
            for (PlayerAuthInputData held : List.of(PlayerAuthInputData.SneakDown, PlayerAuthInputData.WantDown, PlayerAuthInputData.Sneaking)) {
                assertFalse(flags.contains(held), held.name());
            }
        }
    }

    @Test
    void ordinaryJavaWithoutNegotiationKeepsMovementAndFallbackVelocity() throws Exception {
        try (Fixture fixture = new Fixture(false)) {
            fixture.player.abilities().abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Flying, true);
            fixture.move(new Position3f(0.5F, 64F, -0.25F));
            fixture.accept(prediction(1, new Position3f(0.5001F, 64F, -0.25F)));
            final Input input = fixture.tick();
            assertEquals(new Position3f(0.5F, 65.62001F, -0.25F), input.position());
            assertEquals(new Position3f(0.5F, 0F, -0.25F), input.velocity());
            assertEquals(-1, fixture.predictions.clientFrame(input.tick()));
        }

    }

    @ParameterizedTest
    @MethodSource("floatPositions")
    void completedPositionUsesTheExistingJavaFeetToBedrockOriginFloatConversion(final Position3f feet) throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.move(feet);
            fixture.accept(prediction(1, feet));
            final Input input = fixture.tick();
            assertEquals(new Position3f(feet.x(), feet.y() + fixture.player.eyeOffset(), feet.z()), input.position());
            assertEquals(prediction(1, feet).motion(), input.velocity());
        }

    }

    @Test
    void completedVehicleMotionUsesVelocityInsteadOfDisplacementAndRetainsOnePlayerClock() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            fixture.tick();
            final Position3f current = new Position3f(7F, 63F, -9F);
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.vehicleMove(current);
            fixture.accept(prediction(10, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(10, fixture.vehicles.context(), current, motion));
            final Input input = fixture.tick();
            assertEquals(boat.position(), input.position());
            assertEquals(63.375F, input.position().y());
            assertEquals(boat.uniqueId(), input.vehicleId());
            assertNotEquals(boat.runtimeId(), input.vehicleId());
            assertEquals(motion, input.velocity());
            assertEquals(10, fixture.predictions.clientFrame(input.tick()));
            fixture.accept(prediction(11, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(11, fixture.vehicles.context(), current, Position3f.ZERO));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(12, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(12, fixture.vehicles.context(), current, new Position3f(0.125F, -0.25F, -0.375F)));
            assertEquals(new Position3f(0.125F, -0.25F, -0.375F), fixture.tick().velocity());
            fixture.accept(prediction(13, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(12, fixture.vehicles.context(), current, motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
        }
    }

    @Test
    void resolvesAnEarlyPassengerLinkWithoutGrantingPredictionBeforeTheVehicleHasCoordinates() {
        try (Fixture fixture = new Fixture(true, true, true)) {
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenAnswer(call -> {
                java.util.Objects.requireNonNull(call.getArgument(0));
                return false;
            });
            final Entity boat = new BoatEntity(fixture.user, 2, 3, "minecraft:boat", 2,
                    UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
            fixture.tracker.applyEntityLink(new EntityLink(boat.uniqueId(), fixture.player.uniqueId(),
                    ActorLinkType.Riding, false, false, 0F));
            fixture.tracker.addEntity(boat, false);
            assertEquals(boat.runtimeId(), fixture.player.mountEntityRuntimeId());
            assertNull(fixture.vehicles.context().vehicle());

            boat.setPosition(new Position3f(6F, 62F + boat.eyeOffset(), -10F));
            boat.updateEntityData(new EntityData[0], new ArrayList<>());
            assertEquals(boat.javaUuid(), fixture.vehicles.context().vehicle().javaUuid());
            assertEquals(boat.runtimeId(), fixture.vehicles.context().vehicle().runtimeId());
        }
    }

    @Test
    void foreignVehicleIdentityCannotReplaceFreshPendingPhysics() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var context = fixture.vehicles.context();
            final var id = context.vehicle();
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            final var identities = List.of(
                    new VehiclePredictionContext.Identity(id.javaId() + 1, id.javaUuid(), id.lifetime(), id.runtimeId(), id.uniqueId()),
                    new VehiclePredictionContext.Identity(id.javaId(), UUID.randomUUID(), id.lifetime(), id.runtimeId(), id.uniqueId()),
                    new VehiclePredictionContext.Identity(id.javaId(), id.javaUuid(), UUID.randomUUID(), id.runtimeId(), id.uniqueId()),
                    new VehiclePredictionContext.Identity(id.javaId(), id.javaUuid(), id.lifetime(), id.runtimeId() + 1, id.uniqueId()),
                    new VehiclePredictionContext.Identity(id.javaId(), id.javaUuid(), id.lifetime(), id.runtimeId(), id.uniqueId() + 1));
            long frame = 0;
            for (var identity : identities) {
                fixture.accept(prediction(++frame, fixture.player.javaPosition()));
                fixture.acceptVehicle(new VehiclePrediction(frame, context, boat.javaPosition(), motion));
                fixture.acceptVehicle(new VehiclePrediction(frame + 100, new VehiclePredictionContext(context.epoch(), identity), boat.javaPosition(), Position3f.ZERO));
                assertEquals(motion, fixture.tick().velocity());
            }
            fixture.accept(prediction(++frame, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(frame, context, boat.javaPosition(), motion));
            fixture.acceptVehicle(new VehiclePrediction(frame + 100, new VehiclePredictionContext(context.epoch() + 1, id), boat.javaPosition(), Position3f.ZERO));
            assertEquals(motion, fixture.tick().velocity());
        }
    }

    @Test
    void vehiclePhysicsPairsSharedFramesAndValidatesVehicleCoordinatesIndependentlyOfTheRider() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var context = fixture.vehicles.context();
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.tick();
            fixture.acceptVehicle(new VehiclePrediction(1, context, boat.javaPosition(), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(3, context, boat.javaPosition(), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(4, fixture.player.javaPosition().add(2F, 0F, 0F)));
            fixture.acceptVehicle(new VehiclePrediction(4, context, boat.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
            assertEquals(4, fixture.predictions.inputFrame());
            fixture.accept(prediction(5, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(5, context, boat.javaPosition().add(2F, 0F, 0F), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(6, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(6, context, boat.javaPosition().add(0.0001F, 0F, 0F), motion));
            assertEquals(motion, fixture.tick().velocity());
            assertEquals(6.0001F, boat.javaPosition().x());
        }
    }

    @Test
    void preservesAuthoritativeVehicleVelocityIncludingZeroResets() throws Exception {
        for (final EntityTypes26_3 type : new EntityTypes26_3[]{EntityTypes26_3.OAK_BOAT, EntityTypes26_3.HORSE}) {
            try (Fixture fixture = new Fixture(true, true, true)) {
                final Entity vehicle = fixture.mount(type);
                fixture.tick();
                for (final Position3f velocity : new Position3f[]{new Position3f(-0.25F, 0.5F, 1.5F), Position3f.ZERO}) {
                    fixture.corrections.clear();
                    final Position3f position = vehicle.position().add(1F, 0F, 0F);
                    final PacketWrapper corrected = fixture.correct(position, 1, velocity);
                    assertEquals(ClientboundPackets26_3.MOVE_VEHICLE, corrected.getPacketType());
                    assertEquals(position, vehicle.position());
                    final var motions = fixture.corrections.stream()
                            .filter(packet -> packet.getPacketType() == ClientboundPackets26_3.SET_ENTITY_MOTION).toList();
                    assertEquals(1, motions.size());
                    final var bytes = Unpooled.buffer();
                    try {
                        motions.getFirst().writeToBuffer(bytes);
                        assertEquals(ClientboundPackets26_3.SET_ENTITY_MOTION.getId(), Types.VAR_INT.readPrimitive(bytes));
                        assertEquals(vehicle.javaId(), Types.VAR_INT.readPrimitive(bytes));
                        final var actual = Types.LOW_PRECISION_VECTOR.read(bytes);
                        assertEquals(velocity.x(), actual.x(), 0.001);
                        assertEquals(velocity.y(), actual.y(), 0.001);
                        assertEquals(velocity.z(), actual.z(), 0.001);
                        assertFalse(bytes.isReadable());
                    } finally {
                        bytes.release();
                    }
                }
            }
        }
    }

    @Test
    void negotiatedVehicleCorrectionQueuesExactKinematicsWithoutSnappingOrReplacingControl() throws Exception {
        for (var type : List.of(EntityTypes26_3.OAK_BOAT, EntityTypes26_3.HORSE)) {
            try (Fixture fixture = new Fixture(true, true, true)) {
                final Entity vehicle = fixture.mount(type);
                fixture.channels.addChannels(List.of(PlayerCorrection.CHANNEL));
                fixture.accept(prediction(0, fixture.player.javaPosition()));
                fixture.acceptVehicle(new VehiclePrediction(0, fixture.vehicles.context(), vehicle.javaPosition(), Position3f.ZERO));
                fixture.tick();
                final var context = fixture.vehicles.context();
                final var before = vehicle.position();
                final var rotation = new Position2f(5F, 60F);
                final var motion = new Position3f(0.123456F, -0.7654321F, 1.25F);
                vehicle.setOnGround(true);
                fixture.corrections.clear();
                final var packet = fixture.correct(before.add(1F, 2F, -3F), 1, motion, rotation, 0.75F);
                assertEquals(ClientboundPackets26_3.MOVE_VEHICLE, packet.getPacketType());
                assertEquals(before, vehicle.position());
                assertTrue(vehicle.isOnGround());
                assertEquals(context, fixture.vehicles.context());
                assertEquals(1, fixture.corrections.size());
                final var correction = fixture.corrections.getFirst().get(PlayerCorrection.TYPE, 0);
                assertEquals(context.epoch(), correction.vehicleEpoch());
                assertEquals(vehicle.javaId(), correction.entityId());
                assertEquals(vehicle.javaUuid(), correction.uuid());
                assertEquals(vehicle.nativeActorSnapshot().lifetime(), correction.lifetime());
                assertEquals(before.add(1F, 2F, -3F), correction.position());
                assertEquals(motion, correction.motion());
                assertEquals(rotation, correction.rotation());
                assertEquals(0.75F, correction.angularVelocity());
                assertEquals(1, correction.timing().inputTick());
                assertEquals(0, correction.timing().inputFrame());
                assertEquals(vehicle.eyeOffset(), correction.originOffset());
                assertEquals(type == EntityTypes26_3.OAK_BOAT ? 90F : 0F, correction.yawOffset());
            }
        }
    }

    @Test
    void expiredVehicleCorrectionCannotChangePositionGroundMotionOrMountIdentity() throws Exception {
        for (var type : List.of(EntityTypes26_3.OAK_BOAT, EntityTypes26_3.HORSE)) {
            try (Fixture fixture = new Fixture(true, true, true)) {
                fixture.predictions.configureHistory(2);
                final Entity vehicle = fixture.mount(type);
                vehicle.setOnGround(true);
                fixture.tick();
                fixture.tick();
                fixture.tick();
                final Position3f position = vehicle.position();
                final var context = fixture.vehicles.context();
                fixture.corrections.clear();
                final PacketWrapper rejected = fixture.correct(position.add(1F, 1F, 1F), 1, new Position3f(1F, 2F, 3F));
                assertTrue(rejected.isCancelled());
                assertEquals(position, vehicle.position());
                assertTrue(vehicle.isOnGround());
                assertEquals(context, fixture.vehicles.context());
                assertTrue(fixture.corrections.isEmpty());
            }
        }
    }

    @Test
    void tinyAuthorityCorrectionInvalidatesMountEpochWithoutResettingEitherWatermarkOrPlayerHistory() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            final var before = fixture.vehicles.context();
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(1, before, boat.javaPosition(), motion));
            final Input emitted = fixture.tick();
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            final VehiclePrediction stale = new VehiclePrediction(2, before, boat.javaPosition(), motion);
            fixture.acceptVehicle(stale);
            fixture.correctVehicle(boat.position().add(0.0001F, 0F, 0F));
            assertTrue(fixture.vehicles.context().epoch() > before.epoch());
            assertNotEquals(motion, fixture.tick().velocity());
            assertEquals(1, fixture.predictions.clientFrame(emitted.tick()));
            fixture.accept(prediction(3, fixture.player.javaPosition()));
            fixture.acceptVehicle(stale);
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(4, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(4, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
            fixture.accept(prediction(5, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(4, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
        }
    }

    @Test
    void mountAndModeTransitionsRejectOldEpochsAndSecondaryRiders() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var old = fixture.vehicles.context();
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.player.setMountEntityRuntimeId(-1);
            fixture.player.setMountEntityRuntimeId(boat.runtimeId());
            assertTrue(fixture.vehicles.context().epoch() > old.epoch());
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(1, old, boat.javaPosition(), motion));
            assertNotEquals(motion, fixture.tick().velocity());
            boat.addPrimaryPassenger(99);
            assertNull(fixture.vehicles.context().vehicle());
            boat.removePassenger(99);
            assertNotEquals(old, fixture.vehicles.context());
            boat.setMountEntityRuntimeId(90);
            assertNull(fixture.vehicles.context().vehicle());
            boat.setMountEntityRuntimeId(-1);
            fixture.player.setGameType(GameType.Spectator);
            assertNull(fixture.vehicles.context().vehicle());
            fixture.player.setGameType(GameType.Creative);
            assertNotEquals(old, fixture.vehicles.context());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(2, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
            fixture.player.setDimensionChangeInfo(new ClientPlayerEntity.DimensionChangeInfo(4L));
            assertNull(fixture.vehicles.context().vehicle());
            fixture.player.setDimensionChangeInfo(null);
            assertNotEquals(old, fixture.vehicles.context());
        }
    }

    @Test
    void chunkLossAndReloadRequireFreshMountEpoch() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.HORSE);
            final var before = fixture.vehicles.context();
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(1, before, boat.javaPosition(), motion));
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenReturn(true);
            assertNotEquals(motion, fixture.tick().velocity());
            assertNull(fixture.vehicles.context().vehicle());
            when(fixture.chunks.isInUnloadedChunkSection(any())).thenReturn(false);
            fixture.vehicles.refresh();
            assertTrue(fixture.vehicles.context().epoch() > before.epoch());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(2, before, boat.javaPosition(), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            fixture.accept(prediction(3, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(3, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
        }
    }

    @Test
    void playerV7WithoutVehicleCapabilityPreservesOrdinaryVehicleFallback() throws Exception {
        try (Fixture fixture = new Fixture()) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            fixture.tick();
            fixture.vehicleMove(new Position3f(7F, 63F, -9F));
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            final var identity = new VehiclePredictionContext.Identity(boat.javaId(), boat.javaUuid(), boat.nativeActorSnapshot().lifetime(), boat.runtimeId(), boat.uniqueId());
            fixture.acceptVehicle(new VehiclePrediction(1, new VehiclePredictionContext(1, identity), boat.javaPosition(), Position3f.ZERO));
            assertEquals(new Position3f(1F, 1F, 1F), fixture.tick().velocity());
        }
    }

    @Test
    void deathAndRevivalBetweenAdmissionAndEmissionCannotReusePendingMountPhysics() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var before = fixture.vehicles.context();
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(1, before, boat.javaPosition(), motion));
            fixture.player.setHealth(0F);
            assertNull(fixture.vehicles.context().vehicle());
            fixture.player.setHealth(20F);
            assertTrue(fixture.vehicles.context().epoch() > before.epoch());
            assertNotEquals(motion, fixture.tick().velocity());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(2, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
        }
    }

    @Test
    void replacementWithReusedNumericIdsRequiresTheNewTrackedActorLifetime() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity original = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var before = fixture.vehicles.context();
            fixture.tracker.removeEntity(original);
            final Entity replacement = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final var after = fixture.vehicles.context();
            assertEquals(before.vehicle().uniqueId(), after.vehicle().uniqueId());
            assertEquals(before.vehicle().runtimeId(), after.vehicle().runtimeId());
            assertNotEquals(before.vehicle().lifetime(), after.vehicle().lifetime());
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(1, before, replacement.javaPosition(), motion));
            assertNotEquals(motion, fixture.tick().velocity());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(2, after, replacement.javaPosition(), motion));
            assertEquals(motion, fixture.tick().velocity());
        }
    }

    @Test
    void malformedTrailingPayloadCannotEraseValidPendingFrameAndExhaustedFrameClockCannotRebind() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            final var frame = new VehiclePrediction(Long.MAX_VALUE, fixture.vehicles.context(), boat.javaPosition(), motion);
            fixture.accept(prediction(Long.MAX_VALUE, fixture.player.javaPosition()));
            fixture.acceptVehicle(frame);
            final Exception rejected = assertThrows(Exception.class, () -> fixture.acceptVehicle(frame, true));
            assertInstanceOf(IllegalArgumentException.class, rejected.getCause());
            assertEquals(motion, fixture.tick().velocity());
            fixture.accept(prediction(0, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(0, fixture.vehicles.context(), boat.javaPosition(), motion));
            assertEquals(Position3f.ZERO, fixture.tick().velocity());
            assertEquals(-1, fixture.predictions.inputFrame());
        }
    }

    @Test
    void capabilityLossClearsPendingPhysicsAndConnectionReplacementRejectsPriorLifetime() throws Exception {
        final VehiclePrediction prior;
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            final Position3f motion = new Position3f(-0.125F, 0.25F, 0.375F);
            prior = new VehiclePrediction(1, fixture.vehicles.context(), boat.javaPosition(), motion);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(prior);
            fixture.unregisterVehicle();
            assertNull(fixture.vehicles.context().vehicle());
            assertNotEquals(motion, fixture.tick().velocity());
        }
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity boat = fixture.mount(EntityTypes26_3.OAK_BOAT);
            fixture.accept(prediction(1, fixture.player.javaPosition()));
            fixture.acceptVehicle(prior);
            assertNotEquals(prior.motion(), fixture.tick().velocity());
            fixture.accept(prediction(2, fixture.player.javaPosition()));
            fixture.acceptVehicle(new VehiclePrediction(2, fixture.vehicles.context(), boat.javaPosition(), prior.motion()));
            assertEquals(prior.motion(), fixture.tick().velocity());
        }
    }

    @Test
    void horsePredictionRequiresBothNativeCapabilityFlagsAndPlayState() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true)) {
            final Entity horse = fixture.mount(EntityTypes26_3.HORSE);
            assertTrue(fixture.vehicles.context().vehicle() != null);
            for (var flags : List.of(EnumSet.noneOf(ActorFlags.class), EnumSet.of(ActorFlags.TAMED), EnumSet.of(ActorFlags.SADDLED))) {
                doReturn(flags).when(horse).entityFlags();
                fixture.vehicles.refresh();
                assertNull(fixture.vehicles.context().vehicle());
                doReturn(EnumSet.of(ActorFlags.TAMED, ActorFlags.SADDLED)).when(horse).entityFlags();
                fixture.vehicles.refresh();
                assertTrue(fixture.vehicles.context().vehicle() != null);
            }
            when(fixture.info.getClientState()).thenReturn(State.CONFIGURATION);
            fixture.vehicles.refresh();
            assertNull(fixture.vehicles.context().vehicle());
            when(fixture.info.getClientState()).thenReturn(State.PLAY);
            fixture.vehicles.refresh();
            assertTrue(fixture.vehicles.context().vehicle() != null);
            when(fixture.info.getServerState()).thenReturn(State.CONFIGURATION);
            fixture.vehicles.refresh();
            assertNull(fixture.vehicles.context().vehicle());
        }
    }

    @Test
    void joinedPlayCapabilityReregistrationRepublishesTheSameContextWithoutRenewingEpoch() throws Exception {
        try (Fixture fixture = new Fixture(true, true, true, false)) {
            fixture.mount(EntityTypes26_3.OAK_BOAT);
            fixture.vehicles.sendSnapshot();
            assertFalse(fixture.vehicles.enabled());
            assertNull(fixture.vehicles.context().vehicle());
            fixture.tracker.markNativeActorsJoined();
            fixture.inputs.markJoined();
            fixture.inputs.sendSnapshot();
            final var context = fixture.vehicles.context();
            assertTrue(context.vehicle() != null);
            final int published = fixture.corrections.size();
            final var bytes = Unpooled.buffer();
            try {
                Types.STRING.write(bytes, "minecraft:register");
                bytes.writeBytes(VehiclePredictionContext.CHANNEL.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_PAYLOAD, bytes, fixture.user);
                MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
                assertTrue(fixture.corrections.size() > published);
                final PacketWrapper contextPacket = fixture.corrections.getLast();
                contextPacket.writeToBuffer(bytes.clear());
                Types.VAR_INT.readPrimitive(bytes);
                Types.STRING.read(bytes);
                assertEquals(context, VehiclePredictionContext.TYPE.read(bytes));
                assertEquals(context, fixture.vehicles.context());
            } finally {
                bytes.release();
            }
        }
    }

    @Test
    void withdrawingPredictionCapabilityDiscardsPendingWithoutRebindingItsFrame() throws Exception {
        for (boolean tickWhileWithdrawn : new boolean[] {false, true}) {
            try (Fixture fixture = new Fixture()) {
                fixture.player.abilities().abilityLayers().get(SerializedAbilitiesData_SerializedAbilitiesLayer.Base).setAbility(AbilitiesIndex.Flying, true);
                fixture.accept(prediction(10, fixture.player.javaPosition()));
                final Input accepted = fixture.tick();
                assertEquals(10, fixture.predictions.clientFrame(accepted.tick()));
                fixture.accept(prediction(11, fixture.player.javaPosition()));
                fixture.capability("minecraft:unregister", PlayerInputPermissions.CHANNEL);
                if (tickWhileWithdrawn) {
                    final Input withdrawn = fixture.tick();
                    assertEquals(Position3f.ZERO, withdrawn.velocity());
                    assertEquals(-1, fixture.predictions.clientFrame(withdrawn.tick()));
                }
                fixture.capability("minecraft:register", PlayerInputPermissions.CHANNEL);
                final Input restored = fixture.tick();
                assertEquals(Position3f.ZERO, restored.velocity());
                assertEquals(-1, fixture.predictions.clientFrame(restored.tick()));
                fixture.accept(prediction(11, fixture.player.javaPosition()));
                final Input replayed = fixture.tick();
                assertEquals(Position3f.ZERO, replayed.velocity());
                assertEquals(-1, fixture.predictions.clientFrame(replayed.tick()));
                fixture.accept(prediction(12, fixture.player.javaPosition()));
                final Input next = fixture.tick();
                assertEquals(prediction(12, fixture.player.javaPosition()).motion(), next.velocity());
                assertEquals(12, fixture.predictions.clientFrame(next.tick()));
                assertEquals(10, fixture.predictions.clientFrame(accepted.tick()));
            }
        }
    }

    @Test
    void unrelatedCapabilityChangesPreservePendingCompletedPhysics() throws Exception {
        try (Fixture fixture = new Fixture()) {
            final PlayerPrediction completed = prediction(1, fixture.player.javaPosition());
            fixture.accept(completed);
            fixture.capability("minecraft:unregister", VehiclePredictionContext.CHANNEL);
            fixture.capability("minecraft:register", PlayerInputPermissions.CHANNEL);
            final Input accepted = fixture.tick();
            assertEquals(completed.motion(), accepted.velocity());
            assertEquals(1, fixture.predictions.clientFrame(accepted.tick()));
        }
    }

    private static Stream<Position3f> floatPositions() {
        return Stream.of(new Position3f(-0.0001F, -64F, 0.0001F), new Position3f(7F, 0F, -7F),
                new Position3f(16384F, 255.99997F, -16384F), new Position3f(16777216F, 320F, -16777216F));
    }

    private static PlayerPrediction prediction(final long frame, final Position3f feet) {
        return new PlayerPrediction(frame, feet, new Position3f(0.03125F, -0.0625F, -0.03125F),
                PlayerPosture.STANDING, false, false, false, false, 1F);
    }

    private record Input(Position3f position, Position3f velocity, long tick, Long vehicleId, Set<PlayerAuthInputData> flags) { }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            ClientPlayerPackets.register(this);
        }

        private void correct(final PacketWrapper wrapper) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, wrapper.getId());
            mapping.applyType(wrapper);
            mapping.handler().handle(wrapper);
        }

        private void translate(final PacketWrapper wrapper) throws Exception {
            final var mapping = this.serverboundMappings.mappedPacket(State.PLAY, wrapper.getId());
            mapping.applyType(wrapper);
            mapping.handler().handle(wrapper);
        }

    }

    private static final class Fixture implements AutoCloseable {

        private final UserConnection user = mock(UserConnection.class);
        private final ProtocolInfo info = mock(ProtocolInfo.class, RETURNS_DEEP_STUBS);
        private final ViaManager manager = mock(ViaManager.class);
        private final MockedStatic<Via> via = mockStatic(Via.class);
        private final MockedStatic<PacketWrapper> wrappers = mockStatic(PacketWrapper.class);
        private final PlayerPredictionStorage predictions = new PlayerPredictionStorage();
        private final PlayerInputStorage inputs = new PlayerInputStorage(this.user);
        private final VehiclePredictionStorage vehicles = new VehiclePredictionStorage(this.user);
        private final ChannelStorage channels = new ChannelStorage();
        private final EntityTracker tracker = new EntityTracker(this.user);
        private final ChunkTracker chunks = mock(ChunkTracker.class);
        private final InventoryTracker inventory = mock(InventoryTracker.class, RETURNS_DEEP_STUBS);
        private final ClientPlayerEntity player;
        private final TestProtocol protocol = new TestProtocol();
        private final List<PacketWrapper> corrections = new ArrayList<>();

        private Fixture() {
            this(true);
        }

        private Fixture(final boolean negotiated) {
            this(negotiated, true);
        }

        private Fixture(final boolean negotiated, final boolean spawned) {
            this(negotiated, spawned, false);
        }

        private Fixture(final boolean negotiated, final boolean spawned, final boolean vehicleEnabled) {
            this(negotiated, spawned, vehicleEnabled, true);
        }

        private Fixture(final boolean negotiated, final boolean spawned, final boolean vehicleEnabled, final boolean joined) {
            this.via.when(Via::getManager).thenReturn(this.manager);
            final ViaProviders providers = mock(ViaProviders.class);
            when(this.manager.getProviders()).thenReturn(providers);
            when(providers.get(EmoteProvider.class)).thenReturn(mock(EmoteProvider.class));
            when(this.user.getProtocolInfo()).thenReturn(this.info);
            when(this.info.getClientState()).thenReturn(State.PLAY);
            when(this.info.getServerState()).thenReturn(State.PLAY);
            when(this.user.get(EntityTracker.class)).thenReturn(this.tracker);
            when(this.user.get(PlayerPredictionStorage.class)).thenReturn(this.predictions);
            when(this.user.has(PlayerPredictionStorage.class)).thenReturn(true);
            when(this.user.get(VehiclePredictionStorage.class)).thenReturn(this.vehicles);
            when(this.user.has(VehiclePredictionStorage.class)).thenReturn(true);
            when(this.user.get(PlayerInputStorage.class)).thenReturn(this.inputs);
            when(this.user.get(ChannelStorage.class)).thenReturn(this.channels);
            when(this.user.get(NativeSkinStorage.class)).thenReturn(mock(NativeSkinStorage.class));
            when(this.user.get(HudVisibilityStorage.class)).thenReturn(mock(HudVisibilityStorage.class));
            when(this.user.get(CameraEffectsStorage.class)).thenReturn(mock(CameraEffectsStorage.class));
            when(this.user.get(ChunkTracker.class)).thenReturn(this.chunks);
            when(this.user.get(GameSessionStorage.class)).thenReturn(mock(GameSessionStorage.class));
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            when(this.user.get(InventoryTransactionRewriter.class)).thenReturn(mock(InventoryTransactionRewriter.class));
            when(this.inventory.getArmorContainer().getItem(anyInt())).thenReturn(new BedrockItem(0));
            this.wrappers.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(call -> {
                final PacketWrapperImpl wrapper = spy(new PacketWrapperImpl(call.getArgument(0), null, this.user));
                doAnswer(sent -> {
                    this.corrections.add(wrapper);
                    return null;
                }).when(wrapper).send(eq(BedrockProtocol.class));
                return wrapper;
            });
            if (negotiated) {
                this.channels.addChannels(List.of(PlayerInputPermissions.CHANNEL));
            }
            if (vehicleEnabled) {
                this.channels.addChannels(List.of(VehiclePredictionContext.CHANNEL, NativeActorMessage.CURRENT_CHANNEL));
            }
            this.player = this.tracker.addEntity(spy(new ClientPlayerEntity(this.user, 1, UUID.randomUUID(),
                    new PlayerAbilities(1, (byte) 0, (byte) 0))), false);
            doNothing().when(this.player).sendInteractionRanges();
            if (spawned) {
                this.player.setInitiallySpawned();
            }
            this.player.setPosition(new Position3f(0F, 64F + this.player.eyeOffset(), 0F));
            if (vehicleEnabled && joined) {
                this.tracker.markNativeActorsJoined();
            }
        }

        private void accept(final PlayerPrediction prediction) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.STRING.write(bytes, PlayerPrediction.CHANNEL);
                PlayerPrediction.TYPE.write(bytes, prediction);
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_PAYLOAD, bytes, this.user);
                MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(wrapper);
                assertTrue(wrapper.isCancelled());
                assertEquals(this.channels.hasChannel(PlayerInputPermissions.CHANNEL), !bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private Entity mount(final EntityTypes26_3 type) {
            final Entity created = type.isOrHasParent(EntityTypes26_3.ABSTRACT_HORSE)
                    ? new AbstractHorseEntity(this.user, 2, 3, "minecraft:horse", 2, UUID.randomUUID(), type)
                    : new BoatEntity(this.user, 2, 3, "minecraft:boat", 2, UUID.randomUUID(), type);
            final Entity vehicle;
            if (type.isOrHasParent(EntityTypes26_3.ABSTRACT_HORSE)) {
                vehicle = spy(created);
                doReturn(EnumSet.of(ActorFlags.TAMED, ActorFlags.SADDLED)).when(vehicle).entityFlags();
            } else {
                vehicle = created;
            }
            this.tracker.addEntity(vehicle, false);
            vehicle.setPosition(new Position3f(6F, 62F + vehicle.eyeOffset(), -10F));
            vehicle.addPrimaryPassenger(this.player.uniqueId());
            this.player.setMountEntityRuntimeId(vehicle.runtimeId());
            return vehicle;
        }

        private void unregisterVehicle() throws Exception {
            this.capability("minecraft:unregister", VehiclePredictionContext.CHANNEL);
        }

        private void capability(final String operation, final String channel) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.STRING.write(bytes, operation);
                bytes.writeBytes(channel.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_PAYLOAD, bytes, this.user);
                MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void acceptVehicle(final VehiclePrediction prediction) throws Exception {
            this.acceptVehicle(prediction, false);
        }

        private void acceptVehicle(final VehiclePrediction prediction, final boolean trailing) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.STRING.write(bytes, VehiclePrediction.CHANNEL);
                VehiclePrediction.TYPE.write(bytes, prediction);
                if (trailing) {
                    bytes.writeByte(0);
                }
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.CUSTOM_PAYLOAD, bytes, this.user);
                MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(wrapper);
                assertTrue(wrapper.isCancelled());
                assertEquals(this.vehicles.enabled(), !bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void vehicleMove(final Position3f position) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.DOUBLE.write(bytes, (double) position.x());
                Types.DOUBLE.write(bytes, (double) position.y());
                Types.DOUBLE.write(bytes, (double) position.z());
                Types.FLOAT.write(bytes, 0F);
                Types.FLOAT.write(bytes, 0F);
                Types.BOOLEAN.write(bytes, false);
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.MOVE_VEHICLE, bytes, this.user);
                this.protocol.translate(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void correctVehicle(final Position3f position) throws Exception {
            this.correct(position, 1);
        }

        private void abilities(final byte flags) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.BYTE.write(bytes, flags);
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.PLAYER_ABILITIES, bytes, this.user);
                this.protocol.translate(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void input(final byte flags) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.BYTE.write(bytes, flags);
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.PLAYER_INPUT, bytes, this.user);
                this.protocol.translate(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void move(final Position3f feet) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.DOUBLE.write(bytes, (double) feet.x());
                Types.DOUBLE.write(bytes, (double) feet.y());
                Types.DOUBLE.write(bytes, (double) feet.z());
                Types.UNSIGNED_BYTE.write(bytes, (short) 0);
                final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.MOVE_PLAYER_POS, bytes, this.user);
                this.protocol.translate(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(bytes.isReadable());
            } finally {
                bytes.release();
            }
        }

        private void correct(final Position3f position) throws Exception {
            this.correct(position, 0);
        }

        private void correct(final Position3f position, final int rewindType) throws Exception {
            this.correct(position, rewindType, Position3f.ZERO);
        }

        private PacketWrapper correct(final Position3f position, final int rewindType, final Position3f velocity) throws Exception {
            return this.correct(position, rewindType, velocity, new Position2f(0F, 0F), null);
        }

        private PacketWrapper correct(final Position3f position, final int rewindType, final Position3f velocity,
                                      final Position2f rotation, final Float angular) throws Exception {
            final var bytes = Unpooled.buffer();
            try {
                Types.BYTE.write(bytes, (byte) rewindType);
                BedrockTypes.POSITION_3F.write(bytes, position);
                BedrockTypes.POSITION_3F.write(bytes, velocity);
                BedrockTypes.POSITION_2F.write(bytes, rotation);
                Types.BOOLEAN.write(bytes, angular != null);
                if (angular != null) {
                    BedrockTypes.FLOAT_LE.write(bytes, angular);
                }
                Types.BOOLEAN.write(bytes, false);
                BedrockTypes.UNSIGNED_VAR_LONG.write(bytes, 1L);
                final PacketWrapper wrapper = new PacketWrapperImpl(ClientboundBedrockPackets.CORRECT_PLAYER_MOVE_PREDICTION, bytes, this.user);
                this.protocol.correct(wrapper);
                assertFalse(bytes.isReadable());
                return wrapper;
            } finally {
                bytes.release();
            }
        }

        private Input tick() throws Exception {
            final PacketWrapper wrapper = new PacketWrapperImpl(ServerboundPackets26_3.CLIENT_TICK_END, null, this.user);
            this.protocol.translate(wrapper);
            if (wrapper.isCancelled()) {
                return null;
            }
            final var bytes = Unpooled.buffer();
            try {
                wrapper.writeToBuffer(bytes);
                assertEquals(ServerboundBedrockPackets.PLAYER_AUTH_INPUT.getId(), Types.VAR_INT.readPrimitive(bytes));
                BedrockTypes.FLOAT_LE.read(bytes);
                BedrockTypes.FLOAT_LE.read(bytes);
                final Position3f position = BedrockTypes.POSITION_3F.read(bytes);
                BedrockTypes.POSITION_2F.read(bytes);
                BedrockTypes.FLOAT_LE.read(bytes);
                final int count = BedrockTypes.UNSIGNED_VAR_INT.read(bytes);
                final Set<PlayerAuthInputData> flags = EnumSet.noneOf(PlayerAuthInputData.class);
                for (int i = 0; i < count; i++) {
                    flags.add(PlayerAuthInputData.getByValue(BedrockTypes.VAR_INT.read(bytes)));
                }
                for (int i = 0; i < 3; i++) {
                    BedrockTypes.VAR_INT.read(bytes);
                }
                BedrockTypes.FLOAT_LE.read(bytes);
                BedrockTypes.FLOAT_LE.read(bytes);
                final long tick = BedrockTypes.UNSIGNED_VAR_LONG.read(bytes);
                final Position3f velocity = BedrockTypes.POSITION_3F.read(bytes);
                for (int i = 0; i < 3; i++) {
                    assertFalse(Types.BOOLEAN.read(bytes));
                }
                if (Types.BOOLEAN.read(bytes)) {
                    BedrockTypes.POSITION_2F.read(bytes);
                }
                final Long vehicleId = Types.BOOLEAN.read(bytes) ? BedrockTypes.VAR_LONG.read(bytes) : null;
                BedrockTypes.POSITION_2F.read(bytes);
                BedrockTypes.POSITION_3F.read(bytes);
                BedrockTypes.POSITION_2F.read(bytes);
                assertFalse(bytes.isReadable());
                return new Input(position, velocity, tick, vehicleId, flags);
            } finally {
                bytes.release();
            }
        }

        @Override
        public void close() {
            this.wrappers.close();
            this.via.close();
        }

    }

}
