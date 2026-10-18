/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.libs.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class InventoryMergeActionTest {

    @Test
    void takesTheWholeFurnaceResultWhenItFitsOnTheCursor() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var furnace = new FurnaceContainer(fixture.user, (byte) 1, null, null);
        fixture.inventory.setCurrentContainerClosed(false);
        fixture.inventory.setCurrentContainer(furnace);
        final var cursor = fixture.inventory.getHudContainer();
        furnace.setItem(2, fixture.item((short) 0, 3, 11));
        cursor.setItem(0, fixture.item((short) 0, 62, 12));
        assertNull(fixture.click(furnace, 2, 0, ContainerInput.PICKUP));
        assertEquals(3, furnace.getItem(2).amount());
        assertEquals(62, cursor.getItem(0).amount());

        cursor.setItem(0, fixture.item((short) 0, 61, 12));
        final var request = fixture.click(furnace, 2, 0, ContainerInput.PICKUP);
        final var take = assertInstanceOf(ItemStackRequestAction.TakeAction.class, request.actions().getFirst());
        assertEquals(3, take.count());
        assertEquals(11, take.source().stackNetworkId());
        assertEquals(12, take.destination().stackNetworkId());
        assertTrue(furnace.getItem(2).isEmpty());
        assertEquals(64, cursor.getItem(0).amount());
    }

    @Test
    void cursorBundleCollectsTheFurnaceResultInsteadOfRefusingThePickup() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var furnace = new FurnaceContainer(fixture.user, (byte) 1, null, null);
        fixture.inventory.setCurrentContainerClosed(false);
        fixture.inventory.setCurrentContainer(furnace);
        final var bundleName = new FullContainerName(ContainerEnumName.DynamicContainer, 7);
        final var bundle = new BundleContainer(fixture.user, bundleName);
        doReturn(bundle).when(fixture.inventory).getDynamicContainer(bundleName);
        doReturn(bundle).when(fixture.inventory).getContainerFromName(bundleName, 0);
        final var bundleItem = fixture.item((short) 0, 1, 12);
        final var tag = new CompoundTag();
        tag.putInt("bundle_id", 7);
        bundleItem.setTag(tag);
        doAnswer(call -> call.getArgument(0) == bundleItem).when(fixture.items).isBundle(any());
        fixture.inventory.getHudContainer().setItem(0, bundleItem);
        furnace.setItem(2, fixture.item((short) 0, 3, 11));

        final var request = fixture.click(furnace, 2, 0, ContainerInput.PICKUP);
        final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, request.actions().getFirst());
        assertEquals(3, place.count());
        assertEquals(11, place.source().stackNetworkId());
        assertEquals(ContainerEnumName.FurnaceResultContainer, place.source().container().name());
        assertTrue(furnace.getItem(2).isEmpty());
        assertEquals(3, bundle.getItem(0).amount());
    }

    @Test
    void lockedStacksCannotBeDroppedFromMenusPlayerSlotsOrCursor() throws Exception {
        for (final int mode : new int[]{1, 2, 255}) {
            final var fixture = new Fixture(false, false, 64);
            final var source = fixture.item((short) 0, 5, 11);
            final var data = new CompoundTag();
            data.putByte("minecraft:item_lock", (byte) mode);
            source.setTag(data);
            fixture.menu.setItem(9, source.copy());
            fixture.inventory.getInventoryContainer().setItem(9, source.copy());
            fixture.inventory.getHudContainer().setItem(0, source.copy());
            for (final int button : new int[]{0, 1}) {
                assertNull(fixture.click(9, button, ContainerInput.THROW));
                assertNull(fixture.click(27, button, ContainerInput.THROW));
                assertNull(fixture.click(-999, button, ContainerInput.PICKUP));
            }
            assertEquals(source, fixture.menu.getItem(9));
            assertEquals(source, fixture.inventory.getInventoryContainer().getItem(9));
            assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
            assertFalse(fixture.requests.hasPending());
        }
    }

    @Test
    void dropsKeepTypedStateAndRestoreRejectedSingleAndWholeStackPredictions() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 0, 5, 11);
        final var data = new CompoundTag();
        data.putShort("minecraft:item_lock", (short) 1);
        source.setTag(data);
        fixture.menu.setItem(9, source.copy());
        final var request = fixture.click(9, 0, ContainerInput.THROW);
        final var drop = assertInstanceOf(ItemStackRequestAction.DropAction.class, request.actions().getFirst());
        assertEquals(1, drop.count());
        assertEquals(9, drop.item().slot());
        assertEquals(11, drop.item().stackNetworkId());
        assertEquals(4, fixture.menu.getItem(9).amount());
        assertEquals(data, fixture.menu.getItem(9).tag());
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        fixture.requests.removeRequest(request.requestId());
        assertEquals(source, fixture.menu.getItem(9));
        final var all = fixture.click(9, 1, ContainerInput.THROW);
        assertEquals(5, assertInstanceOf(ItemStackRequestAction.DropAction.class, all.actions().getFirst()).count());
        assertTrue(fixture.menu.getItem(9).isEmpty());
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(all.requestId()));
        fixture.requests.removeRequest(all.requestId());
        assertEquals(source, fixture.menu.getItem(9));
        fixture.inventory.getHudContainer().setItem(0, source.copy());
        final var cursor = fixture.click(-999, 1, ContainerInput.PICKUP);
        assertEquals(1, assertInstanceOf(ItemStackRequestAction.DropAction.class, cursor.actions().getFirst()).count());
        assertEquals(4, fixture.inventory.getHudContainer().getItem(0).amount());
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(cursor.requestId()));
        fixture.requests.removeRequest(cursor.requestId());
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
    }

    @Test
    void armorDropsApplyBindingAndGlobalLocksEvenWhenCreativeCanTakeTheItem() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.equipment("minecraft:diamond_helmet", 1, 11);
        final var binding = new CompoundTag();
        binding.putShort("id", (short) 27);
        binding.putShort("lvl", (short) 1);
        final var enchantments = new ListTag<>(CompoundTag.class);
        enchantments.add(binding);
        final var data = new CompoundTag();
        data.put("ench", enchantments);
        source.setTag(data);
        fixture.inventory.getArmorContainer().setItem(0, source);
        final Container screen = fixture.inventory.getInventoryContainer();
        assertNull(fixture.click(screen, 5, 0, ContainerInput.THROW));
        when(fixture.player.gameType()).thenReturn(GameType.Creative);
        data.putByte("minecraft:item_lock", (byte) 2);
        assertNull(fixture.click(screen, 5, 0, ContainerInput.THROW));
        assertEquals(source, fixture.inventory.getArmorContainer().getItem(0));
        data.putByte("minecraft:item_lock", (byte) 0);
        final var request = fixture.click(screen, 5, 0, ContainerInput.THROW);
        assertEquals(ContainerEnumName.ArmorContainer,
                assertInstanceOf(ItemStackRequestAction.DropAction.class, request.actions().getFirst()).item().container().name());
        assertTrue(fixture.inventory.getArmorContainer().getItem(0).isEmpty());
        when(fixture.player.gameType()).thenReturn(GameType.Survival);
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        fixture.requests.removeRequest(request.requestId());
        assertEquals(source, fixture.inventory.getArmorContainer().getItem(0));
        assertNull(fixture.click(screen, 5, 0, ContainerInput.THROW));
    }

    @Test
    void armorPlacementMovesOneAndRestoresBothSidesWhenRejected() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.equipment("minecraft:carved_pumpkin", 3, 11);
        final Container screen = fixture.inventory.getInventoryContainer();
        fixture.inventory.getHudContainer().setItem(0, source);
        assertNull(fixture.click(screen, 6, 0, ContainerInput.PICKUP));
        final var request = fixture.click(screen, 5, 0, ContainerInput.PICKUP);
        final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, request.actions().getFirst());
        assertEquals(1, place.count());
        assertEquals(ContainerEnumName.ArmorContainer, place.destination().container().name());
        assertEquals(0, place.destination().slot());
        assertEquals(1, fixture.inventory.getArmorContainer().getItem(0).amount());
        assertEquals(2, fixture.inventory.getHudContainer().getItem(0).amount());
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        fixture.requests.removeRequest(request.requestId());
        assertTrue(fixture.inventory.getArmorContainer().getItem(0).isEmpty());
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertNotNull(fixture.click(screen, 5, 1, ContainerInput.PICKUP));
        assertEquals(1, fixture.inventory.getArmorContainer().getItem(0).amount());
        assertEquals(2, fixture.inventory.getHudContainer().getItem(0).amount());
    }

    @Test
    void armorSwapRequiresWholeAdmissibleIncomingStack() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final Container screen = fixture.inventory.getInventoryContainer();
        final var helmet = fixture.equipment("minecraft:diamond_helmet", 1, 21);
        final var pumpkin = fixture.equipment("minecraft:carved_pumpkin", 3, 11);
        fixture.inventory.getArmorContainer().setItem(0, helmet);
        fixture.inventory.getInventoryContainer().setItem(0, pumpkin);
        assertNull(fixture.click(screen, 5, 0, ContainerInput.SWAP));
        assertEquals(helmet, fixture.inventory.getArmorContainer().getItem(0));
        assertEquals(pumpkin, fixture.inventory.getInventoryContainer().getItem(0));
        pumpkin.setAmount(1);
        assertNotNull(fixture.click(screen, 5, 0, ContainerInput.SWAP));
        assertEquals(pumpkin, fixture.inventory.getArmorContainer().getItem(0));
        assertEquals(helmet, fixture.inventory.getInventoryContainer().getItem(0));
    }

    @Test
    void offhandIncomingPermissionGuardsPickupSwapsAndRejectedPrediction() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final Container screen = fixture.inventory.getInventoryContainer();
        final var apple = fixture.equipment("minecraft:apple", 3, 11);
        final var allowed = fixture.equipment("test:offhand", 6, 12);
        fixture.inventory.getHudContainer().setItem(0, apple);
        assertNull(fixture.click(screen, 45, 0, ContainerInput.PICKUP));
        assertEquals(apple, fixture.inventory.getHudContainer().getItem(0));
        assertTrue(fixture.inventory.getOffhandContainer().getItem(0).isEmpty());
        fixture.inventory.getHudContainer().setItem(0, allowed);
        final var placement = fixture.click(screen, 45, 0, ContainerInput.PICKUP);
        assertNotNull(placement);
        assertEquals(6, fixture.inventory.getOffhandContainer().getItem(0).amount());
        fixture.requests.removeRequest(placement.requestId());
        fixture.inventory.getInventoryContainer().setItem(1, apple);
        assertNull(fixture.click(screen, 45, 1, ContainerInput.SWAP));
        assertEquals(apple, fixture.inventory.getInventoryContainer().getItem(1));
        assertEquals(allowed, fixture.inventory.getOffhandContainer().getItem(0));
        final var incoming = fixture.equipment("test:offhand", 2, 13);
        fixture.inventory.getInventoryContainer().setItem(1, incoming);
        final var swap = fixture.click(screen, 45, 1, ContainerInput.SWAP);
        assertNotNull(swap);
        assertEquals(incoming, fixture.inventory.getOffhandContainer().getItem(0));
        try (var transport = mockStatic(PacketWrapper.class)) {
            // Restoring equipment emits independent notification traffic through this transport boundary.
            transport.when(() -> PacketWrapper.create(ServerboundBedrockPackets.MOB_EQUIPMENT, fixture.user))
                    .thenReturn(mock(PacketWrapper.class));
            fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(swap.requestId()));
        }
        assertEquals(allowed, fixture.inventory.getOffhandContainer().getItem(0));
        assertEquals(incoming, fixture.inventory.getInventoryContainer().getItem(1));
    }

    @Test
    void quickMoveMergesIntoAnAdmissibleOffhandBeforeEmptyDestinations() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.equipment("test:offhand", 6, 11);
        final var destination = fixture.equipment("test:offhand", 2, 12);
        fixture.inventory.getInventoryContainer().setItem(9, source);
        fixture.inventory.getOffhandContainer().setItem(0, destination);
        final var request = fixture.click(fixture.inventory.getInventoryContainer(), 9, 0, ContainerInput.QUICK_MOVE);
        assertNotNull(request);
        final var placement = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, request.actions().getFirst());
        assertEquals(6, placement.count());
        assertEquals(ContainerEnumName.OffhandContainer, placement.destination().container().name());
        assertEquals(1, placement.destination().slot());
        assertEquals(8, fixture.inventory.getOffhandContainer().getItem(0).amount());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(9).isEmpty());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
    }

    @Test
    void quickMoveKeepsBothEquipmentProvidersForItemsThatAllowArmorAndOffhand() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.equipment("test:offhand_head", 3, 11);
        fixture.inventory.getInventoryContainer().setItem(0, source);
        final var request = fixture.click(fixture.inventory.getInventoryContainer(), 36, 0, ContainerInput.QUICK_MOVE);
        assertNotNull(request);
        assertEquals(2, request.actions().size());
        assertEquals(1, fixture.inventory.getArmorContainer().getItem(0).amount());
        assertEquals(2, fixture.inventory.getOffhandContainer().getItem(0).amount());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(9).isEmpty());
    }

    @Test
    void quickMoveAndDragUseArmorCapacityForStackableHeadItems() throws Exception {
        final var move = new Fixture(false, false, 64, true);
        final Container screen = move.inventory.getInventoryContainer();
        final var source = move.equipment("minecraft:carved_pumpkin", 6, 11);
        move.inventory.getInventoryContainer().setItem(9, source);
        final var request = move.click(screen, 9, 0, ContainerInput.QUICK_MOVE);
        assertNotNull(request);
        assertEquals(1, move.inventory.getArmorContainer().getItem(0).amount());
        assertTrue(move.inventory.getInventoryContainer().getItem(9).isEmpty());
        assertEquals(5, move.inventory.getInventoryContainer().getItem(0).amount());

        final var drag = new Fixture(false, false, 64, true);
        final Container dragScreen = drag.inventory.getInventoryContainer();
        drag.inventory.getHudContainer().setItem(0, source.copy());
        assertNull(drag.click(dragScreen, -999, 0, ContainerInput.QUICK_CRAFT));
        assertNull(drag.click(dragScreen, 5, 1, ContainerInput.QUICK_CRAFT));
        assertNull(drag.click(dragScreen, 9, 1, ContainerInput.QUICK_CRAFT));
        final var distribution = drag.click(dragScreen, -999, 2, ContainerInput.QUICK_CRAFT);
        assertNotNull(distribution);
        assertEquals(1, drag.inventory.getArmorContainer().getItem(0).amount());
        assertEquals(3, drag.inventory.getInventoryContainer().getItem(9).amount());
        assertEquals(2, drag.inventory.getHudContainer().getItem(0).amount());
        drag.requests.restoreRejectedRequest(drag.requests.getRequest(distribution.requestId()));
        drag.requests.removeRequest(distribution.requestId());
        assertTrue(drag.inventory.getArmorContainer().getItem(0).isEmpty());
        assertTrue(drag.inventory.getInventoryContainer().getItem(9).isEmpty());
        assertEquals(source, drag.inventory.getHudContainer().getItem(0));
    }

    @Test
    void armorBindingUsesNativeRawModeAndRestoresRejectedRemovalAfterModeChanges() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.item((short) 0, 1, 11);
        final var binding = new CompoundTag();
        binding.putShort("id", (short) 27);
        binding.putShort("lvl", (short) 1);
        final var enchantments = new ListTag<>(CompoundTag.class);
        enchantments.add(binding);
        final var tag = new CompoundTag();
        tag.put("ench", enchantments);
        source.setTag(tag);
        fixture.inventory.getArmorContainer().setItem(0, source);
        final Container screen = fixture.inventory.getInventoryContainer();
        when(fixture.game.getLevelGameType()).thenReturn(GameType.Creative);
        // Java's display mode can inherit Undefined, unlike the native armor permission.
        when(fixture.player.javaGameMode()).thenReturn(GameMode.CREATIVE);
        for (final var mode : new GameType[]{GameType.Survival, GameType.Adventure, GameType.Spectator, GameType.Undefined}) {
            when(fixture.player.gameType()).thenReturn(mode);
            assertNull(fixture.click(screen, 5, 0, ContainerInput.PICKUP));
            assertNull(fixture.click(screen, 5, 0, ContainerInput.QUICK_MOVE));
            assertNull(fixture.click(screen, 5, 0, ContainerInput.SWAP));
            assertEquals(source, fixture.inventory.getArmorContainer().getItem(0));
            assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
        }
        when(fixture.player.gameType()).thenReturn(GameType.Default);
        final var request = fixture.click(screen, 5, 0, ContainerInput.PICKUP);
        assertNotNull(request);
        final var take = assertInstanceOf(ItemStackRequestAction.TakeAction.class, request.actions().getFirst());
        assertEquals(ContainerEnumName.ArmorContainer, take.source().container().name());
        assertEquals(0, take.source().slot());
        assertEquals(1, take.count());
        assertTrue(fixture.inventory.getArmorContainer().getItem(0).isEmpty());
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));

        when(fixture.player.gameType()).thenReturn(GameType.Undefined);
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        fixture.requests.removeRequest(request.requestId());
        assertEquals(source, fixture.inventory.getArmorContainer().getItem(0));
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
        assertNull(fixture.click(screen, 5, 0, ContainerInput.PICKUP));
    }

    @Test
    void creativeArmorRemovalStillHonorsSlotLockBeforeBindingBypass() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var source = fixture.item((short) 0, 1, 11);
        final var tag = new CompoundTag();
        tag.putByte("minecraft:item_lock", (byte) 1);
        source.setTag(tag);
        fixture.inventory.getArmorContainer().setItem(0, source);
        when(fixture.player.gameType()).thenReturn(GameType.Creative);
        final Container screen = fixture.inventory.getInventoryContainer();
        assertNull(fixture.click(screen, 5, 0, ContainerInput.PICKUP));
        assertNull(fixture.click(screen, 5, 0, ContainerInput.QUICK_MOVE));
        assertNull(fixture.click(screen, 5, 0, ContainerInput.SWAP));
        assertEquals(source, fixture.inventory.getArmorContainer().getItem(0));
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
        tag.putByte("minecraft:item_lock", (byte) 2);
        assertNotNull(fixture.click(screen, 5, 0, ContainerInput.PICKUP));
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertTrue(fixture.inventory.getArmorContainer().getItem(0).isEmpty());
    }

    @Test
    void lockedPlayerStacksRefusePickupQuickMoveAndHotbarSwapWithoutPrediction() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var locked = fixture.item((short) 0, 4, 11);
        final var tag = new CompoundTag();
        tag.putByte("minecraft:item_lock", (byte) 1);
        locked.setTag(tag);
        fixture.inventory.getInventoryContainer().setItem(9, locked);
        assertNull(fixture.click(27, 0, ContainerInput.PICKUP));
        assertNull(fixture.click(27, 0, ContainerInput.QUICK_MOVE));
        final var playerScreen = new Fixture(false, false, 64, true);
        playerScreen.inventory.getInventoryContainer().setItem(9, locked.copy());
        assertNull(playerScreen.click(playerScreen.inventory.getInventoryContainer(), 9, 0, ContainerInput.QUICK_MOVE));
        assertEquals(locked, playerScreen.inventory.getInventoryContainer().getItem(9));
        assertTrue(playerScreen.inventory.getInventoryContainer().getItem(0).isEmpty());
        playerScreen.requests.setPredictingClick(true);
        playerScreen.inventory.getInventoryContainer().setItem(0, locked.copy());
        assertNull(playerScreen.click(playerScreen.inventory.getInventoryContainer(), 10, 0, ContainerInput.SWAP));
        assertEquals(locked, playerScreen.inventory.getInventoryContainer().getItem(0));
        assertTrue(playerScreen.inventory.getInventoryContainer().getItem(10).isEmpty());
        fixture.requests.setPredictingClick(true);
        fixture.inventory.getInventoryContainer().setItem(0, locked.copy());
        assertNull(fixture.click(9, 0, ContainerInput.SWAP));
        assertEquals(locked, fixture.inventory.getInventoryContainer().getItem(9));
        assertEquals(locked, fixture.inventory.getInventoryContainer().getItem(0));
        assertTrue(fixture.menu.getItem(9).isEmpty());
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void inventoryLockAllowsCursorRemovalButRefusesIncomingMenuPlacement() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 0, 4, 11);
        final var tag = new CompoundTag();
        tag.putByte("minecraft:item_lock", (byte) 2);
        source.setTag(tag);
        fixture.inventory.getInventoryContainer().setItem(9, source);
        assertNull(fixture.click(27, 0, ContainerInput.QUICK_MOVE));
        final var pickup = fixture.click(27, 0, ContainerInput.PICKUP);
        assertNotNull(pickup);
        fixture.requests.removeRequest(pickup.requestId());
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertNull(fixture.click(9, 0, ContainerInput.PICKUP));
        fixture.menu.handleClick(0, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
        fixture.menu.handleClick(0, (short) 9, (byte) 1, ContainerInput.QUICK_CRAFT);
        assertNull(fixture.click(-999, 2, ContainerInput.QUICK_CRAFT));
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertTrue(fixture.menu.getItem(9).isEmpty());
        final var placement = fixture.click(27, 0, ContainerInput.PICKUP);
        assertNotNull(placement);
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(placement.requestId()));
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertTrue(fixture.inventory.getInventoryContainer().getItem(9).isEmpty());
    }

    @Test
    void pickupAllCollectsLockedMenuStacksAndSkipsLockedPlayerStacks() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 0, 4, 11);
        final var tag = new CompoundTag();
        tag.putByte("minecraft:item_lock", (byte) 1);
        source.setTag(tag);
        fixture.inventory.getHudContainer().setItem(0, source.copy());
        fixture.menu.setItem(9, source.copy());
        fixture.inventory.getInventoryContainer().setItem(9, source.copy());
        final var request = fixture.click(9, 0, ContainerInput.PICKUP_ALL);
        assertEquals(1, request.actions().size());
        assertTrue(fixture.menu.getItem(9).isEmpty());
        assertEquals(source, fixture.inventory.getInventoryContainer().getItem(9));
        assertEquals(8, fixture.inventory.getHudContainer().getItem(0).amount());
        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        assertEquals(source, fixture.menu.getItem(9));
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
    }

    @Test
    void mistypedLocksDoNotPreventPlayerPickupOrMenuPlacement() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        for (final boolean shortTag : new boolean[]{true, false}) {
            fixture.reset();
            final var source = fixture.item((short) 0, 4, 11);
            final var tag = new CompoundTag();
            if (shortTag) {
                tag.putShort("minecraft:item_lock", (short) 1);
            } else {
                tag.putInt("minecraft:item_lock", 1);
            }
            source.setTag(tag);
            fixture.inventory.getInventoryContainer().setItem(9, source);
            final var pickup = fixture.click(27, 0, ContainerInput.PICKUP);
            assertNotNull(pickup);
            fixture.requests.removeRequest(pickup.requestId());
            assertNotNull(fixture.click(9, 0, ContainerInput.PICKUP));
            assertEquals(source, fixture.menu.getItem(9));
            assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
        }
    }

    @Test
    void pickupRetainsDestinationMetadataAndRestoresRejectedPrediction() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 1, 4, 11);
        final var destination = fixture.item((short) 2, 1, 12);
        fixture.inventory.getHudContainer().setItem(0, source);
        fixture.menu.setItem(9, destination);

        final var request = fixture.click(9, 0, ContainerInput.PICKUP);
        final var action = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, request.actions().getFirst());
        assertEquals(4, action.count());
        assertEquals(12, action.destination().stackNetworkId());
        assertEquals(5, fixture.menu.getItem(9).amount());
        assertEquals(2, fixture.menu.getItem(9).data());
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());

        fixture.requests.restoreRejectedRequest(fixture.requests.getRequest(request.requestId()));
        assertEquals(source, fixture.inventory.getHudContainer().getItem(0));
        assertEquals(destination, fixture.menu.getItem(9));
    }

    @ParameterizedTest
    @EnumSource(Conflict.class)
    void pickupSwapsInsteadOfMergingIncompatibleNativeState(final Conflict conflict) throws Exception {
        final var fixture = new Fixture(conflict == Conflict.SUBTYPE, conflict == Conflict.DAMAGE, 64);
        final var source = conflict == Conflict.DEFINITION ? fixture.collidingItem(true, 4, 11) : fixture.item((short) 0, 4, 11);
        final var destination = conflict == Conflict.DEFINITION ? fixture.collidingItem(false, 1, 12) : fixture.item((short) 0, 1, 12);
        switch (conflict) {
            case DEFINITION -> {
                assertEquals(source.identifier(), destination.identifier());
                assertEquals(source.data(), destination.data());
                assertNotSame(source.definition(), destination.definition());
            }
            case RESTRICTION -> source.setCanPlace(new String[]{"minecraft:dirt"});
            case BLOCKING -> destination.setBlockingTicks(1);
            case SUBTYPE -> destination.setData((short) 1);
            case DAMAGE -> {
                final var tag = new CompoundTag();
                tag.putInt("Damage", 1);
                source.setTag(tag);
                destination.setTag(tag.copy());
            }
        }
        fixture.inventory.getHudContainer().setItem(0, source);
        fixture.menu.setItem(9, destination);
        final var request = fixture.click(9, 0, ContainerInput.PICKUP);
        assertInstanceOf(ItemStackRequestAction.SwapAction.class, request.actions().getFirst());
        assertEquals(source, fixture.menu.getItem(9));
        assertEquals(destination, fixture.inventory.getHudContainer().getItem(0));
    }

    @Test
    void quickMoveSkipsConflictingRestrictionsBeforeMergingDifferentMetadata() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 1, 4, 11);
        source.setCanPlace(new String[]{"minecraft:stone"});
        final var incompatible = fixture.item((short) 1, 1, 12);
        incompatible.setCanPlace(new String[]{"minecraft:dirt"});
        final var destination = fixture.item((short) 2, 60, 13);
        destination.setCanPlace(source.canPlace().clone());
        fixture.menu.setItem(9, source);
        fixture.inventory.getInventoryContainer().setItem(35, incompatible);
        fixture.inventory.getInventoryContainer().setItem(34, destination);

        final var request = fixture.click(9, 0, ContainerInput.QUICK_MOVE);
        final var action = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, request.actions().getFirst());
        assertEquals(1, request.actions().size());
        assertEquals(34, action.destination().slot());
        assertEquals(4, action.count());
        assertEquals(incompatible, fixture.inventory.getInventoryContainer().getItem(35));
        assertEquals(64, fixture.inventory.getInventoryContainer().getItem(34).amount());
        assertEquals(2, fixture.inventory.getInventoryContainer().getItem(34).data());
        assertTrue(fixture.menu.getItem(9).isEmpty());
    }

    @Test
    void dragFiltersOccupiedSlotsBeforeDistributingAndPreservesTheirMetadata() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        final var source = fixture.item((short) 0, 4, 11);
        final var incompatible = fixture.item((short) 0, 1, 12);
        incompatible.setBlockingTicks(1);
        fixture.inventory.getHudContainer().setItem(0, source);
        fixture.menu.setItem(9, incompatible);
        fixture.menu.setItem(10, fixture.item((short) 2, 1, 13));
        fixture.menu.handleClick(0, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
        for (short slot : new short[]{9, 10, 11}) {
            fixture.menu.handleClick(0, slot, (byte) 1, ContainerInput.QUICK_CRAFT);
        }

        final var request = fixture.click(-999, 2, ContainerInput.QUICK_CRAFT);
        assertEquals(2, request.actions().size());
        assertEquals(incompatible, fixture.menu.getItem(9));
        assertEquals(3, fixture.menu.getItem(10).amount());
        assertEquals(2, fixture.menu.getItem(10).data());
        assertEquals(2, fixture.menu.getItem(11).amount());
        assertTrue(fixture.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void pickupAllUsesCollectedStacksAsSourcesAndPreservesCursorMetadata() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        fixture.inventory.getHudContainer().setItem(0, fixture.collidingItem(true, 1, 11));
        final var incompatible = fixture.collidingItem(false, 2, 12);
        fixture.menu.setItem(9, incompatible);
        fixture.menu.setItem(10, fixture.collidingItem(true, 2, 13));

        final var request = fixture.click(9, 0, ContainerInput.PICKUP_ALL);
        final var action = assertInstanceOf(ItemStackRequestAction.TakeAction.class, request.actions().getFirst());
        assertEquals(1, request.actions().size());
        assertEquals(10, action.source().slot());
        assertEquals(incompatible, fixture.menu.getItem(9));
        assertEquals(3, fixture.inventory.getHudContainer().getItem(0).amount());
        assertEquals(0, fixture.inventory.getHudContainer().getItem(0).data());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_CONTAINER_MERGE", matches = ".+")
    void matchesNativeMergeDecisionsThroughAllOrdinaryActionPaths() throws Exception {
        final var reference = JsonParser.parseString(Files.readString(Path.of(
                System.getenv("STACKANVIL_NATIVE_CONTAINER_MERGE")))).getAsJsonObject();
        Fixture fixture = null;
        Configuration previousProperties = null;
        for (final var element : reference.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final var properties = new Configuration(row.get("stackedByData").getAsBoolean(),
                    row.get("damageable").getAsBoolean(), row.get("maximum").getAsInt());
            if (!properties.equals(previousProperties)) {
                fixture = new Fixture(properties.subtype(), properties.damageable(), properties.maximum());
                previousProperties = properties;
            }
            final var source = fixture.item(row.get("sourceAux").getAsShort(), 4, 11);
            final var destination = fixture.item(row.get("destinationAux").getAsShort(), 1, 12);
            if (!row.get("nbtHex").isJsonNull()) {
                final var bytes = Unpooled.wrappedBuffer(HexFormat.of().parseHex(row.get("nbtHex").getAsString()));
                try {
                    source.setTag((CompoundTag) BedrockTypes.TAG_LE.read(bytes));
                    destination.setTag(source.tag().copy());
                    assertFalse(bytes.isReadable());
                } finally {
                    bytes.release();
                }
            }
            final boolean merge = row.get("nativeCanMerge").getAsBoolean();
            fixture.reset();
            fixture.inventory.getHudContainer().setItem(0, source.copy());
            fixture.menu.setItem(9, destination.copy());
            final var pickup = fixture.click(9, 0, ContainerInput.PICKUP);
            assertEquals(merge, pickup.actions().getFirst() instanceof ItemStackRequestAction.PlaceAction, row::toString);

            fixture.reset();
            fixture.menu.setItem(9, source.copy());
            fixture.inventory.getInventoryContainer().setItem(9, destination.copy());
            final var quickMove = fixture.click(9, 0, ContainerInput.QUICK_MOVE);
            final var placement = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, quickMove.actions().getFirst());
            // Preserve the existing Java quick-move order; this control compares occupied-slot admission.
            assertEquals(merge ? 9 : 8, placement.destination().slot(), row::toString);

            fixture.reset();
            fixture.inventory.getHudContainer().setItem(0, source.copy());
            fixture.menu.setItem(9, destination.copy());
            fixture.menu.handleClick(0, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
            fixture.menu.handleClick(0, (short) 9, (byte) 1, ContainerInput.QUICK_CRAFT);
            fixture.menu.handleClick(0, (short) 10, (byte) 1, ContainerInput.QUICK_CRAFT);
            final var drag = fixture.click(-999, 2, ContainerInput.QUICK_CRAFT);
            assertEquals(merge ? 2 : 1, drag.actions().size(), row::toString);

            fixture.reset();
            fixture.inventory.getHudContainer().setItem(0, destination.copy());
            fixture.menu.setItem(9, source.copy());
            final var collect = fixture.click(9, 0, ContainerInput.PICKUP_ALL);
            assertEquals(merge, collect != null, row::toString);
        }
    }

    @Test
    void quickMoveFillsEarlierArmorBeforeMergingLaterInventory() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var inventory = fixture.inventory.getInventoryContainer();
        inventory.setItem(0, fixture.equipment("minecraft:carved_pumpkin", 3, 11));
        inventory.setItem(9, fixture.equipment("minecraft:carved_pumpkin", 2, 12));
        final var request = fixture.click(inventory, 36, 0, ContainerInput.QUICK_MOVE);
        assertNotNull(request);
        assertEquals(2, request.actions().size());
        assertEquals(1, fixture.inventory.getArmorContainer().getItem(0).amount());
        assertEquals(4, inventory.getItem(9).amount());
        assertTrue(inventory.getItem(0).isEmpty());
    }

    @Test
    void quickMoveFillsEarlierOffhandBeforeMergingLaterInventory() throws Exception {
        final var fixture = new Fixture(false, false, 64, true);
        final var inventory = fixture.inventory.getInventoryContainer();
        inventory.setItem(0, fixture.equipment("minecraft:arrow", 3, 11));
        inventory.setItem(9, fixture.equipment("minecraft:arrow", 2, 12));
        assertNotNull(fixture.click(inventory, 36, 0, ContainerInput.QUICK_MOVE));
        assertEquals(3, fixture.inventory.getOffhandContainer().getItem(0).amount());
        assertEquals(2, inventory.getItem(9).amount());
        assertTrue(inventory.getItem(0).isEmpty());
    }

    @Test
    void quickMoveKeepsCombinedInventoryFragmentsInOneDestination() throws Exception {
        final var fixture = new Fixture(false, false, 64);
        fixture.menu.setItem(0, fixture.equipment("minecraft:arrow", 3, 11));
        fixture.inventory.getInventoryContainer().setItem(9, fixture.equipment("minecraft:arrow", 2, 12));
        assertNotNull(fixture.click(0, 0, ContainerInput.QUICK_MOVE));
        assertEquals(5, fixture.inventory.getInventoryContainer().getItem(9).amount());
        assertTrue(fixture.menu.getItem(0).isEmpty());
        for (int slot = 0; slot < 9; slot++) {
            assertTrue(fixture.inventory.getInventoryContainer().getItem(slot).isEmpty());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_PLAYER_PLANNER", matches = ".+")
    void quickMoveMatchesOriginalPlayerPlannerPhysicalDestinations() throws Exception {
        try (var input = new GZIPInputStream(Files.newInputStream(Path.of(System.getenv("STACKANVIL_NATIVE_PLAYER_PLANNER"))));
             var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            final var reference = JsonParser.parseReader(reader).getAsJsonObject();
            assertTrue(reference.getAsJsonArray("remainingAllocations").isEmpty());
            assertTrue(reference.getAsJsonObject("heldLocks").isEmpty());
            assertTrue(reference.get("modelCleanupCompleted").getAsBoolean());
            assertTrue(reference.get("foreignPinsReturnedToBaseline").getAsBoolean());
            final var names = reference.getAsJsonObject("collectionNames");
            final Map<String, ContainerEnumName> containers = Map.of(
                    names.get("6").getAsString(), ContainerEnumName.ArmorContainer,
                    names.get("34").getAsString(), ContainerEnumName.OffhandContainer,
                    names.get("29").getAsString(), ContainerEnumName.CombinedHotbarAndInventoryContainer);
            for (final var element : reference.getAsJsonArray("rows")) {
                final var row = element.getAsJsonObject();
                if (row.get("requestedCount").getAsInt() != Integer.MAX_VALUE) {
                    continue;
                }
                final var fixture = new Fixture(false, false, 64, true);
                final var inventory = fixture.inventory.getInventoryContainer();
                final String name = row.get("item").getAsString();
                inventory.setItem(0, fixture.equipment(name, row.get("sourceCount").getAsInt(), 11));
                final boolean offhand = row.get("occupiedRole").getAsInt() == 34;
                final Container occupied = offhand ? fixture.inventory.getOffhandContainer() : inventory;
                occupied.setItem(offhand ? 0 : 9, fixture.equipment(name, row.get("occupiedCount").getAsInt(), 12));
                final var request = fixture.click(inventory, 36, 0, ContainerInput.QUICK_MOVE);
                assertNotNull(request, row::toString);
                final var expected = new ArrayList<PlannedDestination>();
                for (final var destination : row.getAsJsonArray("destinations")) {
                    final var value = destination.getAsJsonObject();
                    final var container = containers.get(value.get("collection").getAsString());
                    assertNotNull(container, value::toString);
                    // Compare physical destinations. Native wire-role encoding has a separate caller boundary.
                    final int offset = container == ContainerEnumName.OffhandContainer ? 1
                            : container == ContainerEnumName.CombinedHotbarAndInventoryContainer ? 9 : 0;
                    expected.add(new PlannedDestination(container, value.get("slot").getAsInt() + offset, value.get("quantity").getAsInt()));
                }
                final var actual = new ArrayList<PlannedDestination>();
                for (final var action : request.actions()) {
                    final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, action);
                    actual.add(new PlannedDestination(place.destination().container().name(), place.destination().slot(), place.count()));
                }
                assertEquals(expected, actual, row::toString);
                assertEquals(row.get("remaining").getAsInt(), inventory.getItem(0).amount(), row::toString);
            }
        }
    }

    private record PlannedDestination(ContainerEnumName container, int slot, int count) { }

    private record Configuration(boolean subtype, boolean damageable, int maximum) { }

    private enum Conflict {
        DEFINITION, RESTRICTION, BLOCKING, SUBTYPE, DAMAGE
    }

    private static final class Fixture {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = spy(new InventoryTracker(this.user));
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final ChestContainer menu = new ChestContainer(this.user, (byte) 6, null, null, 27);
        private final ItemRegistry registry;
        private final ItemRewriter items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        private final EntityTracker entities = mock(EntityTracker.class);
        private final ClientPlayerEntity player = mock(ClientPlayerEntity.class);
        private final GameSessionStorage game = mock(GameSessionStorage.class);
        private ItemStackRequestInfo sent;

        private Fixture(final boolean subtype, final boolean damageable, final int maximum) throws Exception {
            this(subtype, damageable, maximum, false);
        }

        private Fixture(final boolean subtype, final boolean damageable, final int maximum,
                        final boolean playerInventoryScreen) throws Exception {
            // Keep action-merge fixtures offline; notification transport has its own packet regressions.
            doNothing().when(this.inventory).setCursorItemDrag(anyBoolean());
            final var properties = new CompoundTag();
            properties.putInt("max_stack_size", maximum);
            properties.putByte("stacked_by_data", (byte) (subtype ? 1 : 0));
            final var components = new CompoundTag();
            components.put("item_properties", properties);
            if (damageable) {
                components.put("minecraft:durability", new CompoundTag());
            }
            final var data = new CompoundTag();
            data.put("components", components);
            this.registry = new ItemRegistry(new ItemEntry[]{
                new ItemEntry("test:stack", 2000, true, ItemVersion.DataDriven, data),
                new ItemEntry("minecraft:charcoal", 257, false, ItemVersion.Legacy, new CompoundTag()),
                offhandEntry("test:offhand", 31001, false), offhandEntry("test:offhand_head", 31002, true)});
            final var field = ItemRewriter.class.getDeclaredField("registry");
            field.setAccessible(true);
            field.set(this.items, this.registry);
            doReturn(this.user).when(this.items).user();
            // These declared stacks are not bundles; their global bundle-tag mapping is outside this fixture.
            doReturn(false).when(this.items).isBundle(any());
            final var blocks = mock(BlockStateRewriter.class);
            final var names = new BlockRegistryNames(Set.of("minecraft:stone", "minecraft:dirt"), Map.of());
            when(blocks.restrictionBlocks(any())).thenAnswer(call -> names.restrictionBlocks(call.getArgument(0)));
            final Map<Class<?>, Object> stores = Map.of(InventoryTracker.class, this.inventory,
                    InventoryRequestTracker.class, this.requests, ItemRewriter.class, this.items, BlockStateRewriter.class, blocks,
                    EntityTracker.class, this.entities, GameSessionStorage.class, this.game);
            when(this.user.get(any())).thenAnswer(call -> stores.get(call.getArgument(0)));
            when(this.entities.getClientPlayer()).thenReturn(this.player);
            when(this.player.gameType()).thenReturn(GameType.Survival);
            when(this.game.getLevelGameType()).thenReturn(GameType.Survival);
            final var info = mock(ProtocolInfo.class);
            when(this.user.getProtocolInfo()).thenReturn(info);
            // Attribute transport is independent of the permission and prediction paths.
            when(info.getServerState()).thenReturn(State.CONFIGURATION);
            this.inventory.setCurrentContainer(playerInventoryScreen ? this.inventory.getInventoryContainer() : this.menu);
            this.requests.setPredictingClick(true);
        }

        private static ItemEntry offhandEntry(final String name, final int id, final boolean head) {
            final var properties = new CompoundTag();
            properties.putByte("allow_off_hand", (byte) 1);
            properties.putInt("max_stack_size", 64);
            final var components = new CompoundTag();
            components.put("item_properties", properties);
            if (head) {
                final var wearable = new CompoundTag();
                wearable.putString("slot", "slot.armor.head");
                components.put("minecraft:wearable", wearable);
                final var maximum = new CompoundTag();
                maximum.putByte("value", (byte) 64);
                components.put("minecraft:max_stack_size", maximum);
            }
            final var data = new CompoundTag();
            data.put("components", components);
            return new ItemEntry(name, id, true, ItemVersion.DataDriven, data);
        }

        private BedrockItem equipment(final String name, final int count, final int networkId) {
            // Declared selected numeric Item; no Block palette conversion is needed for admission.
            final var item = new BedrockItem(this.registry.definition(name).id(), (short) 0, (byte) count);
            item.setNetId(networkId);
            return item;
        }

        private BedrockItem item(final short auxiliary, final int count, final int networkId) {
            final var item = this.items.createNamedItem("test:stack", auxiliary, count);
            item.setNetId(networkId);
            return item;
        }

        private BedrockItem collidingItem(final boolean charcoal, final int count, final int networkId) {
            final int identifier = charcoal ? this.registry.definition("minecraft:coal").id() : 257;
            final var item = this.items.createNetworkItem(identifier, charcoal ? (short) 1 : 0, (byte) count, 0);
            item.setNetId(networkId);
            return item;
        }

        private void reset() {
            if (this.sent != null) {
                this.requests.removeRequest(this.sent.requestId());
            }
            this.sent = null;
            this.requests.setPredictingClick(true);
            this.menu.setItems(BedrockItem.emptyArray(27));
            this.inventory.getInventoryContainer().setItems(BedrockItem.emptyArray(36));
            this.inventory.getHudContainer().setItem(0, BedrockItem.empty());
        }

        private ItemStackRequestInfo click(final int slot, final int button, final ContainerInput action) {
            return this.click(this.menu, slot, button, action);
        }

        private ItemStackRequestInfo click(final Container container, final int slot, final int button, final ContainerInput action) {
            this.sent = null;
            try (var packets = mockStatic(PacketFactory.class)) {
                packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any())).thenAnswer(call -> {
                    this.sent = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                    this.requests.getRequest(this.sent.requestId()).capturePrediction(this.inventory);
                    return null;
                });
                container.handleClick(0, (short) slot, (byte) button, action);
            }
            return this.sent;
        }
    }

}
