/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.protocol.packet.InventoryPackets;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.packet.State;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.GameMode;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class CreativeInventoryActionTest {

    @Test
    void unchangedCreativeEchoPreservesTheStackWithoutOpeningOrWritingInventory() throws Exception {
        for (final boolean open : new boolean[] {true, false}) {
            final var fixture = new Fixture();
            final Item selected = fixture.palette("minecraft:apple", 3);
            final var previous = fixture.selected.copy();
            previous.setAmount(3);
            previous.setNetId(17);
            final var tag = new CompoundTag();
            tag.putInt("custom", 5);
            previous.setTag(tag);
            fixture.selected.setTag(tag.copy());
            fixture.inventory.getInventoryContainer().setItem(0, previous);
            if (!open) {
                fixture.inventory.setCurrentContainerClosed(false);
            }
            assertTrue(fixture.apply(36, selected));
            assertTrue(fixture.sent.isEmpty());
            assertFalse(fixture.requests.hasPending());
            assertFalse(fixture.requests.isWaitingForInventoryOpen());
            assertSame(previous, fixture.inventory.getInventoryContainer().getItem(0));
            assertEquals(17, previous.netId());
        }
    }

    @Test
    void changedCountOrNativeUserDataStillReplacesTheCreativeSlot() throws Exception {
        for (final boolean metadata : new boolean[] {true, false}) {
            final var fixture = new Fixture();
            final Item selected = fixture.palette("minecraft:apple", metadata ? 3 : 4);
            fixture.inventory.getInventoryContainer().setItem(0, fixture.item("minecraft:apple", 3, 17));
            if (metadata) {
                final var tag = new CompoundTag();
                tag.putInt("custom", 5);
                fixture.selected.setTag(tag);
            }
            assertTrue(fixture.apply(36, selected));
            assertEquals(1, fixture.sent.size());
            final var actions = fixture.sent.getFirst().actions();
            final var destroy = assertInstanceOf(ItemStackRequestAction.DestroyAction.class, actions.get(2));
            final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, actions.get(3));
            assertEquals(3, destroy.count());
            assertEquals(17, destroy.item().stackNetworkId());
            assertEquals(metadata ? 3 : 4, place.count());
            assertEquals(fixture.selected.tag(), fixture.inventory.getInventoryContainer().getItem(0).tag());
        }
    }

    @Test
    void creativePermissionUsesRawModesInsteadOfTheJavaDisplayMode() throws Exception {
        for (final GameType mode : new GameType[]{GameType.Survival, GameType.Adventure, GameType.Spectator, GameType.Undefined}) {
            final var fixture = new Fixture();
            when(fixture.player.gameType()).thenReturn(mode);
            when(fixture.game.getLevelGameType()).thenReturn(GameType.Creative);
            assertFalse(fixture.apply(36, fixture.palette("minecraft:apple", 1)));
            assertTrue(fixture.sent.isEmpty());
            assertFalse(fixture.requests.hasPending());
            assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
        }
        final var inherited = new Fixture();
        when(inherited.player.gameType()).thenReturn(GameType.Default);
        when(inherited.game.getLevelGameType()).thenReturn(GameType.Creative);
        assertTrue(inherited.apply(36, inherited.palette("minecraft:apple", 1)));
        assertEquals(1, inherited.sent.size());
        final var missing = new Fixture();
        when(missing.entities.getClientPlayer()).thenReturn(null);
        assertFalse(missing.apply(36, missing.palette("minecraft:apple", 1)));
        assertTrue(missing.sent.isEmpty());
    }

    @Test
    void creativeReplacementChecksDiscardLocksAndActualArmorPlacement() throws Exception {
        for (final int mode : new int[]{1, 2, 255}) {
            final var fixture = new Fixture();
            final var previous = fixture.item("minecraft:apple", 3, 17);
            final var data = new CompoundTag();
            data.putByte("minecraft:item_lock", (byte) mode);
            previous.setTag(data);
            fixture.inventory.getInventoryContainer().setItem(0, previous);
            assertFalse(fixture.apply(36, new StructuredItem(0, 0)));
            assertFalse(fixture.apply(36, fixture.palette("minecraft:diamond", 1)));
            assertEquals(previous, fixture.inventory.getInventoryContainer().getItem(0));
            assertTrue(fixture.sent.isEmpty());
            assertFalse(fixture.requests.hasPending());
        }
        final var armor = new Fixture();
        assertFalse(armor.apply(5, armor.palette("minecraft:apple", 1)));
        assertFalse(armor.apply(5, armor.palette("minecraft:carved_pumpkin", 2)));
        assertTrue(armor.sent.isEmpty());
        assertTrue(armor.apply(5, armor.palette("minecraft:carved_pumpkin", 1)));
        assertEquals(1, armor.inventory.getArmorContainer().getItem(0).amount());
        final var place = assertInstanceOf(ItemStackRequestAction.PlaceAction.class, armor.sent.getFirst().actions().getLast());
        assertEquals(ContainerEnumName.ArmorContainer, place.destination().container().name());
        assertEquals(0, place.destination().slot());
        assertEquals(1, place.count());
    }

    @Test
    void creativeDropsRejectLockedPaletteItemsAndPreserveMistypedLockData() throws Exception {
        for (final int mode : new int[]{1, 2, 255}) {
            final var fixture = new Fixture();
            final Item selected = fixture.palette("minecraft:apple", 3);
            final var data = new CompoundTag();
            data.putByte("minecraft:item_lock", (byte) mode);
            fixture.selected.setTag(data);
            assertFalse(fixture.apply(-1, selected));
            assertTrue(fixture.sent.isEmpty());
            assertFalse(fixture.requests.hasPending());
        }
        final var fixture = new Fixture();
        final Item selected = fixture.palette("minecraft:apple", 3);
        final var data = new CompoundTag();
        data.putShort("minecraft:item_lock", (short) 1);
        fixture.selected.setTag(data);
        assertTrue(fixture.apply(-1, selected));
        final var actions = fixture.sent.getFirst().actions();
        final var results = assertInstanceOf(ItemStackRequestAction.CraftResultsDeprecatedAction.class, actions.get(1));
        assertEquals(data, results.resultItems().getFirst().tag());
        final var drop = assertInstanceOf(ItemStackRequestAction.DropAction.class, actions.getLast());
        assertEquals(3, drop.count());
        assertEquals(ContainerEnumName.CreatedOutputContainer, drop.item().container().name());
        assertEquals(50, drop.item().slot());
        assertTrue(fixture.inventory.getInventoryContainer().getItem(0).isEmpty());
    }

    @Test
    void rejectedCreativeReplacementRestoresTheSourceAfterModeChanges() throws Exception {
        final var fixture = new Fixture();
        final var previous = fixture.item("minecraft:apple", 5, 17);
        final var data = new CompoundTag();
        data.putShort("minecraft:item_lock", (short) 1);
        previous.setTag(data);
        fixture.inventory.getInventoryContainer().setItem(9, previous);
        assertTrue(fixture.apply(9, fixture.palette("minecraft:diamond", 1)));
        final var request = fixture.sent.getFirst();
        assertNotEquals(previous, fixture.inventory.getInventoryContainer().getItem(9));
        when(fixture.player.gameType()).thenReturn(GameType.Survival);
        final var platform = mock(ViaBedrockPlatform.class);
        when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
        try (var via = mockStatic(ViaBedrock.class);
             var packets = mockStatic(PacketFactory.class)) {
            via.when(ViaBedrock::getPlatform).thenReturn(platform);
            fixture.requests.handleResponse(new ItemStackResponseInfo(
                    ItemStackNetResult.FailedToValidateSrcSlot, request.requestId(), List.of()));
        }
        assertFalse(fixture.requests.hasPending());
        assertEquals(previous, fixture.inventory.getInventoryContainer().getItem(9));
        assertFalse(fixture.apply(9, new StructuredItem(0, 0)));
        assertEquals(1, fixture.sent.size());
    }

    private static final class Fixture {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final EntityTracker entities = mock(EntityTracker.class);
        private final ClientPlayerEntity player = mock(ClientPlayerEntity.class);
        private final GameSessionStorage game = mock(GameSessionStorage.class);
        private final ItemRegistry registry = new ItemRegistry(new ItemEntry[0]);
        private final ItemRewriter items = mock(ItemRewriter.class, CALLS_REAL_METHODS);
        private final CreativeCatalog catalog = mock(CreativeCatalog.class);
        private final List<ItemStackRequestInfo> sent = new ArrayList<>();
        private BedrockItem selected;

        private Fixture() throws Exception {
            final var field = ItemRewriter.class.getDeclaredField("registry");
            field.setAccessible(true);
            field.set(this.items, this.registry);
            doReturn(this.user).when(this.items).user();
            doReturn(this.catalog).when(this.items).creativeCatalog();
            final var blocks = mock(BlockStateRewriter.class);
            final var names = new BlockRegistryNames(Set.of(), Map.of());
            when(blocks.restrictionBlocks(any())).thenAnswer(call -> names.restrictionBlocks(call.getArgument(0)));
            final Map<Class<?>, Object> stores = Map.of(InventoryTracker.class, this.inventory,
                    InventoryRequestTracker.class, this.requests, EntityTracker.class, this.entities,
                    GameSessionStorage.class, this.game, ItemRewriter.class, this.items, BlockStateRewriter.class, blocks);
            when(this.user.get(any())).thenAnswer(call -> stores.get(call.getArgument(0)));
            when(this.entities.getClientPlayer()).thenReturn(this.player);
            when(this.player.gameType()).thenReturn(GameType.Creative);
            when(this.player.javaGameMode()).thenReturn(GameMode.CREATIVE);
            when(this.game.getLevelGameType()).thenReturn(GameType.Survival);
            final var info = mock(ProtocolInfo.class);
            when(info.getServerState()).thenReturn(State.CONFIGURATION);
            when(this.user.getProtocolInfo()).thenReturn(info);
            this.inventory.setCurrentContainer(this.inventory.getInventoryContainer());
            this.requests.setPredictingClick(true);
        }

        private BedrockItem item(final String identifier, final int count, final int networkId) {
            final var item = new BedrockItem(this.registry.definition(identifier).id(), (short) 0, (byte) count);
            item.setNetId(networkId);
            return item;
        }

        private Item palette(final String identifier, final int count) {
            this.selected = this.item(identifier, 1, 0);
            final Item item = new StructuredItem(7, count, new StructuredDataContainer());
            when(this.catalog.creativeEntry(any())).thenReturn(new CreativeCatalog.Entry(31, 0, this.selected, item, true, false));
            return item;
        }

        private boolean apply(final int slot, final Item item) {
            try (var packets = mockStatic(PacketFactory.class)) {
                packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any())).thenAnswer(call -> {
                    final ItemStackRequestInfo request = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                    this.sent.add(request);
                    this.requests.getRequest(request.requestId()).capturePrediction(this.inventory);
                    return null;
                });
                return InventoryPackets.handleCreativeSlot(this.user, slot, item);
            }
        }
    }

}
