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
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.java.Relative;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerActionType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ComplexInventoryTransaction_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.HandSlot;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUseActionType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUseTriggerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUsePredictedResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUseClientCooldownState;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.types.inventory.InventoryTransactionPacketType;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.List;
import java.util.ArrayList;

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

    @Test
    void glideCorrectionWritesServerVelocityAsAbsoluteJavaVelocity() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final ClientPlayerEntity player = new ClientPlayerEntity(user, 1, UUID.randomUUID(),
                new PlayerAbilities(1, (byte) 0, (byte) 0));
        player.setPosition(new Position3f(3F, 64F, 5F));
        final PacketWrapper packet = new PacketWrapperImpl(ClientboundPackets26_3.PLAYER_POSITION,
                Unpooled.buffer(), user);

        player.writePlayerPositionPacketToClient(packet, Relative.ROTATION, true,
                new Position3f(0.4F, 0.1F, -0.2F));

        assertEquals(0.4F, packet.get(Types.DOUBLE, 3).floatValue());
        assertEquals(0.1F, packet.get(Types.DOUBLE, 4).floatValue());
        assertEquals(-0.2F, packet.get(Types.DOUBLE, 5).floatValue());
        assertEquals(Relative.Y_ROT.getBit() | Relative.X_ROT.getBit(),
                packet.get(Types.INT, 0));
    }

    private static ClientPlayerEntity player() {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        return new ClientPlayerEntity(user, 1, UUID.randomUUID(), new PlayerAbilities(1, (byte) 0, (byte) 0));
    }

    @Test
    void flightUsesFollowGlideInputAsStandalonePacketsWithoutReplacingMining() {
        final ClientPlayerEntity player = player();
        player.addAuthInputData(PlayerAuthInputData.StartGliding);
        final BedrockInventoryTransaction mining = new BedrockInventoryTransaction(
                0, null, null, ComplexInventoryTransaction_Type.ItemUseTransaction,
                new InventoryTransactionData.UseItemTransactionData(
                        ItemUseActionType.Destroy, ItemUseTriggerType.Player_Input,
                        new BlockPosition(1, 2, 3), 0, 2, HandSlot.Mainhand,
                        new BedrockItem(1), Position3f.ZERO, Position3f.ZERO, 0,
                        ItemUsePredictedResult.Success, ItemUseClientCooldownState.Off));
        player.setAuthInputItemInteraction(mining);
        for (HandSlot hand : HandSlot.values()) {
            player.pendingFlightItemUses().addLast(new BedrockInventoryTransaction(
                    0, null, null, ComplexInventoryTransaction_Type.ItemUseTransaction,
                    new InventoryTransactionData.UseItemTransactionData(
                            ItemUseActionType.Use, ItemUseTriggerType.Player_Input,
                            new BlockPosition(0, 0, 0), 255, 2, hand,
                            new BedrockItem(12), Position3f.ZERO, Position3f.ZERO, 0,
                            ItemUsePredictedResult.Success, ItemUseClientCooldownState.Off)));
        }
        final List<SentPacket> emitted = new ArrayList<>();
        final PacketWrapper input = capturedPacket(ServerboundBedrockPackets.PLAYER_AUTH_INPUT, emitted);
        ClientPlayerPackets.flushFlightItemUses(input, player,
                new InventoryTransactionPacketType(() -> null, null));

        assertEquals(List.of(ServerboundBedrockPackets.PLAYER_AUTH_INPUT,
                        ServerboundBedrockPackets.INVENTORY_TRANSACTION,
                        ServerboundBedrockPackets.INVENTORY_TRANSACTION),
                emitted.stream().map(SentPacket::type).toList());
        assertEquals(List.of(HandSlot.Mainhand, HandSlot.Offhand),
                emitted.subList(1, 3).stream().map(packet ->
                        ((InventoryTransactionData.UseItemTransactionData) packet.transaction().transactionData()).handSlot()).toList());
        assertEquals(mining, player.authInputItemInteraction());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StartGliding));
        assertTrue(player.pendingFlightItemUses().isEmpty());
        ClientPlayerPackets.flushFlightItemUses(input, player, null);
        assertEquals(3, emitted.size());
    }

    private static PacketWrapper capturedPacket(final PacketType type, final List<SentPacket> emitted) {
        final BedrockInventoryTransaction[] transaction = new BedrockInventoryTransaction[1];
        return (PacketWrapper) Proxy.newProxyInstance(PacketWrapper.class.getClassLoader(),
                new Class<?>[]{PacketWrapper.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "create" -> {
                            return capturedPacket((PacketType) args[0], emitted);
                        }
                        case "write" -> transaction[0] = (BedrockInventoryTransaction) args[1];
                        case "sendToServer" -> emitted.add(new SentPacket(type, transaction[0]));
                    }
                    return null;
                });
    }

    private record SentPacket(PacketType type, BedrockInventoryTransaction transaction) { }

}
