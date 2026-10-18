/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.raphimc.viabedrock.protocol.storage;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.NativeStoragePolicy;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextProcessingEventOrigin;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemStoragePolicy;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import net.raphimc.viabedrock.protocol.model.NativeRecipeRegistry;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.inventory.*;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BundleInventoryActionTest {

    @Test
    void boundStorageFiltersAdmitAndRejectBothJavaInsertionDirectionsBeforePrediction() throws Exception {
        for (final boolean heldOnCursor : new boolean[]{false, true}) {
            final var f = new Fixture();
            final var bundle = f.bundle(0);
            final var root = bundleItem(0);
            final var rewriter = (ItemRewriter) f.storage.get(ItemRewriter.class);
            final var items = rewriter.getItemRegistry();
            final var policy = NativeStoragePolicy.bind(new ItemStoragePolicy(64, true, List.of(),
                    List.of(Map.of("name", "minecraft:diamond"))), new NativeRecipeRegistry(items, mock(BlockStateRewriter.class)), null);
            assertNotNull(policy);
            when(rewriter.nativeStoragePolicy(any())).thenReturn(policy);
            when(rewriter.recipeDescriptor(any())).thenAnswer(call -> items.recipeDescriptor(call.getArgument(0), null));
            final var source = heldOnCursor ? f.screen : f.inventory.getHudContainer();
            final int slot = heldOnCursor ? 1 : 0;
            if (heldOnCursor) {
                f.inventory.getHudContainer().setItem(0, root);
            } else {
                f.screen.setItem(0, root);
            }
            source.setItem(slot, item(306, 4, 4));
            assertNull(f.click(heldOnCursor ? 1 : 0, 0, ContainerInput.PICKUP));
            assertEquals(4, source.getItem(slot).amount());
            assertEquals(4, source.getItem(slot).netId());
            assertEquals(0, f.nonempty(bundle));
            assertFalse(f.requests.hasPending());
            source.setItem(slot, item(523, 3, 5));
            assertNotNull(f.click(heldOnCursor ? 1 : 0, 0, ContainerInput.PICKUP));
            assertTrue(source.getItem(slot).isEmpty());
            assertEquals(523, bundle.getItem(0).identifier());
            assertEquals(3, bundle.getItem(0).amount());
            assertTrue(f.requests.hasPending());
            verify(rewriter, times(2)).nativeStoragePolicy(same(root));
        }
    }

    @Test
    void knownNoNestingPolicyRejectsAnIdentifiedStorageItemBeforeJavaPrediction() throws Exception {
        final var f = new Fixture();
        final var bundle = f.bundle(0);
        f.bundle(1);
        f.screen.setItem(0, bundleItem(0));
        f.inventory.getHudContainer().setItem(0, bundleItem(1));
        final var rewriter = (ItemRewriter) f.storage.get(ItemRewriter.class);
        final var policy = NativeStoragePolicy.bind(new ItemStoragePolicy(64, false, List.of(), List.of()),
                new NativeRecipeRegistry(rewriter.getItemRegistry(), mock(BlockStateRewriter.class)), null);
        when(rewriter.nativeStoragePolicy(any())).thenReturn(policy);
        final var properties = mock(ItemRegistry.class);
        when(properties.storageProperties(any())).thenReturn(new ItemStorageProperties(true, 4, 64));
        when(rewriter.getItemRegistry()).thenReturn(properties);
        assertNull(f.click(0, 0, ContainerInput.PICKUP));
        assertEquals(101, f.inventory.getHudContainer().getItem(0).netId());
        assertEquals(0, f.nonempty(bundle));
        assertFalse(f.requests.hasPending());
    }

    @BeforeAll
    static void initializeStructuredDataKeys() throws ClassNotFoundException {
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void javaPickupInsertsIntoZeroBundleAndMergesToNewestPosition() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        f.screen.setItem(0, bundleItem(0));
        f.inventory.getHudContainer().setItem(0, item(306, 4, 4));
        final List<ItemStackRequestAction> first = f.pickup(0, 0);
        assertEquals(List.of(new ItemStackRequestAction.PlaceAction(4,
                f.inventory.getHudContainer().requestSlotInfo(0, 4), bundle.requestSlotInfo(0, 0))), first);
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        f.inventory.getHudContainer().setItem(0, item(523, 3, 5));
        f.pickup(0, 0);
        f.inventory.getHudContainer().setItem(0, item(306, 2, 6));
        final List<ItemStackRequestAction> merge = f.pickup(0, 0);
        assertEquals(2, merge.size());
        assertEquals(new ItemStackRequestAction.SwapAction(bundle.requestSlotInfo(0, 4), bundle.requestSlotInfo(1, 5)), merge.get(0));
        assertEquals(new ItemStackRequestAction.PlaceAction(2, f.inventory.getHudContainer().requestSlotInfo(0, 6),
                bundle.requestSlotInfo(1, 4)), merge.get(1));
        assertEquals(523, bundle.getItem(0).identifier());
        assertEquals(306, bundle.getItem(1).identifier());
        assertEquals(6, bundle.getItem(1).amount());
        assertEquals(4, bundle.getItem(1).netId());
        assertEquals(0, ((ItemStackRequestAction.PlaceAction) merge.get(1)).destination().container().dynamicId());
    }

    @Test
    void cursorHeldBundlePickupInsertsAndExtractsWithoutMovingItsHolder() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        f.screen.setItem(1, item(306, 4, 4));
        final ItemStackRequestAction.PlaceAction inserted = (ItemStackRequestAction.PlaceAction) f.pickup(1, 0).get(0);
        assertEquals(f.screen.requestSlotInfo(1, 4), inserted.source());
        assertEquals(bundle.requestSlotInfo(0, 0), inserted.destination());
        assertTrue(f.screen.getItem(1).isEmpty());
        assertEquals(864, f.inventory.getHudContainer().getItem(0).identifier());
        assertEquals(100, f.inventory.getHudContainer().getItem(0).netId());
        final ItemStackRequestAction.TakeAction extracted = (ItemStackRequestAction.TakeAction) f.pickup(2, 1).get(0);
        assertEquals(bundle.requestSlotInfo(0, 4), extracted.source());
        assertEquals(f.screen.requestSlotInfo(2, 0), extracted.destination());
        assertEquals(306, f.screen.getItem(2).identifier());
        assertEquals(4, f.screen.getItem(2).amount());
        assertTrue(bundle.getItem(0).isEmpty());
        assertEquals(864, f.inventory.getHudContainer().getItem(0).identifier());
    }

    @Test
    void singleSlotSecondaryQuickCraftExtractsCursorBundleAfterDuplicateAdds() throws Exception {
        final Fixture f = new Fixture(true);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(Container.INCREMENTAL_DRAG_CHANNEL));
        f.storage.put(ChannelStorage.class, channels);
        final var game = mock(GameSessionStorage.class);
        when(game.isInventoryServerAuthoritative()).thenReturn(true);
        f.storage.put(GameSessionStorage.class, game);
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        assertTrue(f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT));
        assertTrue(f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT));
        assertTrue(f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT));
        final ItemStackRequestInfo request = f.click(-999, 6, ContainerInput.QUICK_CRAFT);
        assertNotNull(request);
        assertEquals(List.of(new ItemStackRequestAction.TakeAction(4, bundle.requestSlotInfo(0, 4),
                f.screen.requestSlotInfo(3, 0))), request.actions());
        assertEquals(4, f.screen.getItem(3).amount());
        assertTrue(bundle.getItem(0).isEmpty());
        assertEquals(bundleItem(0), f.inventory.getHudContainer().getItem(0));
        f.requests.removeRequest(request.requestId());
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 40, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertNull(f.click(-999, 6, ContainerInput.QUICK_CRAFT));
        assertTrue(f.screen.getItem(4).isEmpty());
        assertEquals(bundleItem(0), f.inventory.getHudContainer().getItem(0));
    }

    @Test
    void bundleExtractionValidatesItsWholeStackBeforePlacingArmor() throws Exception {
        final Fixture f = new Fixture(true);
        final var items = (ItemRewriter) f.storage.get(ItemRewriter.class);
        final int pumpkin = items.getItemRegistry().definition("minecraft:carved_pumpkin").id();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(pumpkin, 3, 4));
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        assertNull(f.click(5, 1, ContainerInput.PICKUP));
        assertEquals(3, bundle.getItem(0).amount());
        assertTrue(f.inventory.getArmorContainer().getItem(0).isEmpty());
        bundle.setItem(0, item(pumpkin, 1, 4));
        assertNotNull(f.click(5, 1, ContainerInput.PICKUP));
        assertEquals(1, f.inventory.getArmorContainer().getItem(0).amount());
        assertTrue(bundle.getItem(0).isEmpty());
    }

    @Test
    void secondaryQuickCraftIgnoresInvalidSlotsBeforeSingleSlotPickup() throws Exception {
        final Fixture f = new Fixture(true);
        f.screen.setItem(4, item(523, 3, 5));
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 999, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 0, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 5, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 40, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertNull(f.click(-999, 6, ContainerInput.QUICK_CRAFT));
        assertEquals(4, bundle.getItem(0).amount());
        assertEquals(3, f.screen.getItem(4).amount());
        assertEquals(523, f.screen.getItem(4).identifier());
        assertEquals(bundleItem(0), f.inventory.getHudContainer().getItem(0));
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 999, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 0, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 5, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 40, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertEquals(List.of(new ItemStackRequestAction.TakeAction(4, bundle.requestSlotInfo(0, 4),
                f.screen.requestSlotInfo(3, 0))), f.click(-999, 6, ContainerInput.QUICK_CRAFT).actions());
    }

    @Test
    void mismatchedQuickCraftPhaseClearsStateBeforeFreshBundleExtraction() throws Exception {
        final Fixture f = new Fixture(true);
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertNull(f.click(-999, 2, ContainerInput.QUICK_CRAFT));
        assertNull(f.click(-999, 6, ContainerInput.QUICK_CRAFT));
        assertEquals(4, bundle.getItem(0).amount());
        assertTrue(f.screen.getItem(3).isEmpty());
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertInstanceOf(ItemStackRequestAction.TakeAction.class, f.click(-999, 6, ContainerInput.QUICK_CRAFT).actions().get(0));
    }

    @Test
    void multiSlotSecondaryQuickCraftKeepsOrdinaryRightDragDistribution() throws Exception {
        final Fixture f = new Fixture(true);
        f.inventory.getHudContainer().setItem(0, item(306, 5, 4));
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 40, (byte) 5, ContainerInput.QUICK_CRAFT);
        final ItemStackRequestInfo request = f.click(-999, 6, ContainerInput.QUICK_CRAFT);
        assertEquals(List.of(new ItemStackRequestAction.PlaceAction(1, f.inventory.getHudContainer().requestSlotInfo(0, 4),
                        f.screen.requestSlotInfo(3, 0)),
                new ItemStackRequestAction.PlaceAction(1, f.inventory.getHudContainer().requestSlotInfo(0, 4),
                        f.screen.requestSlotInfo(4, 0))), request.actions());
        assertEquals(1, f.screen.getItem(3).amount());
        assertEquals(1, f.screen.getItem(4).amount());
        assertEquals(3, f.inventory.getHudContainer().getItem(0).amount());
    }

    @Test
    void queuedSecondaryQuickCraftRejectionRestoresBundleAndAllowsFreshRetry() throws Exception {
        final Fixture f = new Fixture(true);
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        f.inventory.getHudContainer().setItem(0, bundleItem(0));
        f.requests.addRequest(f.request(List.of()));
        assertTrue(f.requests.queueClick(f.screen, 0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT));
        assertTrue(f.requests.queueClick(f.screen, 0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT));
        assertTrue(f.requests.queueClick(f.screen, 0, (short) -999, (byte) 6, ContainerInput.QUICK_CRAFT));
        f.requests.drainQueuedInteractions();
        assertEquals(4, bundle.getItem(0).amount());
        f.requests.removeRequest(-3);
        final ItemStackRequestInfo[] captured = new ItemStackRequestInfo[1];
        try (var packets = mockStatic(PacketFactory.class)) {
            packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(call -> {
                captured[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                f.requests.getRequest(captured[0].requestId()).capturePrediction(f.inventory);
                return null;
            });
            f.requests.drainQueuedInteractions();
        }
        assertNotNull(captured[0]);
        assertInstanceOf(ItemStackRequestAction.TakeAction.class, captured[0].actions().get(0));
        assertEquals(4, f.screen.getItem(3).amount());
        assertTrue(bundle.getItem(0).isEmpty());
        assertTrue(f.requests.queueClick(f.screen, 0, (short) 39, (byte) 0, ContainerInput.PICKUP));
        final ViaBedrockPlatform platform = mock(ViaBedrockPlatform.class);
        when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
        try (var via = mockStatic(ViaBedrock.class);
             var packets = mockStatic(PacketFactory.class)) {
            via.when(ViaBedrock::getPlatform).thenReturn(platform);
            f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.FailedToValidateSrcSlot, captured[0].requestId(), List.of()));
            f.requests.drainQueuedInteractions();
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(any(), any()), never());
        }
        assertFalse(f.requests.hasPending());
        assertEquals(4, bundle.getItem(0).amount());
        assertTrue(f.screen.getItem(3).isEmpty());
        assertEquals(bundleItem(0), f.inventory.getHudContainer().getItem(0));
        f.screen.handleClick(0, (short) -999, (byte) 4, ContainerInput.QUICK_CRAFT);
        f.screen.handleClick(0, (short) 39, (byte) 5, ContainerInput.QUICK_CRAFT);
        assertInstanceOf(ItemStackRequestAction.TakeAction.class, f.click(-999, 6, ContainerInput.QUICK_CRAFT).actions().get(0));
    }

    @Test
    void queuedSelectionIsAppliedBeforeTheQueuedExtraction() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(523, 3, 5));
        bundle.setItem(1, item(306, 4, 4));
        f.screen.setItem(0, bundleItem(0));
        f.requests.addRequest(f.request(List.of(bundle.copy())));
        assertTrue(f.requests.queueBundleSelection(f.screen, (short) 0, 1));
        assertTrue(f.requests.queueClick(f.screen, 0, (short) 0, (byte) 1, ContainerInput.PICKUP));
        f.requests.drainQueuedInteractions();
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        f.requests.removeRequest(-3);
        try (var packets = mockStatic(PacketFactory.class)) {
            f.requests.drainQueuedInteractions();
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any()));
        }
        assertEquals(523, f.inventory.getHudContainer().getItem(0).identifier());
        assertEquals(306, bundle.getItem(0).identifier());
        assertTrue(f.requests.hasPending());
    }

    @Test
    void rejectedResponseRestoresPredictionAndDiscardsDependentClicks() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        final InventoryRequestStorage request = f.request(List.of(bundle.copy()));
        f.requests.addRequest(request);
        bundle.extract(f.inventory.getHudContainer(), 0, false);
        request.capturePrediction(f.inventory);
        assertTrue(f.requests.queueClick(f.screen, 0, (short) 2, (byte) 0, ContainerInput.PICKUP));
        final ViaBedrockPlatform platform = mock(ViaBedrockPlatform.class);
        when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
        try (var via = mockStatic(ViaBedrock.class);
             var packets = mockStatic(PacketFactory.class)) {
            via.when(ViaBedrock::getPlatform).thenReturn(platform);
            f.requests.handleResponse(new ItemStackResponseInfo(ItemStackNetResult.FailedToValidateSrcSlot, -3, List.of()));
            assertFalse(f.requests.hasPending());
            assertEquals(4, bundle.getItem(0).amount());
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            f.requests.drainQueuedInteractions();
            packets.verify(() -> PacketFactory.sendBedrockInventoryRequest(any(), any()), never());
        }
    }

    @Test
    void selectedExtractionCompactsFollowingStacksAndClearsTrailingSlot() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(523, 3, 5));
        bundle.setItem(1, item(306, 6, 4));
        f.screen.setItem(0, bundleItem(0));
        f.screen.selectBundleItem((short) 0, 1);
        final List<ItemStackRequestAction> actions = f.pickup(0, 1);
        assertEquals(List.of(new ItemStackRequestAction.TakeAction(3, bundle.requestSlotInfo(0, 5),
                        f.inventory.getHudContainer().requestSlotInfo(0, 0)),
                new ItemStackRequestAction.PlaceAction(6, bundle.requestSlotInfo(1, 4), bundle.requestSlotInfo(0, 0))), actions);
        assertEquals(523, f.inventory.getHudContainer().getItem(0).identifier());
        assertEquals(306, bundle.getItem(0).identifier());
        assertTrue(bundle.getItem(1).isEmpty());
        assertEquals(306, bundle.selectedItem(true).identifier());
    }

    @Test
    void sparseSelectionExtractsItsRealSourceAndMovesOnlyFollowingItems() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        bundle.setItem(3, item(523, 3, 5));
        bundle.setItem(63, item(331, 2, 6));
        f.screen.setItem(0, bundleItem(0));
        f.screen.selectBundleItem((short) 0, 1);
        assertEquals(523, bundle.selectedItem(true).identifier());
        final List<ItemStackRequestAction> actions = f.pickup(0, 1);
        assertEquals(List.of(new ItemStackRequestAction.TakeAction(3, bundle.requestSlotInfo(3, 5),
                        f.inventory.getHudContainer().requestSlotInfo(0, 0)),
                new ItemStackRequestAction.PlaceAction(2, bundle.requestSlotInfo(63, 6), bundle.requestSlotInfo(3, 0))), actions);
        assertEquals(523, f.inventory.getHudContainer().getItem(0).identifier());
        assertEquals(306, bundle.getItem(0).identifier());
        assertEquals(331, bundle.getItem(3).identifier());
        assertTrue(bundle.getItem(63).isEmpty());
        assertEquals(331, bundle.selectedItem(true).identifier());
    }

    @Test
    void sparseInsertionReclaimsGapsWhenTheLastSlotIsOccupied() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(523, 3, 5));
        bundle.setItem(63, item(331, 2, 6));
        f.screen.setItem(0, bundleItem(0));
        f.inventory.getHudContainer().setItem(0, item(306, 4, 4));
        final List<ItemStackRequestAction> actions = f.pickup(0, 0);
        assertEquals(List.of(new ItemStackRequestAction.PlaceAction(2, bundle.requestSlotInfo(63, 6), bundle.requestSlotInfo(1, 0)),
                new ItemStackRequestAction.PlaceAction(4, f.inventory.getHudContainer().requestSlotInfo(0, 4), bundle.requestSlotInfo(2, 0))), actions);
        assertEquals(523, bundle.getItem(0).identifier());
        assertEquals(331, bundle.getItem(1).identifier());
        assertEquals(306, bundle.getItem(2).identifier());
        assertTrue(bundle.getItem(63).isEmpty());
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void sparseMergeMovesTheMatchedStackAcrossRealOccupiedSlots() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(306, 4, 4));
        bundle.setItem(63, item(523, 3, 5));
        f.screen.setItem(0, bundleItem(0));
        f.inventory.getHudContainer().setItem(0, item(306, 2, 6));
        final List<ItemStackRequestAction> actions = f.pickup(0, 0);
        assertEquals(List.of(new ItemStackRequestAction.SwapAction(bundle.requestSlotInfo(0, 4), bundle.requestSlotInfo(63, 5)),
                new ItemStackRequestAction.PlaceAction(2, f.inventory.getHudContainer().requestSlotInfo(0, 6), bundle.requestSlotInfo(63, 4))), actions);
        assertEquals(523, bundle.getItem(0).identifier());
        assertEquals(306, bundle.getItem(63).identifier());
        assertEquals(6, bundle.getItem(63).amount());
        assertEquals(4, bundle.getItem(63).netId());
        assertTrue(bundle.getItem(1).isEmpty());
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
    }

    @Test
    void missingLaterNetworkIdRejectsExtractionWithoutChangingItemsOrSelection() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(523, 3, 5));
        bundle.setItem(3, item(306, 4, 4));
        final BedrockItem unknown = item(331, 2, 6);
        unknown.setNetId(null);
        bundle.setItem(63, unknown);
        bundle.toggleSelectedItem(2);
        final BedrockItem[] before = bundle.copy().getItems();

        assertTrue(bundle.extract(f.inventory.getHudContainer(), 0, true).isEmpty());
        assertArrayEquals(before, bundle.getItems());
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        assertEquals(523, bundle.selectedItem(true).identifier());
    }

    @Test
    void missingLaterNetworkIdRejectsInsertionBeforeSwappingOrCompacting() throws Exception {
        for (final boolean merge : List.of(false, true)) {
            final Fixture f = new Fixture();
            final BundleContainer bundle = f.bundle(0);
            bundle.setItem(0, item(merge ? 306 : 523, 4, 4));
            bundle.setItem(3, item(523, 3, 5));
            final BedrockItem unknown = item(331, 2, 6);
            unknown.setNetId(null);
            bundle.setItem(63, unknown);
            final BedrockItem incoming = item(306, 2, 7);
            f.screen.setItem(1, incoming.copy());
            final BedrockItem[] before = bundle.copy().getItems();

            assertTrue(bundle.insert(f.screen, 1).isEmpty());
            assertArrayEquals(before, bundle.getItems());
            assertEquals(incoming, f.screen.getItem(1));
        }
    }

    @Test
    void nestingCapacityAndFullOrBannedInsertionLeaveSourceAndContentsIntact() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer outer = f.bundle(0);
        final BundleContainer inner = f.bundle(1);
        inner.setItem(0, item(306, 4, 4));
        f.screen.setItem(1, bundleItem(1));
        assertEquals(1, outer.insert(f.screen, 1).size());
        f.screen.setItem(2, item(523, 57, 5));
        final ItemStackRequestAction.PlaceAction fill = (ItemStackRequestAction.PlaceAction) outer.insert(f.screen, 2).get(0);
        assertEquals(56, fill.count());
        assertEquals(1, f.screen.getItem(2).amount());
        assertTrue(outer.insert(f.screen, 2).isEmpty());
        assertEquals(56, outer.getItem(1).amount());
        assertEquals(4, inner.getItem(0).amount());
        final BundleContainer empty = f.bundle(2);
        f.screen.setItem(3, item(700, 1, 8));
        assertTrue(empty.insert(f.screen, 3).isEmpty());
        assertEquals(8, f.screen.getItem(3).netId());
        f.screen.setItem(3, item(500, 16, 9));
        assertEquals(16, ((ItemStackRequestAction.PlaceAction) empty.insert(f.screen, 3).get(0)).count());
        f.screen.setItem(3, item(306, 1, 10));
        assertTrue(empty.insert(f.screen, 3).isEmpty());
        assertEquals(16, empty.getItem(0).amount());
    }

    @Test
    void missingNestedIdentityAndCyclesDoNotGenerateRequests() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer zero = f.bundle(0);
        final BundleContainer one = f.bundle(1);
        one.setItem(0, bundleItem(0));
        f.screen.setItem(1, bundleItem(1));
        assertTrue(zero.insert(f.screen, 1).isEmpty());
        assertEquals(1, f.screen.getItem(1).amount());
        f.screen.setItem(1, bundleItem(3));
        assertTrue(zero.insert(f.screen, 1).isEmpty());
        assertTrue(zero.getItem(0).isEmpty());
    }

    @Test
    void cursorBundleExtractionIgnoresSelectionAndDoesNotOverwriteOccupiedSlot() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer bundle = f.bundle(0);
        bundle.setItem(0, item(523, 3, 5));
        bundle.setItem(1, item(306, 4, 4));
        bundle.toggleSelectedItem(1);
        f.screen.setItem(2, item(500, 1, 9));
        assertTrue(bundle.extract(f.screen, 2, false).isEmpty());
        assertEquals(2, f.nonempty(bundle));
        final ItemStackRequestAction.TakeAction action = (ItemStackRequestAction.TakeAction) bundle.extract(f.screen, 3, false).get(0);
        assertEquals(bundle.requestSlotInfo(1, 4), action.source());
        assertEquals(306, f.screen.getItem(3).identifier());
        assertEquals(523, bundle.getItem(0).identifier());
        assertTrue(bundle.getItem(1).isEmpty());
    }

    @Test
    void rejectionRestoresBothDynamicIdentitiesAndSourceButPreservesNewAuthoritativeUpdate() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer zero = f.bundle(0);
        final BundleContainer one = f.bundle(1);
        zero.setItem(0, item(306, 4, 4));
        one.setItem(0, item(523, 3, 5));
        final InventoryRequestStorage request = f.request(List.of(zero.copy(), one.copy()));
        zero.extract(f.inventory.getHudContainer(), 0, false);
        one.setItem(0, BedrockItem.empty());
        request.capturePrediction(f.inventory);
        assertEquals(4, request.predictedItem(f.inventory.getHudContainer(), 0).amount());
        assertTrue(request.predictedItem(zero, 0).isEmpty());
        assertTrue(request.predictedItem(one, 0).isEmpty());
        assertTrue(f.requests.restoreRejectedRequest(request).containsAll(List.of(zero, one)));
        assertEquals(4, zero.getItem(0).amount());
        assertEquals(3, one.getItem(0).amount());
        assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
        final InventoryRequestStorage newerRequest = f.request(List.of(zero.copy(), one.copy()));
        zero.setItem(0, item(306, 2, 40));
        zero.markServerUpdate();
        one.setItem(0, BedrockItem.empty());
        newerRequest.capturePrediction(f.inventory);
        f.requests.restoreRejectedRequest(newerRequest);
        assertEquals(40, zero.getItem(0).netId());
        assertEquals(2, zero.getItem(0).amount());
        assertEquals(3, one.getItem(0).amount());
    }

    @Test
    void successUsesDynamicPredictionIdentityAfterContentChangesAndRejectsOutOfBoundsSlot() throws Exception {
        final Fixture f = new Fixture();
        final BundleContainer zero = f.bundle(0);
        final InventoryRequestStorage request = f.request(List.of(zero.copy()));
        zero.setItem(0, item(306, 4, 4));
        request.capturePrediction(f.inventory);
        zero.setItem(0, item(523, 1, 10));
        final ItemStackResponseInfo response = new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                List.of(new ItemStackResponseContainerInfo(zero.getFullContainerName(0),
                        List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 4, 41, "", null, 0)))));
        assertTrue(f.requests.applySuccessfulResponse(response, request).contains(zero));
        assertEquals(306, zero.getItem(0).identifier());
        assertEquals(41, zero.getItem(0).netId());
        assertTrue(zero.ownsBedrockSlot(zero.getFullContainerName(0), 63));
        assertFalse(zero.ownsBedrockSlot(zero.getFullContainerName(0), 64));
        assertFalse(zero.ownsBedrockSlot(new FullContainerName(ContainerEnumName.DynamicContainer, 1), 0));
    }

    @Test
    void lateResponsesPreserveReplacementBundleWithReusedDynamicId() throws Exception {
        for (final boolean rejected : new boolean[] {false, true}) {
            final Fixture f = new Fixture();
            final var original = f.bundle(0);
            original.setItem(0, item(306, 4, 4));
            final var request = f.request(List.of(original.copy()));
            original.setItem(0, item(306, 2, 4));
            request.capturePrediction(f.inventory);
            final var replacement = f.bundle(0);
            replacement.setItem(0, item(523, 3, 40));
            if (rejected) {
                f.requests.restoreRejectedRequest(request);
            } else {
                f.requests.applySuccessfulResponse(new ItemStackResponseInfo(ItemStackNetResult.Success, -3,
                        List.of(new ItemStackResponseContainerInfo(original.getFullContainerName(0),
                                List.of(new ItemStackResponseSlotInfo((byte) 0, (byte) 0, (byte) 2, 4, "", null, 0))))), request);
            }
            assertEquals(523, replacement.getItem(0).identifier());
            assertEquals(3, replacement.getItem(0).amount());
            assertEquals(40, replacement.getItem(0).netId());
        }
    }

    @Test
    void zeroCapacityItemsDoNotEnterBundlesOrBreakExistingWeightCalculation() throws Exception {
        final Fixture f = new Fixture();
        final ItemRewriter rewriter = (ItemRewriter) f.storage.get(ItemRewriter.class);
        doReturn(0).when(rewriter).maxStackSize(any());
        final BundleContainer bundle = f.bundle(0);
        f.inventory.getHudContainer().setItem(0, item(306, 4, 4));
        assertTrue(bundle.insert(f.inventory.getHudContainer(), 0).isEmpty());
        assertEquals(4, f.inventory.getHudContainer().getItem(0).amount());
        assertTrue(bundle.getItem(0).isEmpty());

        bundle.setItem(0, item(523, 1, 5));
        doAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 523 ? 0 : 64)
                .when(rewriter).maxStackSize(any());
        assertTrue(bundle.insert(f.inventory.getHudContainer(), 0).isEmpty());
        assertEquals(4, f.inventory.getHudContainer().getItem(0).amount());
        assertEquals(1, bundle.getItem(0).amount());
    }

    private static BedrockItem item(final int identifier, final int amount, final int networkId) {
        final BedrockItem item = new BedrockItem(identifier);
        item.setAmount(amount);
        item.setNetId(networkId);
        return item;
    }

    private static BedrockItem bundleItem(final int id) {
        final BedrockItem bundle = item(864, 1, 100 + id);
        final CompoundTag tag = new CompoundTag();
        tag.putInt("bundle_id", id);
        bundle.setTag(tag);
        return bundle;
    }

    private static final class Fixture {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> method.getName().equals("get") ? this.storage.get(args[0]) : null);
        private final Map<FullContainerName, BundleContainer> registry = new HashMap<>();
        private final InventoryTracker inventory = new InventoryTracker(this.user) {
            @Override
            public void setCursorItemDrag(final boolean dragging) {
                // This offline fixture covers bundle actions. Protocol2225InventoryTest covers notification transport.
            }

            @Override
            public Container getContainerServerbound(final byte id) {
                return id == Fixture.this.screen.containerId() ? Fixture.this.screen : super.getContainerServerbound(id);
            }

            @Override
            public Container getContainerClientbound(final byte id, final FullContainerName name, final BedrockItem storageItem) {
                return id == Fixture.this.screen.containerId() ? Fixture.this.screen : super.getContainerClientbound(id, name, storageItem);
            }

            @Override
            public BundleContainer getDynamicContainer(final FullContainerName name) {
                return Fixture.this.registry.get(name);
            }

            @Override
            public Container getContainerFromName(final FullContainerName name, final int slot) {
                return name.name() == ContainerEnumName.DynamicContainer ? Fixture.this.registry.get(name) : super.getContainerFromName(name, slot);
            }
        };
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final Container screen;

        private Fixture() throws Exception {
            this(false);
        }

        private Fixture(final boolean playerInventory) throws Exception {
            this.screen = playerInventory ? this.inventory.getInventoryContainer()
                    : new Container(this.user, (byte) 5, ContainerType.CONTAINER, null, null, 9) { };
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            final ItemRewriter rewriter = mock(ItemRewriter.class);
            final BiMap<String, Integer> identifiers = HashBiMap.create(Map.of("minecraft:bundle", 864, "minecraft:diamond", 306,
                    "minecraft:emerald", 523, "minecraft:egg", 500, "minecraft:shulker_box", 700));
            when(rewriter.getItems()).thenReturn(identifiers);
            when(rewriter.getItemRegistry()).thenReturn(new ItemRegistry(identifiers.entrySet().stream()
                    .map(entry -> new ItemEntry(entry.getKey(), entry.getValue(), false, ItemVersion.Legacy, null))
                    .toArray(ItemEntry[]::new)));
            when(rewriter.itemIdentifier(org.mockito.ArgumentMatchers.any(BedrockItem.class))).thenAnswer(call -> identifiers.inverse().get(((BedrockItem) call.getArgument(0)).identifier()));
            when(rewriter.isBundle(any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier() == 864);
            when(rewriter.maxStackSize(any())).thenAnswer(call -> {
                final int identifier = ((BedrockItem) call.getArgument(0)).identifier();
                return identifier == 500 ? 16 : identifier == 864 || identifier == 700 ? 1 : 64;
            });
            this.storage.put(ItemRewriter.class, rewriter);
            this.requests.setPredictingClick(true);
        }

        private BundleContainer bundle(final int id) {
            final FullContainerName name = new FullContainerName(ContainerEnumName.DynamicContainer, id);
            final BundleContainer bundle = new BundleContainer(this.user, name);
            this.registry.put(name, bundle);
            return bundle;
        }

        private InventoryRequestStorage request(final List<Container> containers) {
            return new InventoryRequestStorage(new ItemStackRequestInfo(-3, List.of(), List.of(), TextProcessingEventOrigin.unknown),
                    0, this.inventory.getHudContainer().copy(), containers);
        }

        private List<ItemStackRequestAction> pickup(final int slot, final int button) {
            final ItemStackRequestInfo request = this.click(slot, button, ContainerInput.PICKUP);
            assertNotNull(request);
            this.requests.removeRequest(request.requestId());
            return request.actions();
        }

        private ItemStackRequestInfo click(final int slot, final int button, final ContainerInput action) {
            final ItemStackRequestInfo[] captured = new ItemStackRequestInfo[1];
            try (var packets = mockStatic(PacketFactory.class)) {
                packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any()))
                        .thenAnswer(call -> {
                            captured[0] = ((ItemStackRequestInfo[]) call.getArgument(1))[0];
                            this.requests.getRequest(captured[0].requestId()).capturePrediction(this.inventory);
                            return null;
                        });
                this.screen.handleClick(0, (short) slot, (byte) button, action);
            }
            return captured[0];
        }

        private int nonempty(final BundleContainer bundle) {
            int count = 0;
            for (final BedrockItem item : bundle.getItems()) {
                if (!item.isEmpty()) {
                    count++;
                }
            }
            return count;
        }
    }

}
