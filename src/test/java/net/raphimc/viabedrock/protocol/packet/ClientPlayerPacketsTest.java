/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.IntTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerActionType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientPlayerPacketsTest {

    @Test
    void creativeMiningPredictsTheBreakWithoutQueuingCreativeAction() {
        final BlockPosition position = new BlockPosition(3, 64, 5);
        final ClientPlayerEntity creative = player();
        ClientPlayerPackets.queueStartDestroyAction(creative, position, Direction.NORTH, true);
        assertEquals(List.of(PlayerActionType.StartDestroyBlock, PlayerActionType.PredictDestroyBlock),
                creative.authInputBlockActions().stream().map(ClientPlayerEntity.AuthInputBlockAction::action).toList());
        assertNull(creative.blockBreakingInfo());

        final ClientPlayerEntity survival = player();
        ClientPlayerPackets.queueStartDestroyAction(survival, position, Direction.NORTH, false);
        assertEquals(PlayerActionType.StartDestroyBlock,
                survival.authInputBlockActions().get(0).action());
        assertEquals(position, survival.blockBreakingInfo().position());
    }

    @Test
    void completedMiningClosesInTheFollowingInputBeforeStartingAgain() {
        final ClientPlayerEntity player = player();
        final BlockPosition completed = new BlockPosition(3, 64, 5);
        final BlockPosition next = new BlockPosition(4, 64, 5);
        ClientPlayerPackets.queueCompletedDestroyActions(player, completed, Direction.NORTH);
        assertEquals(List.of(PlayerActionType.ContinueDestroyBlock, PlayerActionType.PredictDestroyBlock),
                player.authInputBlockActions().stream().map(ClientPlayerEntity.AuthInputBlockAction::action).toList());

        player.completeAuthInputFrame();
        ClientPlayerPackets.queueStartDestroyAction(player, next, Direction.EAST, false);
        ClientPlayerPackets.updateDestroyDirection(player, next, Direction.SOUTH, true);
        assertTrue(player.authInputData().contains(PlayerAuthInputData.PerformBlockActions));
        assertEquals(List.of(PlayerActionType.AbortDestroyBlock),
                player.authInputBlockActions().stream().map(ClientPlayerEntity.AuthInputBlockAction::action).toList());
        assertEquals(completed, player.authInputBlockActions().getFirst().position());
        assertNull(player.blockBreakingInfo());

        player.completeAuthInputFrame();
        assertEquals(List.of(PlayerActionType.StartDestroyBlock),
                player.authInputBlockActions().stream().map(ClientPlayerEntity.AuthInputBlockAction::action).toList());
        assertEquals(next, player.authInputBlockActions().getFirst().position());
        assertEquals(next, player.blockBreakingInfo().position());
        assertEquals(Direction.SOUTH.ordinal(), player.authInputBlockActions().getFirst().direction());
        player.completeAuthInputFrame();
        assertTrue(player.authInputBlockActions().isEmpty());
        assertFalse(player.authInputData().contains(PlayerAuthInputData.PerformBlockActions));
    }

    @Test
    void releaseCancelsPendingStartAfterCompletion() {
        final ClientPlayerEntity player = player();
        final BlockPosition position = new BlockPosition(3, 64, 5);
        ClientPlayerPackets.queueCompletedDestroyActions(player, position, Direction.NORTH);
        ClientPlayerPackets.queueStartDestroyAction(player, position, Direction.NORTH, false);
        player.completeAuthInputFrame();
        player.setBlockBreakingInfo(null);
        player.completeAuthInputFrame();
        assertTrue(player.authInputBlockActions().isEmpty());
        assertNull(player.blockBreakingInfo());
    }

    @Test
    void miningPredictionDamagesHeldToolCopy() {
        final CompoundTag tag = new CompoundTag();
        tag.put("Damage", new IntTag(9));
        final BedrockItem held = new BedrockItem(1, (short) 0, (byte) 1, tag);

        final BedrockItem predicted = ClientPlayerPackets.predictedMinedItem(held, true);

        assertEquals(9, held.tag().getIntTag("Damage").asInt());
        assertEquals(10, predicted.tag().getIntTag("Damage").asInt());
        assertNull(ClientPlayerPackets.predictedMinedItem(new BedrockItem(2), false));
    }

    @Test
    void pristineDurableToolStartsAtOneDamage() {
        final BedrockItem pristine = new BedrockItem(1);

        final BedrockItem predicted = ClientPlayerPackets.predictedMinedItem(pristine, true);

        assertNull(pristine.tag());
        assertEquals(1, predicted.tag().getIntTag("Damage").asInt());
    }

    @Test
    void miningRequestSetsAndClearsTheAuthInputPresenceFlag() {
        final ClientPlayerEntity player = player();
        final ItemStackRequestInfo request = new ItemStackRequestInfo(-3,
                List.of(new ItemStackRequestAction.MineBlockAction(0, 1, 12)),
                List.of(), TextProcessingEventOrigin.unknown);

        player.setAuthInputItemStackRequest(request);
        assertTrue(player.authInputData().contains(PlayerAuthInputData.PerformItemStackRequest));

        player.setAuthInputItemStackRequest(null);
        assertFalse(player.authInputData().contains(PlayerAuthInputData.PerformItemStackRequest));
    }

    @Test
    void changingDestroyFaceUpdatesActiveMiningAndForwardsServerAuthoritativeInput() {
        final ClientPlayerEntity player = player();
        final BlockPosition position = new BlockPosition(3, 64, 5);
        player.setBlockBreakingInfo(new ClientPlayerEntity.BlockBreakingInfo(position, Direction.NORTH));

        ClientPlayerPackets.updateDestroyDirection(player, position, Direction.EAST, true);

        assertEquals(Direction.EAST, player.blockBreakingInfo().direction());
        assertEquals(1, player.authInputBlockActions().size());
        final ClientPlayerEntity.AuthInputBlockAction action = player.authInputBlockActions().get(0);
        assertEquals(PlayerActionType.ContinueDestroyBlock, action.action());
        assertEquals(position, action.position());
        assertEquals(Direction.EAST.ordinal(), action.direction());
    }

    @Test
    void changingDestroyFaceKeepsClientAuthoritativeMiningForNextSwing() {
        final ClientPlayerEntity player = player();
        final BlockPosition position = new BlockPosition(3, 64, 5);
        player.setBlockBreakingInfo(new ClientPlayerEntity.BlockBreakingInfo(position, Direction.NORTH));

        ClientPlayerPackets.updateDestroyDirection(player, position, Direction.EAST, false);

        assertEquals(Direction.EAST, player.blockBreakingInfo().direction());
        assertTrue(player.authInputBlockActions().isEmpty());
    }

    @Test
    void staleDestroyFaceDoesNotStartAnotherBlock() {
        final ClientPlayerEntity player = player();
        final BlockPosition position = new BlockPosition(3, 64, 5);
        player.setBlockBreakingInfo(new ClientPlayerEntity.BlockBreakingInfo(position, Direction.NORTH));

        ClientPlayerPackets.updateDestroyDirection(player, new BlockPosition(4, 64, 5), Direction.EAST, true);

        assertEquals(Direction.NORTH, player.blockBreakingInfo().direction());
        assertTrue(player.authInputBlockActions().isEmpty());
    }

    @Test
    void shieldUseKeepsBedrockSneakActiveAcrossPhysicalSneakChanges() {
        final ClientPlayerEntity player = player();
        player.setShieldBlockingHand(InteractionHand.OFF_HAND);
        player.updateBedrockSneakingInput(player.isSneaking());
        assertTrue(player.isBedrockSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StartSneaking));
        assertTrue(player.authInputData().contains(PlayerAuthInputData.Sneaking));

        player.authInputData().clear();
        player.setSneaking(true);
        player.updateBedrockSneakingInput(player.isSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.Sneaking));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.StartSneaking));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.StopSneaking));

        player.authInputData().clear();
        player.setShieldBlockingHand(null);
        player.updateBedrockSneakingInput(player.isSneaking());
        assertTrue(player.isBedrockSneaking());
        assertFalse(player.authInputData().contains(PlayerAuthInputData.StopSneaking));

        player.authInputData().clear();
        player.setSneaking(false);
        player.updateBedrockSneakingInput(player.isSneaking());
        assertFalse(player.isBedrockSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StopSneaking));
    }

    @Test
    void releasingShieldUseStopsBedrockSneakWithoutPhysicalCrouch() {
        final ClientPlayerEntity player = player();
        player.setShieldBlockingHand(InteractionHand.MAIN_HAND);
        player.updateBedrockSneakingInput(player.isSneaking());
        player.authInputData().clear();

        player.setShieldBlockingHand(null);
        player.updateBedrockSneakingInput(player.isSneaking());

        assertFalse(player.isBedrockSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StopSneaking));
        assertFalse(player.isSneaking());
    }

    @Test
    void forcedCrouchingDoesNotInventPhysicalSneakInput() {
        final ClientPlayerEntity player = player();
        player.updateBedrockSneakingInput(true);
        assertTrue(player.isBedrockSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StartSneaking));
        assertTrue(player.authInputData().contains(PlayerAuthInputData.Sneaking));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.SneakDown));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.WantDown));

        player.authInputData().clear();
        player.setSneaking(true);
        player.updateBedrockSneakingInput(false);
        assertFalse(player.isBedrockSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StopSneaking));
        assertTrue(player.authInputData().contains(PlayerAuthInputData.SneakDown));
        assertTrue(player.authInputData().contains(PlayerAuthInputData.WantDown));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.Sneaking));
    }

    @Test
    void vehicleMovementUsesVehicleDeltaAndResetsOnDismount() {
        final ClientPlayerEntity player = player();
        final Entity boat = new Entity(null, 12, 13, "minecraft:boat", 14, UUID.randomUUID(), EntityTypes26_3.OAK_BOAT);
        boat.setPosition(new Position3f(3F, 64F, 5F));
        player.setMountEntityRuntimeId(boat.runtimeId());

        assertEquals(Position3f.ZERO, player.vehiclePositionDelta(boat));
        boat.setPosition(new Position3f(3.5F, 64F, 6F));
        assertEquals(new Position3f(0.5F, 0F, 1F), player.vehiclePositionDelta(boat));

        player.setMountEntityRuntimeId(-1);
        player.setMountEntityRuntimeId(boat.runtimeId());
        assertEquals(Position3f.ZERO, player.vehiclePositionDelta(boat));
    }

    @Test
    void openInventoryTargetsTheVehicleWhenMounted() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final ClientPlayerEntity player = new ClientPlayerEntity(user, 1, UUID.randomUUID(),
                new PlayerAbilities(1, (byte) 0, (byte) 0));
        final PacketWrapper ownInventory = new PacketWrapperImpl(ServerboundBedrockPackets.INTERACT,
                Unpooled.buffer(), user);
        ClientPlayerPackets.writeOpenInventoryInteraction(ownInventory, player);

        assertEquals(6,
                ownInventory.get(Types.UNSIGNED_BYTE, 0).intValue());
        assertEquals(player.runtimeId(), ownInventory.get(BedrockTypes.UNSIGNED_VAR_LONG, 0));
        assertNull(ownInventory.get(BedrockTypes.OPTIONAL_POSITION_3F, 0));

        player.setMountEntityRuntimeId(42);
        final PacketWrapper vehicleInventory = new PacketWrapperImpl(ServerboundBedrockPackets.INTERACT,
                Unpooled.buffer(), user);
        ClientPlayerPackets.writeOpenInventoryInteraction(vehicleInventory, player);

        assertEquals(42L, vehicleInventory.get(BedrockTypes.UNSIGNED_VAR_LONG, 0));
    }

    @Test
    void paddleInputOnlyLastsForOneAuthInputTick() {
        final ClientPlayerEntity player = player();
        player.setPaddling(true, false);

        player.addPaddlingInput();
        assertTrue(player.authInputData().contains(PlayerAuthInputData.PaddlingLeft));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.PaddlingRight));

        player.authInputData().clear();
        player.addPaddlingInput();
        assertFalse(player.authInputData().contains(PlayerAuthInputData.PaddlingLeft));
    }

    private static ClientPlayerEntity player() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        return new ClientPlayerEntity(user, 1, UUID.randomUUID(), new PlayerAbilities(1, (byte) 0, (byte) 0));
    }

}
