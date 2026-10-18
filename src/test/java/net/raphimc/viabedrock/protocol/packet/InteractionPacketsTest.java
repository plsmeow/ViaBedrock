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

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.types.inventory.InventoryTransactionPacketType;
import java.util.ArrayList;
import java.util.List;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.HandSlot;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUseTriggerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemUsePredictedResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerID;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.InventorySourceType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PlayerAuthInputData;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.storage.InventoryRequestTracker;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.api.model.BlockUsePrediction;
import net.raphimc.viabedrock.api.model.ItemUsePrediction;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

class InteractionPacketsTest {

    @Test
    void refusedLocalPredictionSendsAirUseWithoutDebitingOrAllocatingLegacyIds() {
        final ClientPlayerEntity player = player();
        final InventoryTracker inventory = new InventoryTracker(user());
        final BedrockItem item = new BedrockItem(1);
        item.setAmount(4);
        item.setNetId(27);
        final var refused = InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                0, item, "minecraft:ender_pearl", false, new ItemUsePrediction(7, false));
        assertEquals(0, refused.legacyRequestId());
        assertNull(refused.actions());
        assertNull(refused.legacySlots());
        final var held = (InventoryTransactionData.UseItemTransactionData) refused.transactionData();
        assertEquals(4, held.itemInHand().amount());
        assertNull(held.itemInHand().netId());
        assertEquals(4, item.amount());
        assertEquals(27, item.netId());
        final PacketWrapper nativePacket = mock(PacketWrapper.class);
        try (var javaPackets = mockStatic(PacketWrapper.class)) {
            InteractionPackets.writeItemUse(nativePacket, new InventoryTransactionPacketType(() -> null, null),
                    refused, inventory.getInventoryContainer());
            javaPackets.verifyNoInteractions();
        }

        final var accepted = InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                0, item, "minecraft:ender_pearl", false, new ItemUsePrediction(8, true));
        assertEquals(-4, accepted.legacyRequestId());
        assertEquals(4, accepted.actions().getFirst().fromItem().amount());
        assertEquals(3, accepted.actions().getFirst().toItem().amount());
    }

    @Test
    void sustainedUseSignalsCoverFoodAndChargeItemsWithoutInstantRockets() {
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:apple", Set.of("minecraft:is_food")));
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:bow", Set.of()));
        assertTrue(InteractionPackets.isContinuousUseItem("minecraft:potion", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem("minecraft:firework_rocket", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem("minecraft:shield", Set.of()));
        assertFalse(InteractionPackets.isContinuousUseItem(null, Set.of()));
    }

    @Test
    void flightRocketIdentificationRequiresGliding() {
        assertTrue(InteractionPackets.isFlightRocket("minecraft:firework_rocket", true));
        assertFalse(InteractionPackets.isFlightRocket("minecraft:firework_rocket", false));
        assertFalse(InteractionPackets.isFlightRocket("minecraft:firework_star", true));
    }

    @Test
    void javaOffhandFallbackDoesNotStartConsumptionOrQueueFlightBoost() {
        final ClientPlayerEntity player = player();
        player.setGliding(true);
        final BedrockItem item = new BedrockItem(1);
        assertNull(InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.OFF_HAND,
                2, item, "minecraft:firework_rocket", false));
        assertTrue(player.pendingFlightItemUses().isEmpty());
        assertTrue(player.authInputData().isEmpty());

        assertNull(InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.OFF_HAND,
                2, item, "minecraft:apple", true));
        assertTrue(player.authInputData().isEmpty());
        assertFalse(player.isShieldBlocking());
    }

    @Test
    void offhandShieldUseBlocksThroughSneakingWithoutAnInventoryTransaction() {
        final ClientPlayerEntity player = player();
        assertNull(InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.OFF_HAND,
                2, new BedrockItem(1), "minecraft:shield", false));
        assertEquals(InteractionHand.OFF_HAND, player.shieldBlockingHand());
        player.updateBedrockSneakingInput(player.isSneaking());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StartSneaking));
        assertTrue(player.authInputData().contains(PlayerAuthInputData.Sneaking));
        assertFalse(player.authInputData().contains(PlayerAuthInputData.StartUsingItem));
        assertTrue(player.pendingFlightItemUses().isEmpty());
    }

    @Test
    void mainhandConsumptionAndFlightBoostKeepTheirNativeRoutes() {
        final ClientPlayerEntity player = player();
        final BedrockItem item = new BedrockItem(1);
        final var consumption = InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.MAIN_HAND,
                2, item, "minecraft:apple", true);
        assertNotNull(consumption);
        final var use = (InventoryTransactionData.UseItemTransactionData) consumption.transactionData();
        assertEquals(HandSlot.Mainhand, use.handSlot());
        assertEquals(2, use.hotbarSlot());
        assertTrue(player.authInputData().contains(PlayerAuthInputData.StartUsingItem));

        player.authInputData().clear();
        player.setGliding(true);
        item.setAmount(3);
        item.setNetId(27);
        assertNull(InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.MAIN_HAND,
                2, item, "minecraft:firework_rocket", false));
        assertEquals(1, player.pendingFlightItemUses().size());
        final var rocket = (InventoryTransactionData.UseItemTransactionData)
                player.pendingFlightItemUses().getFirst().transactionData();
        assertEquals(HandSlot.Mainhand, rocket.handSlot());
        assertEquals(ItemUseTriggerType.Unknown, rocket.triggerType());
        assertEquals(ItemUsePredictedResult.Failure, rocket.predictedResult());
        final var actions = player.pendingFlightItemUses().getFirst().actions();
        assertEquals(1, actions.size());
        assertEquals(InventorySourceType.Container_Inventory, actions.get(0).source().type());
        assertEquals(ContainerID.CONTAINER_ID_INVENTORY.getValue(), actions.get(0).source().containerId());
        assertEquals(2, actions.get(0).slot());
        assertEquals(3, actions.get(0).fromItem().amount());
        assertEquals(2, actions.get(0).toItem().amount());
        assertEquals(3, rocket.itemInHand().amount());
        assertEquals(3, item.amount());
        assertEquals(27, item.netId());
        assertNull(actions.get(0).fromItem().netId());
        assertNull(actions.get(0).toItem().netId());
        assertNull(rocket.itemInHand().netId());
        assertTrue(player.authInputData().isEmpty());
    }

    @Test
    void finalFlightRocketPredictsAnEmptySlotWithoutConsumingTheHeldSnapshot() {
        final ClientPlayerEntity player = player();
        player.setGliding(true);
        final BedrockItem item = new BedrockItem(1);
        assertNull(InteractionPackets.beginItemUse(player, new InventoryTracker(user()), InteractionHand.MAIN_HAND,
                2, item, "minecraft:firework_rocket", false));
        final var action = player.pendingFlightItemUses().getFirst().actions().get(0);
        assertEquals(1, action.fromItem().amount());
        assertTrue(action.toItem().isEmpty());
        assertEquals(1, item.amount());
    }

    @Test
    void glideRocketLegacyIdsStaySeparateFromStackRequestsAndOtherSessions() {
        final ClientPlayerEntity player = player();
        player.setGliding(true);
        final InventoryRequestTracker requests = new InventoryRequestTracker(user());
        final InventoryTracker inventory = new InventoryTracker(user());
        final BedrockItem item = new BedrockItem(1);
        item.setAmount(3);
        assertEquals(-3, requests.nextRequestId());
        assertNull(InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                2, item, "minecraft:firework_rocket", false));
        final var first = player.pendingFlightItemUses().removeFirst();
        assertEquals(-4, first.legacyRequestId());
        assertEquals(1, first.legacySlots().size());
        assertEquals(ContainerEnumName.InventoryContainer, first.legacySlots().get(0).container());
        assertArrayEquals(new byte[]{2}, first.legacySlots().get(0).slots());
        assertEquals(-5, requests.nextRequestId());

        assertNull(InteractionPackets.beginItemUse(player, inventory, InteractionHand.OFF_HAND,
                2, item, "minecraft:firework_rocket", false));
        assertTrue(player.pendingFlightItemUses().isEmpty());
        assertNull(InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                2, item, "minecraft:firework_rocket", false));
        assertEquals(-6, player.pendingFlightItemUses().removeFirst().legacyRequestId());
        assertEquals(-7, requests.nextRequestId());
        final BedrockItem block = item.copy();
        block.setBlockRuntimeId(123);
        assertEquals(-8, InteractionPackets.blockPlacementPrediction(inventory, player.javaGameMode(),
                BlockUsePrediction.Result.PLACED, 2, block).requestId());
        assertEquals(-4, new InventoryTracker(user()).nextLegacyRequestId());
        assertFalse(requests.hasPending());
        assertEquals(3, item.amount());
    }

    @Test
    void throwableUsePreservesNativeConsumptionWhenSwitchingHotbarSlots() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
        try (var packets = mockStatic(PacketWrapper.class)) {
            packets.when(() -> PacketWrapper.create(ClientboundPackets26_3.CONTAINER_SET_SLOT, (UserConnection) null))
                    .thenReturn(mock(PacketWrapper.class));
            final ClientPlayerEntity player = player();
            final InventoryTracker inventory = new InventoryTracker(user());
            final InventoryContainer contents = new InventoryContainer(user()) {
                @Override
                public Item getJavaItem(final int slot) {
                    final var item = this.getItem(slot);
                    return item.isEmpty() ? StructuredItem.empty()
                            : new StructuredItem(1, item.amount(), new StructuredDataContainer());
                }

                @Override
                protected void onSlotChanged(final int slot, final BedrockItem previous, final BedrockItem current) {
                    // Observe local quantities without the fixture emitting equipment packets.
                }
            };
            final List<Integer> amountsAtSend = new ArrayList<>();
            final BedrockInventoryTransaction[] written = new BedrockInventoryTransaction[1];
            final PacketWrapper packet = (PacketWrapper) Proxy.newProxyInstance(PacketWrapper.class.getClassLoader(),
                    new Class<?>[]{PacketWrapper.class}, (proxy, method, args) -> {
                        if (method.getName().equals("write")) {
                            written[0] = (BedrockInventoryTransaction) args[1];
                        }
                        if (method.getName().equals("sendToServer")) {
                            final var use = (InventoryTransactionData.UseItemTransactionData) written[0].transactionData();
                            amountsAtSend.add(contents.getItem(use.hotbarSlot()).amount());
                        }
                        return null;
                    });
            final var type = new InventoryTransactionPacketType(() -> null, null);
            final BedrockItem pearl = new BedrockItem(425);
            pearl.setAmount(16);
            pearl.setNetId(27);
            contents.setItem(0, pearl);
            final var first = InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                    0, pearl, "minecraft:ender_pearl", false);
            assertEquals(-4, first.legacyRequestId());
            assertEquals(ContainerEnumName.InventoryContainer, first.legacySlots().getFirst().container());
            assertArrayEquals(new byte[]{0}, first.legacySlots().getFirst().slots());
            assertEquals(0, first.actions().getFirst().slot());
            assertEquals(16, first.actions().getFirst().fromItem().amount());
            assertEquals(15, first.actions().getFirst().toItem().amount());
            assertNull(first.actions().getFirst().fromItem().netId());
            assertNull(first.actions().getFirst().toItem().netId());
            assertNull(((InventoryTransactionData.UseItemTransactionData) first.transactionData()).itemInHand().netId());

            InteractionPackets.writeItemUse(packet, type, first, contents);
            assertEquals(15, contents.getItem(0).amount());
            assertEquals(27, contents.getItem(0).netId());

            final BedrockItem windCharge = new BedrockItem(882);
            windCharge.setNetId(28);
            contents.setItem(1, windCharge);
            final var second = InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                    1, windCharge, "minecraft:wind_charge", false);
            assertEquals(-6, second.legacyRequestId());
            assertArrayEquals(new byte[]{1}, second.legacySlots().getFirst().slots());
            assertEquals(1, second.actions().getFirst().slot());
            assertEquals(1, second.actions().getFirst().fromItem().amount());
            assertTrue(second.actions().getFirst().toItem().isEmpty());
            assertEquals(1, ((InventoryTransactionData.UseItemTransactionData) second.transactionData()).hotbarSlot());
            InteractionPackets.writeItemUse(packet, type, second, contents);
            assertTrue(contents.getItem(1).isEmpty());
            final var repeated = InteractionPackets.beginItemUse(player, inventory, InteractionHand.MAIN_HAND,
                    0, contents.getItem(0), "minecraft:ender_pearl", false);
            assertEquals(-8, repeated.legacyRequestId());
            assertEquals(15, repeated.actions().getFirst().fromItem().amount());
            assertEquals(14, repeated.actions().getFirst().toItem().amount());
            InteractionPackets.writeItemUse(packet, type, repeated, contents);
            assertEquals(14, contents.getItem(0).amount());
            assertEquals(27, contents.getItem(0).netId());
            assertEquals(List.of(16, 1, 15), amountsAtSend);
            assertTrue(player.pendingFlightItemUses().isEmpty());
            assertTrue(player.authInputData().isEmpty());
            assertEquals(16, pearl.amount());
            assertEquals(27, pearl.netId());
            assertEquals(1, windCharge.amount());
            assertEquals(28, windCharge.netId());
        }
    }

    private static UserConnection user() {
        return (UserConnection) Proxy.newProxyInstance(
                UserConnection.class.getClassLoader(), new Class<?>[]{UserConnection.class},
                (proxy, method, args) -> null);
    }

    private static ClientPlayerEntity player() {
        return new ClientPlayerEntity(user(), 1, UUID.randomUUID(),
                new PlayerAbilities(1, (byte) 0, (byte) 0));
    }

}
