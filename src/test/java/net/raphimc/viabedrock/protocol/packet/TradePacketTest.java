/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.libs.mcstructs.text.components.StringComponent;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.entity.MerchantContainer;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.TradeOffer;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.InventoryTypes;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestResultType;
import net.raphimc.viabedrock.protocol.types.inventory.ItemStackRequestType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TradePacketTest {

    @Test
    void readsNativeZeroSizeWithSignedActorIdsAndNetworkNbt() throws Exception {
        final var bytes = Unpooled.buffer();
        final CompoundTag offers = new CompoundTag();
        final CompoundTag recipe = new CompoundTag();
        recipe.putInt("netId", 4925);
        offers.put("Recipes", new ListTag<>(List.of(recipe)));
        try {
            bytes.writeByte(2);
            bytes.writeByte(15);
            BedrockTypes.VAR_INT.write(bytes, 0);
            BedrockTypes.VAR_INT.write(bytes, 1);
            BedrockTypes.VAR_LONG.write(bytes, -8589934485L);
            BedrockTypes.VAR_LONG.write(bytes, -1L);
            BedrockTypes.STRING.write(bytes, "entity.villager.librarian");
            bytes.writeBoolean(true);
            bytes.writeBoolean(true);
            BedrockTypes.NETWORK_TAG.write(bytes, offers);
            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.UPDATE_TRADE, bytes, null);
            final var update = TradePackets.Update.read(packet);
            assertEquals(2, update.containerId());
            assertEquals(ContainerType.TRADE, update.type());
            assertEquals(1, update.tier());
            assertEquals(-8589934485L, update.traderId());
            assertEquals(-1L, update.playerId());
            assertTrue(update.newTradeUi());
            assertTrue(update.economy());
            assertEquals(offers, update.data());
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
    }

    @Test
    void encodesResolvedPriceThroughTheJavaCostModifierAndLocksHigherTiers() throws Exception {
        Class.forName(StructuredDataKey.class.getName());
        final var packet = new PacketWrapperImpl(0, null, null);
        final var offer = offer(16, 24, 1);
        TradePackets.writeOffer(packet, offer, 0,
                item -> new StructuredItem(item.identifier(), item.amount(), new StructuredDataContainer()));
        final var bytes = Unpooled.buffer();
        try {
            packet.writeToBuffer(bytes);
            assertEquals(0, Types.VAR_INT.read(bytes));
            assertEquals(24, VersionedTypes.V26_3.itemCost.read(bytes).amount());
            assertEquals(3, VersionedTypes.V26_3.item.read(bytes).identifier());
            assertNull(VersionedTypes.V26_3.optionalItemCost.read(bytes));
            assertTrue(bytes.readBoolean());
            assertEquals(0, bytes.readInt());
            assertEquals(16, bytes.readInt());
            assertEquals(2, bytes.readInt());
            assertEquals(-8, bytes.readInt());
            assertEquals(0F, bytes.readFloat());
            assertEquals(0, bytes.readInt());
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
    }

    @Test
    void translatesTradeInputSlotsAndWritesTheNativeSettlementSequence() throws Exception {
        final TradeOffer offer = offer(24, 24, 0);
        final MerchantContainer merchant = new MerchantContainer(null, (byte) 2, new StringComponent(""),
                -8589934485L, true, true, 0, List.of(offer));
        final BedrockItem input = new BedrockItem(1, (short) 0, (byte) 64);
        input.setNetId(14);
        merchant.setItem(4, input);
        assertEquals(0, merchant.javaSlot(4));
        assertEquals(1, merchant.javaSlot(5));
        assertEquals(50, merchant.bedrockSlot(2));
        assertEquals(ContainerEnumName.Trade2Ingredient1Container, merchant.getFullContainerName(4).name());
        assertFalse(merchant.ownsBedrockSlot(new FullContainerName(ContainerEnumName.Trade2Ingredient2Container, null), 4));
        assertEquals(3, merchant.getItem(50).identifier());

        final var target = new ItemStackRequestSlotInfo(new FullContainerName(ContainerEnumName.CombinedHotbarAndInventoryContainer, null),
                (byte) 1, 0);
        final List<ItemStackRequestAction> actions = merchant.resultActions(offer, 2, -5, target);
        final var request = new ItemStackRequestInfo(-5, actions, List.of(), TextProcessingEventOrigin.unknown);
        final var codec = new ItemStackRequestType(new ItemStackRequestResultType(id -> "minecraft:emerald", 0));
        final var bytes = Unpooled.buffer();
        try {
            codec.write(bytes, request);
            assertEquals(-5, BedrockTypes.VAR_INT.read(bytes));
            assertEquals(4, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(10, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(12, bytes.readUnsignedByte());
            assertEquals(4925, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(2, bytes.readUnsignedByte());
            assertEquals(18, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(20, bytes.readUnsignedByte());
            assertEquals(1, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(1, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(1, bytes.readUnsignedByte());
            assertEquals("minecraft:emerald", BedrockTypes.STRING.read(bytes));
            assertEquals(0, BedrockTypes.VAR_INT.read(bytes));
            assertEquals(1, bytes.readUnsignedShortLE());
            assertEquals(0, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            final int length = BedrockTypes.UNSIGNED_VAR_INT.read(bytes);
            bytes.skipBytes(length);
            assertEquals(2, bytes.readUnsignedByte());
            assertEquals(5, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(5, bytes.readUnsignedByte());
            assertEquals(48, bytes.readUnsignedByte());
            final var consumed = InventoryTypes.ITEM_STACK_REQUEST_SLOT.read(bytes);
            assertEquals(ContainerEnumName.Trade2Ingredient1Container, consumed.container().name());
            assertEquals(4, consumed.slot());
            assertEquals(14, consumed.stackNetworkId());
            assertEquals(1, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(1, bytes.readUnsignedByte());
            assertEquals(2, bytes.readUnsignedByte());
            final var source = InventoryTypes.ITEM_STACK_REQUEST_SLOT.read(bytes);
            assertEquals(ContainerEnumName.CreatedOutputContainer, source.container().name());
            assertEquals(50, source.slot());
            assertEquals(-5, source.stackNetworkId());
            assertEquals(target, InventoryTypes.ITEM_STACK_REQUEST_SLOT.read(bytes));
            assertEquals(0, BedrockTypes.UNSIGNED_VAR_INT.read(bytes));
            assertEquals(-1, bytes.readIntLE());
            assertEquals(0, bytes.readableBytes());
        } finally {
            bytes.release();
        }
    }

    private static TradeOffer offer(final int cost, final int base, final int tier) {
        return new TradeOffer(4925, tier, new TradeOffer.Ingredient(new BedrockItem(1, (short) 0, (byte) cost), true, base),
                null, new BedrockItem(3), 0, 16, 2);
    }

}
