/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import net.raphimc.viabedrock.api.resourcepack.ui.UiTestPrograms;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleResult;
import net.raphimc.viabedrock.api.model.NativeCookingControl;
import net.raphimc.viabedrock.api.model.NativeCookingMessage;
import net.raphimc.viabedrock.api.model.NativeCookingProgress;
import net.raphimc.viabedrock.api.model.NativeCookingActionResult;
import net.raphimc.viabedrock.api.model.NativeCookingQuery;
import net.raphimc.viabedrock.api.model.NativeCookingQueryResult;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.api.model.container.block.SmokerContainer;
import net.raphimc.viabedrock.api.model.container.block.BlastFurnaceContainer;
import net.raphimc.viabedrock.api.resourcepack.ui.CookingUi;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.protocol.packet.State;
import net.raphimc.viabedrock.api.model.NativeBundleResult;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryAction;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryResult;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.NativeBundleActionSession;
import net.raphimc.viabedrock.api.model.container.NativeBundleInputSession;
import net.raphimc.viabedrock.api.model.container.NativeStoragePolicy;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.container.block.CraftingTableContainer;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerEnumName;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemStackNetResult;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.ItemEntry;
import net.raphimc.viabedrock.protocol.model.ItemRegistry;
import net.raphimc.viabedrock.protocol.model.ItemStoragePolicy;
import net.raphimc.viabedrock.protocol.model.ItemStorageProperties;
import net.raphimc.viabedrock.protocol.model.NativeRecipeRegistry;
import net.raphimc.viabedrock.protocol.model.PlayerRecipeContext;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseContainerInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackResponseSlotInfo;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeBundleActionSessionTest {

    @Test
    void cookingBundleRequestsRetainAllSnapshotFieldsAndShareSearchReplayProtection() {
        try (var f = new Fixture()) {
            final var state = f.cookingState();
            f.bundle.setItem(0, item(30031, 2, 100));
            f.bundle.setItem(3, item(30032, 5, 103));
            f.bundle.setItem(7, item(30031, 9, 107));
            final var message = state.begin(new ContainerUi.Title("container.furnace", true)).message();
            final var source = NativeCookingControl.forMessage(message, NativeCookingControl.Mode.ACTIVATE);
            for (int changed = 0; changed < 6; changed++) {
                final var wrong = new NativeCookingControl(changed == 0 ? source.menuId() + 1 : source.menuId(),
                        source.sequence() + (changed == 1 ? 1 : 0), source.updateSequence() + (changed == 2 ? 1 : 0),
                        source.menuRevision() + (changed == 3 ? 1 : 0), source.inventoryRevision() + (changed == 4 ? 1 : 0),
                        source.cursorRevision() + (changed == 5 ? 1 : 0), NativeCookingControl.Mode.ACTIVATE);
                assertNull(state.handleBundleAction(new NativeCookingBundleAction(wrong, "inventory_items", 0,
                        NativeBundleAction.Kind.SECONDARY, 2, 2, 1)));
            }
            for (final String absent : List.of("crafting_input_items", "container_items")) {
                assertNull(state.handleBundleAction(new NativeCookingBundleAction(source, absent, 0,
                        NativeBundleAction.Kind.SECONDARY, 2, 2, 1)));
            }
            assertTrue(f.sent.isEmpty());
            final var input = new NativeCookingBundleAction(source, "inventory_items", 0,
                    NativeBundleAction.Kind.SECONDARY, 2, 2, 2);
            assertEquals(new NativeBundleActionSession.Outcome(true, 1), state.handleBundleAction(input));
            final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(3, 103), take.source());
            assertEquals(f.inventory.getHudContainer().requestSlotInfo(0, 0), take.destination());
            assertTrue(state.update().message().updateSequence() > message.updateSequence());
            assertNull(state.handleBundleAction(input));
            assertFalse(state.handleQuery(new NativeCookingQuery(source, 2, "late")));
            f.requests.handleResponse(rejected(f.sent.getFirst()));
            assertEquals(item(30032, 5, 103), f.bundle.getItem(3));
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            final var replacement = state.update().message();
            assertTrue(replacement.updateSequence() > message.updateSequence());
            assertNull(state.handleBundleAction(new NativeCookingBundleAction(source, "inventory_items", 0,
                    NativeBundleAction.Kind.SECONDARY, 2, 2, 3)));
            assertTrue(state.handleQuery(NativeCookingQuery.forMessage(replacement, 3, "fresh")));
            assertEquals(1, f.sent.size());
        }
    }

    @Test
    void cookingStationAliasesUseThePhysicalBundleAndPreserveBothSourcesAfterRejection() {
        for (final var family : CookingUi.Family.values()) {
            try (var f = new Fixture()) {
                final var state = f.cookingState(family);
                final var station = f.inventory.getCurrentContainer();
                station.setItem(0, f.player.getItem(9));
                f.player.setItem(9, BedrockItem.empty());
                f.inventory.getHudContainer().setItem(0, item(30031, 5, 201));
                final var frame = state.begin(new ContainerUi.Title("container.furnace", true)).message();
                final var action = new NativeCookingBundleAction(NativeCookingControl.forMessage(frame, NativeCookingControl.Mode.ACTIVATE),
                        "furnace_ingredient_items", 0, NativeBundleAction.Kind.PRIMARY, 2, -1, 1);
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), state.handleBundleAction(action), family.toString());
                final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
                assertEquals(f.inventory.getHudContainer().requestSlotInfo(0, 201), take.source());
                assertEquals(f.bundle.requestSlotInfo(0, 0), take.destination());
                f.requests.handleResponse(rejected(f.sent.getFirst()));
                assertEquals(item(30031, 5, 201), f.inventory.getHudContainer().getItem(0));
                assertTrue(f.bundle.getItem(0).isEmpty());
                assertEquals(30030, station.getItem(0).identifier());
                f.player.setItem(10, f.inventory.getHudContainer().getItem(0));
                f.inventory.getHudContainer().setItem(0, station.getItem(0));
                station.setItem(0, BedrockItem.empty());
                f.bundle.setItem(3, item(30032, 5, 103));
                // Declare destination refusal independently of a station's fuel metadata.
                final var refusing = spy(station);
                doReturn(false).when(refusing).canPlaceItem(eq(1), any(), anyInt());
                f.inventory.setCurrentContainerClosed(false);
                f.inventory.setCurrentContainer(refusing);
                final var unchanged = state.begin(new ContainerUi.Title("container.furnace", true)).message();
                final var nonmutating = new NativeCookingBundleAction(NativeCookingControl.forMessage(unchanged,
                        NativeCookingControl.Mode.ACTIVATE), "furnace_fuel_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 3, 1);
                assertEquals(new NativeBundleActionSession.Outcome(true, 0), state.handleBundleAction(nonmutating));
                assertTrue(state.current(nonmutating.source()), "A refused destination does not require a new item publication");
                assertNull(state.update());
                assertEquals(1, f.sent.size());
                assertEquals(item(30032, 5, 103), f.bundle.getItem(3));
            }
        }
    }

    @Test
    void cookingDynamicContentsRepublishWithoutRootChangesAndAnOldOpeningCannotExtract() {
        try (var f = new Fixture()) {
            final var state = f.cookingState();
            f.bundle.setItem(3, item(30032, 5, 103));
            final var first = state.begin(new ContainerUi.Title("container.furnace", true)).message();
            final var source = NativeCookingControl.forMessage(first, NativeCookingControl.Mode.ACTIVATE);
            f.bundle.setItem(3, item(30032, 4, 104));
            final var changed = state.update();
            assertNotNull(changed, "Dynamic bundle contents must publish new cooking authority");
            final var next = changed.message();
            assertEquals(first.menuRevision(), next.menuRevision());
            assertEquals(first.inventoryRevision(), next.inventoryRevision());
            assertEquals(first.cursorRevision(), next.cursorRevision());
            assertTrue(next.updateSequence() > first.updateSequence());
            assertNull(state.handleBundleAction(new NativeCookingBundleAction(source, "inventory_items", 0,
                    NativeBundleAction.Kind.SECONDARY, 2, 3, 1)));
            final var reopened = state.begin(new ContainerUi.Title("container.furnace", true)).message();
            assertTrue(reopened.sequence() > next.sequence());
            assertNull(state.handleBundleAction(new NativeCookingBundleAction(NativeCookingControl.forMessage(next,
                    NativeCookingControl.Mode.ACTIVATE), "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 3, 1)));
            assertTrue(f.sent.isEmpty());
            assertEquals(item(30032, 4, 104), f.bundle.getItem(3));
        }
    }

    @Test
    void workbenchInputsRetainSparseNativeSlotsThroughPredictionAndRejection() {
        for (final boolean rootOnCursor : new boolean[]{false, true}) {
            try (var f = new Fixture()) {
                final var root = f.player.getItem(9);
                f.player.setItem(9, BedrockItem.empty());
                f.inventory.setCurrentContainerClosed(false);
                final var table = new CraftingTableContainer(f.user, (byte) 5, null, null);
                f.inventory.setCurrentContainer(table);
                final var cursor = f.inventory.getHudContainer();
                table.setItem(32, rootOnCursor ? item(30031, 5, 201) : root);
                cursor.setItem(0, rootOnCursor ? root : item(30031, 5, 201));
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), input.execute(action(published, 1,
                        "crafting_input_items", 0, NativeBundleAction.Kind.PRIMARY, 2)));
                final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
                assertEquals(rootOnCursor ? table.requestSlotInfo(32, 201) : cursor.requestSlotInfo(0, 201), take.source());
                assertEquals(item(30031, 5, -3), f.bundle.getItem(0));
                f.requests.handleResponse(rejected(f.sent.getFirst()));
                assertEquals(rootOnCursor ? item(30031, 5, 201) : root, table.getItem(32));
                assertEquals(rootOnCursor ? root : item(30031, 5, 201), cursor.getItem(0));
                assertTrue(f.bundle.getItem(0).isEmpty());
            }
        }
    }

    @Test
    void publishedPrimaryInputChoosesTheCanonicalRootInEitherCursorDirection() {
        for (final boolean rootOnCursor : new boolean[]{false, true}) {
            try (var f = new Fixture()) {
                final var cursor = f.inventory.getHudContainer();
                if (rootOnCursor) {
                    cursor.setItem(0, f.player.getItem(9));
                    f.player.setItem(9, BedrockItem.empty());
                    f.player.setItem(10, item(30031, 5, 201));
                } else {
                    cursor.setItem(0, item(30031, 5, 201));
                }
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                final var result = input.execute(action(published, 1, "inventory_items", rootOnCursor ? 1 : 0, NativeBundleAction.Kind.PRIMARY, 2));
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), result);
                final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
                assertEquals(rootOnCursor ? f.player.requestSlotInfo(10, 201) : cursor.requestSlotInfo(0, 201), take.source());
                assertEquals(f.bundle.requestSlotInfo(0, 0), take.destination());
                assertEquals(item(30031, 5, -3), f.bundle.getItem(0));
                assertFalse(input.current());
            }
        }
    }

    @Test
    void publishedSecondaryInputUsesDefaultExtractionAndRequiresHoverForAnEmptyCursor() {
        for (final boolean rootOnCursor : new boolean[]{false, true}) {
            try (var f = new Fixture()) {
                final var cursor = f.inventory.getHudContainer();
                f.bundle.setItem(3, item(30032, 5, 103));
                if (rootOnCursor) {
                    cursor.setItem(0, f.player.getItem(9));
                    f.player.setItem(9, BedrockItem.empty());
                }
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                if (!rootOnCursor) {
                    assertNull(input.execute(action(published, 1, "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 0)));
                    assertTrue(f.sent.isEmpty());
                }
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), input.execute(action(published, 2,
                        "inventory_items", rootOnCursor ? 1 : 0, NativeBundleAction.Kind.SECONDARY, rootOnCursor ? 0 : 2)));
                final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
                assertEquals(f.bundle.requestSlotInfo(3, 103), take.source());
                assertEquals(rootOnCursor ? f.player.requestSlotInfo(10, 0) : cursor.requestSlotInfo(0, 0), take.destination());
            }
        }
    }

    @Test
    void selectedPublishedCellExtractsItsSparsePhysicalSlotAndRejectionRestoresAllItems() {
        for (final boolean rootOnCursor : new boolean[]{false, true}) {
            try (var f = new Fixture()) {
                f.bundle.setItem(0, item(30031, 2, 100));
                f.bundle.setItem(3, item(30032, 5, 103));
                f.bundle.setItem(7, item(30031, 9, 107));
                final var cursor = f.inventory.getHudContainer();
                if (rootOnCursor) {
                    cursor.setItem(0, f.player.getItem(9));
                    f.player.setItem(9, BedrockItem.empty());
                }
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                final var action = new NativeBundleAction(published.menuId(), published.opening(), published.generation(),
                        published.revision(), 1, "inventory_items", rootOnCursor ? 1 : 0,
                        NativeBundleAction.Kind.SECONDARY, 2, 2);
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), input.execute(action));
                final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
                assertEquals(f.bundle.requestSlotInfo(3, 103), take.source());
                assertEquals(rootOnCursor ? f.player.requestSlotInfo(10, 0) : cursor.requestSlotInfo(0, 0), take.destination());
                assertTrue(f.bundle.getItem(3).isEmpty());
                assertEquals(item(30031, 9, 107), f.bundle.getItem(7));
                f.requests.handleResponse(rejected(f.sent.getFirst()));
                assertEquals(item(30031, 2, 100), f.bundle.getItem(0));
                assertEquals(item(30032, 5, 103), f.bundle.getItem(3));
                assertEquals(item(30031, 9, 107), f.bundle.getItem(7));
                assertTrue(rootOnCursor ? f.player.getItem(10).isEmpty() : cursor.getItem(0).isEmpty());
            }
        }
    }

    @Test
    void lastCellInFullBundleResolvesBeyondPhysicalSlots() {
        try (var f = new Fixture()) {
            for (int slot = 0; slot < 64; slot++) {
                f.bundle.setItem(slot, item(slot == 0 ? 30032 : 30031, 1, 100 + slot));
            }
            final var published = f.publication();
            final var input = NativeBundleInputSession.capture(f.user, published);
            assertNotNull(input);
            final var outcome = input.execute(new NativeBundleAction(published.menuId(), published.opening(), published.generation(),
                    published.revision(), 1, "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 65));
            assertNotNull(outcome);
            assertTrue(outcome.successful());
            final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(0, 100), take.source());
            assertEquals(30032, f.inventory.getHudContainer().getItem(0).identifier());
            assertEquals(1, f.inventory.getHudContainer().getItem(0).amount());
            assertEquals(63, Arrays.stream(f.bundle.getItems()).mapToInt(BedrockItem::amount).sum());
        }
    }

    @Test
    void selectedInputRejectsPaddingOverflowLabelsAndChangedPublishedBundles() {
        for (final int count : new int[]{3, 13}) {
            try (var f = new Fixture(12)) {
                for (int slot = 0; slot < count; slot++) {
                    f.bundle.setItem(slot, item(30031, 1, 100 + slot));
                }
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                for (final int cell : count == 3 ? new int[]{0, 4, 63} : new int[]{0, 2, 11, 12}) {
                    assertNull(input.execute(new NativeBundleAction(published.menuId(), published.opening(), published.generation(),
                            published.revision(), 1, "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 2, cell)));
                }
                assertTrue(f.sent.isEmpty());
                f.bundle.setItem(1, item(30032, 2, 999));
                assertNull(input.execute(new NativeBundleAction(published.menuId(), published.opening(), published.generation(),
                        published.revision(), 2, "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 3)));
                assertTrue(f.sent.isEmpty());
                assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            }
        }
    }

    @Test
    void dynamicChangesAndReplacementOwnersRetirePublishedInputWithoutChangingTheRootStack() {
        for (final int change : new int[]{0, 1, 2}) {
            try (var f = new Fixture()) {
                f.inventory.getHudContainer().setItem(0, item(30031, 5, 201));
                final var root = f.player.getItem(9).copy();
                final var published = f.publication();
                final var input = NativeBundleInputSession.capture(f.user, published);
                assertNotNull(input);
                assertTrue(input.current());
                switch (change) {
                    case 0 -> f.bundle.setItem(3, item(30032, 5, 103));
                    case 1 -> f.bundle.markServerUpdate();
                    case 2 -> f.dynamic.put(f.bundle.getFullContainerName(0), new BundleContainer(f.user, f.bundle.getFullContainerName(0)));
                    default -> throw new AssertionError();
                }
                assertEquals(root, f.player.getItem(9));
                assertFalse(input.current());
                assertNull(input.execute(action(published, 1, "inventory_items", 0, NativeBundleAction.Kind.PRIMARY, 2)));
                assertTrue(f.sent.isEmpty());
            }
        }
    }

    @Test
    void nestedContentChangesAndNewlyArrivingModelsInvalidateThePublishedSourceSnapshot() {
        try (var f = new Fixture()) {
            final var child = item(30030, 1, 88);
            child.setTag(new CompoundTag());
            child.tag().putInt("bundle_id", 43);
            f.bundle.setItem(0, child);
            final var nested = new BundleContainer(f.user, new FullContainerName(ContainerEnumName.DynamicContainer, 43));
            f.dynamic.put(nested.getFullContainerName(0), nested);
            final var input = NativeBundleInputSession.capture(f.user, f.publication());
            assertNotNull(input);
            assertTrue(input.current());
            nested.setItem(1, item(30031, 2, 301));
            assertFalse(input.current());
            f.dynamic.remove(f.bundle.getFullContainerName(0));
            final var absent = NativeBundleInputSession.capture(f.user, f.publication());
            assertNotNull(absent);
            assertTrue(absent.current());
            f.dynamic.put(f.bundle.getFullContainerName(0), f.bundle);
            assertFalse(absent.current());
        }
    }

    @Test
    void unpublishedCollectionsAndOldOpeningScopesCannotSelectInventoryItems() {
        try (var f = new Fixture()) {
            f.inventory.getHudContainer().setItem(0, item(30031, 5, 201));
            final var published = f.publication();
            final var input = NativeBundleInputSession.capture(f.user, published);
            assertNotNull(input);
            assertNull(input.execute(action(published, 1, "recipe_book", 0, NativeBundleAction.Kind.PRIMARY, 2)));
            assertNull(input.execute(action(published, 1, "inventory_items", 27, NativeBundleAction.Kind.PRIMARY, 2)));
            f.inventory.setCurrentContainerClosed(false);
            f.inventory.setCurrentContainer(f.player);
            assertFalse(input.current());
            assertNull(input.execute(action(published, 1, "inventory_items", 0, NativeBundleAction.Kind.PRIMARY, 2)));
            assertTrue(f.sent.isEmpty());
        }
    }

    @Test
    void bundleAndRecipeCommandsShareOneMonotonicRequestSequence() throws Exception {
        try (var f = new Fixture()) {
            f.inventory.getHudContainer().setItem(0, item(30031, 5, 201));
            final var published = f.publication();
            final var state = f.state(published);
            final var first = action(published, 1, "inventory_items", 0, NativeBundleAction.Kind.PRIMARY, 2);
            assertEquals(new NativeBundleActionSession.Outcome(true, 1), state.handleBundleAction(first));
            f.requests.handleResponse(rejected(f.sent.getFirst()));
            assertNull(state.handleBundleAction(first));
            assertFalse(state.handleAction(new NativePlayerInventoryAction(published.menuId(), published.opening(), published.generation(),
                    published.revision(), 1, NativePlayerInventoryAction.Kind.SEARCH, -1, "stale", null)));
            assertEquals(1, f.sent.size());
            assertEquals(new NativeBundleActionSession.Outcome(true, 1), state.handleBundleAction(action(published, 2, "inventory_items", 0, NativeBundleAction.Kind.PRIMARY, 2)));
            assertEquals(2, f.sent.size());
        }
    }

    @Test
    void operationRepliesKeepFailedInsertionAudibleButStaleInputAndFailedExtractionSilent() throws Exception {
        for (final var kind : NativeBundleAction.Kind.values()) {
            for (final boolean successful : new boolean[]{false, true}) {
                try (var f = new Fixture()) {
                    if (kind == NativeBundleAction.Kind.PRIMARY) {
                        f.inventory.getHudContainer().setItem(0, item(30031, 5, 201));
                        if (!successful) {
                            when(f.items.nativeStoragePolicy(any())).thenReturn(NativeStoragePolicy.bind(
                                    new ItemStoragePolicy(64, true, List.of(), List.of(Map.of("name", "test:stone"))), f.context, null));
                        }
                    } else if (successful) {
                        f.bundle.setItem(3, item(30031, 5, 103));
                    }
                    final var published = f.publication();
                    final var state = f.state(published);
                    final var command = action(published, 1, "inventory_items", 0, kind, 2);
                    final var outcome = state.handleBundleAction(command);
                    assertNotNull(outcome);
                    final var reply = NativeBundleResult.reply(command, 12, outcome.successful());
                    assertEquals(successful, reply.result().accepted());
                    assertEquals(kind == NativeBundleAction.Kind.PRIMARY
                            ? successful ? "bundle.insert" : "bundle.insert_fail" : successful ? "bundle.remove_one" : "", reply.sound().event());
                    assertEquals(new NativePlayerInventoryResult(7, published.generation(), 1, 12, successful), reply.result());
                    assertNull(state.handleBundleAction(command));
                    final var stale = NativeBundleResult.reply(command, 12, null);
                    assertFalse(stale.result().accepted());
                    assertEquals(NativeBundleResult.Sound.NONE, stale.sound());
                }
            }
        }
    }

    @Test
    void defaultExtractionUsesLastPhysicalCellAndKeepsTakeForPartialCursorMerge() {
        try (var f = new Fixture()) {
            f.bundle.setItem(0, item(30031, 2, 100));
            f.bundle.setItem(3, item(30032, 5, 103));
            final var cursor = f.inventory.getHudContainer();
            cursor.setItem(0, item(30032, 62, 200));
            assertEquals(new NativeBundleActionSession.Outcome(true, 1), f.session().extractLast(cursor, 0, 0));
            final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
            assertEquals(2, take.count());
            assertEquals(f.bundle.requestSlotInfo(3, 103), take.source());
            assertEquals(cursor.requestSlotInfo(0, 200), take.destination());
            assertEquals(item(30031, 2, 100), f.bundle.getItem(0));
            assertEquals(item(30032, 3, -3), f.bundle.getItem(3));
            f.requests.handleResponse(f.response(0, f.info(f.bundle, slot(3, 3, 303)), f.info(cursor, slot(0, 64, 304))));
            assertEquals(item(30032, 3, 303), f.bundle.getItem(3));
            assertEquals(item(30032, 64, 304), cursor.getItem(0));
            assertFalse(f.requests.hasPending());
            assertEquals(new NativeBundleActionSession.Outcome(false, 0), f.session().extractLast(cursor, 0, 0));
            assertEquals(1, f.sent.size());
        }
    }

    @Test
    void insertionChainsPreparationAndSwapIdsAndReconcilesOutOfOrderResponses() {
        try (var f = new Fixture()) {
            f.bundle.setItem(0, item(30031, 2, 100));
            f.bundle.setItem(2, item(30031, 3, 102));
            f.bundle.setItem(3, item(30032, 1, 103));
            f.player.setItem(10, item(30031, 4, 201));
            assertEquals(new NativeBundleActionSession.Outcome(true, 4), f.session().insert(f.player, 10, null, 7));
            assertEquals(List.of(-3, -5, -7, -9), f.sent.stream().map(ItemStackRequestInfo::requestId).toList());
            final var merge = (ItemStackRequestAction.PlaceAction) f.sent.get(0).actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(2, 102), merge.source());
            assertEquals(f.bundle.requestSlotInfo(0, 100), merge.destination());
            final var compact = (ItemStackRequestAction.PlaceAction) f.sent.get(1).actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(3, 103), compact.source());
            assertEquals(f.bundle.requestSlotInfo(1, 0), compact.destination());
            final var insert = (ItemStackRequestAction.TakeAction) f.sent.get(2).actions().getFirst();
            assertEquals(f.player.requestSlotInfo(10, 201), insert.source());
            assertEquals(f.bundle.requestSlotInfo(0, -3), insert.destination());
            final var swap = (ItemStackRequestAction.SwapAction) f.sent.get(3).actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(0, -7), swap.source());
            assertEquals(f.bundle.requestSlotInfo(1, -5), swap.destination());
            assertEquals(-9, f.bundle.getItem(1).netId());
            assertEquals(-7, f.player.getItem(10).netId());

            f.requests.handleResponse(f.response(3, f.info(f.bundle, slot(0, 1, 304), slot(1, 9, 305))));
            f.requests.handleResponse(f.response(2, f.info(f.bundle, slot(0, 9, 303)), f.info(f.player, slot(10, 0, 0))));
            f.requests.handleResponse(f.response(1, f.info(f.bundle, slot(1, 1, 302), slot(3, 0, 0))));
            assertTrue(f.requests.hasPending());
            f.requests.handleResponse(f.response(0, f.info(f.bundle, slot(0, 5, 301), slot(2, 0, 0))));
            assertFalse(f.requests.hasPending());
            assertEquals(item(30032, 1, 304), f.bundle.getItem(0));
            assertEquals(item(30031, 9, 305), f.bundle.getItem(1));
            assertTrue(f.player.getItem(10).isEmpty());
            assertEquals(42, f.player.getItem(9).tag().getInt("bundle_id"));
        }
    }

    @Test
    void extractionUsesPhysicalCellsAndChainsTheEmptiedSlotBeforeRejectionRestoresBothOwners() {
        try (var f = new Fixture()) {
            f.bundle.setItem(2, item(30031, 5, 102));
            f.bundle.setItem(3, item(30032, 4, 103));
            final var before = Arrays.stream(f.bundle.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
            final var cursor = f.inventory.getHudContainer();
            assertEquals(new NativeBundleActionSession.Outcome(true, 2), f.session().extract(cursor, 0, 2, 0));
            final var take = (ItemStackRequestAction.TakeAction) f.sent.getFirst().actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(2, 102), take.source());
            assertEquals(cursor.requestSlotInfo(0, 0), take.destination());
            final var compact = (ItemStackRequestAction.TakeAction) f.sent.getLast().actions().getFirst();
            assertEquals(f.bundle.requestSlotInfo(3, 103), compact.source());
            assertEquals(f.bundle.requestSlotInfo(2, -3), compact.destination());
            assertTrue(f.bundle.getItem(1).isEmpty());
            assertEquals(-5, f.bundle.getItem(3).netId());
            assertEquals(item(30031, 5, -3), cursor.getItem(0));
            for (final var request : f.sent.reversed()) {
                f.requests.handleResponse(rejected(request));
            }
            assertFalse(f.requests.hasPending());
            assertArrayEquals(before, f.bundle.getItems());
            assertTrue(cursor.getItem(0).isEmpty());
        }
    }

    @Test
    void extractionDoesNotRequireStorageWeightMetadata() {
        try (var f = new Fixture()) {
            final var definitions = mock(ItemRegistry.class);
            when(definitions.storageProperties(any())).thenReturn(new ItemStorageProperties(true, null, null, 64));
            when(f.items.getItemRegistry()).thenReturn(definitions);
            f.bundle.setItem(2, item(30031, 5, 102));
            assertEquals(new NativeBundleActionSession.Outcome(true, 1), f.session().extract(f.inventory.getHudContainer(), 0, 2, 0));
            assertEquals(item(30031, 5, -3), f.inventory.getHudContainer().getItem(0));
            assertInstanceOf(ItemStackRequestAction.TakeAction.class, f.sent.getFirst().actions().getFirst());
        }
    }

    @Test
    void rejectedIncomingItemStillSubmitsItsNativePreparationRequest() {
        try (var f = new Fixture()) {
            when(f.items.nativeStoragePolicy(any())).thenReturn(NativeStoragePolicy.bind(
                    new ItemStoragePolicy(64, true, List.of(), List.of(Map.of("name", "test:stone"))), f.context, null));
            f.bundle.setItem(2, item(30032, 3, 102));
            f.player.setItem(10, item(30031, 4, 201));
            assertEquals(new NativeBundleActionSession.Outcome(false, 1), f.session().insert(f.player, 10, null, 0));
            assertEquals(item(30032, 3, -3), f.bundle.getItem(0));
            assertEquals(item(30031, 4, 201), f.player.getItem(10));
            assertInstanceOf(ItemStackRequestAction.PlaceAction.class, f.sent.getFirst().actions().getFirst());
            f.requests.handleResponse(rejected(f.sent.getFirst()));
            assertTrue(f.bundle.getItem(0).isEmpty());
            assertEquals(item(30032, 3, 102), f.bundle.getItem(2));
        }
    }

    @Test
    void failedSubmissionRestoresTheCompletePhysicalPlanAndClearsPendingOwnership() {
        try (var f = new Fixture()) {
            f.bundle.setItem(2, item(30031, 5, 102));
            f.bundle.setItem(3, item(30032, 4, 103));
            final var before = Arrays.stream(f.bundle.getItems()).map(BedrockItem::copy).toArray(BedrockItem[]::new);
            final var error = new IllegalStateException("submission failed");
            f.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenThrow(error);
            assertSame(error, assertThrows(IllegalStateException.class,
                    () -> f.session().extract(f.inventory.getHudContainer(), 0, 2, 0)));
            assertArrayEquals(before, f.bundle.getItems());
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            assertFalse(f.requests.hasPending());
            assertFalse(f.requests.isPredictingClick());
            assertTrue(f.requests.canStartRecipePlacement());
        }
    }

    @Test
    void unavailableStorageFiltersCannotFallBackToJavaAdmissionOrSubmitPreparation() {
        try (var f = new Fixture()) {
            when(f.items.nativeStoragePolicy(any())).thenReturn(null);
            f.bundle.setItem(2, item(30032, 3, 102));
            f.player.setItem(10, item(30031, 4, 201));
            assertNull(f.session().insert(f.player, 10, null, 0));
            assertTrue(f.bundle.getItem(0).isEmpty());
            assertEquals(item(30032, 3, 102), f.bundle.getItem(2));
            assertEquals(item(30031, 4, 201), f.player.getItem(10));
            assertTrue(f.sent.isEmpty());
            assertFalse(f.requests.hasPending());
        }
    }

    @Test
    void submissionFailurePreservesNewerAuthoritativeDynamicContents() {
        try (var f = new Fixture()) {
            f.bundle.setItem(2, item(30031, 5, 102));
            f.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(call -> {
                f.bundle.setItem(2, item(30032, 7, 700));
                f.bundle.markServerUpdate();
                throw new IllegalStateException("submission failed");
            });
            assertThrows(IllegalStateException.class, () -> f.session().extract(f.inventory.getHudContainer(), 0, 2, 0));
            assertEquals(item(30032, 7, 700), f.bundle.getItem(2));
            assertTrue(f.inventory.getHudContainer().getItem(0).isEmpty());
            assertFalse(f.requests.hasPending());
            assertFalse(f.requests.isPredictingClick());
        }
    }

    @Test
    void submissionFailureAfterReopeningPreservesTheNewCraftingGrid() {
        try (var f = new Fixture()) {
            f.bundle.setItem(2, item(30031, 5, 102));
            final var hud = f.inventory.getHudContainer();
            f.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(f.user), any())).thenAnswer(call -> {
                f.inventory.setCurrentContainerClosed(false);
                f.inventory.setCurrentContainer(f.player);
                hud.setItem(28, item(30032, 7, 700));
                throw new IllegalStateException("submission failed");
            });
            assertThrows(IllegalStateException.class, () -> f.session().extract(hud, 28, 2, 0));
            assertEquals(item(30032, 7, 700), hud.getItem(28));
            assertEquals(item(30031, 5, 102), f.bundle.getItem(2));
            assertFalse(f.requests.hasPending());
            assertFalse(f.requests.isPredictingClick());
        }
    }

    @Test
    void lateAcceptedAndRejectedResponsesCannotOverwriteReplacementDynamicOwners() {
        for (final boolean accepted : new boolean[]{false, true}) {
            try (var f = new Fixture()) {
                f.bundle.setItem(2, item(30031, 5, 102));
                assertEquals(new NativeBundleActionSession.Outcome(true, 1), f.session().extract(f.inventory.getHudContainer(), 0, 2, 0));
                final var replacement = new BundleContainer(f.user, f.bundle.getFullContainerName(0));
                replacement.setItem(2, item(30032, 7, 999));
                f.dynamic.put(replacement.getFullContainerName(0), replacement);
                f.requests.handleResponse(accepted ? f.response(0, f.info(replacement, slot(2, 0, 0))) : rejected(f.sent.getFirst()));
                assertEquals(item(30032, 7, 999), replacement.getItem(2));
                assertFalse(f.requests.hasPending());
            }
        }
    }

    @Test
    void retiredOpeningChangedRootAndUnconfirmedStacksCannotAllocateRequests() {
        try (var f = new Fixture()) {
            final var session = f.session();
            f.player.setItem(10, item(30031, 5, -11));
            assertNull(session.insert(f.player, 10, null, 0));
            f.player.setItem(10, item(30031, 5, 201));
            f.player.getItem(9).tag().putInt("bundle_id", 43);
            assertNull(session.insert(f.player, 10, null, 0));
            f.player.getItem(9).tag().putInt("bundle_id", 42);
            f.inventory.setCurrentContainerClosed(false);
            f.inventory.setCurrentContainer(f.player);
            assertNull(session.insert(f.player, 10, null, 0));
            assertTrue(f.sent.isEmpty());
            assertFalse(f.requests.hasPending());
            assertEquals(-3, f.requests.nextRequestId());
        }
    }

    @Test
    void authoritativeChangeDuringPlanningIsPreservedWithoutSubmittingPrediction() {
        try (var f = new Fixture()) {
            f.bundle.setItem(0, item(30031, 2, 100));
            f.player.setItem(10, item(30031, 4, 201));
            doAnswer(call -> {
                f.player.setItem(10, item(30031, 9, 700));
                f.player.markServerUpdate();
                return true;
            }).when(f.items).canMerge(any(), any());
            assertNull(f.session().insert(f.player, 10, null, 0));
            assertEquals(item(30031, 9, 700), f.player.getItem(10));
            assertEquals(item(30031, 2, 100), f.bundle.getItem(0));
            assertTrue(f.sent.isEmpty());
            assertFalse(f.requests.hasPending());
        }
    }

    private static ItemStackResponseSlotInfo slot(final int slot, final int amount, final int id) {
        return new ItemStackResponseSlotInfo((byte) slot, (byte) slot, (byte) amount, id, "", null, 0);
    }

    private static NativeBundleAction action(final NativePlayerInventoryMessage message, final long request, final String collection,
                                              final int index, final NativeBundleAction.Kind kind, final int tooltipMode) {
        return new NativeBundleAction(message.menuId(), message.opening(), message.generation(), message.revision(), request, collection, index, kind, tooltipMode);
    }

    private static ItemStackResponseInfo rejected(final ItemStackRequestInfo request) {
        return new ItemStackResponseInfo(ItemStackNetResult.Error, request.requestId(), List.of());
    }

    private static BedrockItem item(final int type, final int amount, final int id) {
        final var item = new BedrockItem(type, (short) 0, (byte) amount);
        item.setNetId(id);
        return item;
    }

    private static final class Fixture implements AutoCloseable {
        private final UserConnection user = mock(UserConnection.class);
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final Map<FullContainerName, BundleContainer> dynamic = new HashMap<>();
        private final MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class);
        private final MockedStatic<ViaBedrock> viaBedrock = mockStatic(ViaBedrock.class);
        private final ItemRewriter items = mock(ItemRewriter.class);
        private final InventoryTracker inventory;
        private final InventoryRequestTracker requests;
        private final InventoryContainer player;
        private final BundleContainer bundle;
        private final NativeRecipeRegistry context;
        private final List<ItemStackRequestInfo> sent = new ArrayList<>();

        private Fixture() {
            this(64);
        }

        private Fixture(final int viewableSlots) {
            when(this.user.get(any())).thenAnswer(call -> this.storage.computeIfAbsent(call.getArgument(0), key -> mock(key)));
            final var platform = mock(ViaBedrockPlatform.class);
            when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
            this.viaBedrock.when(ViaBedrock::getPlatform).thenReturn(platform);
            this.inventory = new InventoryTracker(this.user) {
                @Override
                public BundleContainer getDynamicContainer(final FullContainerName name) {
                    return Fixture.this.dynamic.get(name);
                }

                @Override
                public Container getContainerFromName(final FullContainerName name, final int slot) {
                    return name.name() == ContainerEnumName.DynamicContainer ? Fixture.this.dynamic.get(name) : super.getContainerFromName(name, slot);
                }
            };
            this.requests = new InventoryRequestTracker(this.user);
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.storage.put(ItemRewriter.class, this.items);
            when(this.user.get(GameSessionStorage.class).isInventoryServerAuthoritative()).thenReturn(true);
            this.player = this.inventory.getInventoryContainer();
            this.inventory.setCurrentContainer(this.player);
            final var components = new CompoundTag();
            final var policy = new CompoundTag();
            policy.putInt("max_slots", 64);
            policy.putByte("allow_nested_storage_items", (byte) 1);
            policy.put("allowed_items", new ListTag<>(CompoundTag.class));
            policy.put("banned_items", new ListTag<>(CompoundTag.class));
            components.put("minecraft:storage_item", policy);
            for (final var field : Map.of("minecraft:storage_weight_modifier", "weight_in_storage_item",
                    "minecraft:storage_weight_limit", "max_weight_limit", "minecraft:bundle_interaction", "num_viewable_slots").entrySet()) {
                final var value = new CompoundTag();
                value.putInt(field.getValue(), field.getValue().equals("weight_in_storage_item") ? 4 : field.getValue().equals("num_viewable_slots") ? viewableSlots : 64);
                components.put(field.getKey(), value);
            }
            final var data = new CompoundTag();
            data.put("components", components);
            final var registry = new ItemRegistry(new ItemEntry[]{new ItemEntry("test:bundle", 30030, true, ItemVersion.DataDriven, data),
                new ItemEntry("test:stone", 30031, true, ItemVersion.DataDriven, new CompoundTag()),
                new ItemEntry("test:other", 30032, true, ItemVersion.DataDriven, new CompoundTag())});
            this.context = new NativeRecipeRegistry(registry, mock(BlockStateRewriter.class));
            when(this.items.getItemRegistry()).thenReturn(registry);
            when(this.items.maxStackSize(any())).thenReturn(64);
            when(this.items.nativeStoragePolicy(any())).thenAnswer(call -> registry.storagePolicy(call.getArgument(0), this.context, null));
            when(this.items.recipeDescriptor(any())).thenAnswer(call -> registry.recipeDescriptor(call.getArgument(0), null));
            when(this.items.canMerge(any(), any())).thenAnswer(call -> ((BedrockItem) call.getArgument(0)).identifier()
                    == ((BedrockItem) call.getArgument(1)).identifier());
            final var root = item(30030, 1, 99);
            root.setTag(new CompoundTag());
            root.tag().putInt("bundle_id", 42);
            this.player.setItem(9, root);
            this.bundle = new BundleContainer(this.user, new FullContainerName(ContainerEnumName.DynamicContainer, 42));
            this.dynamic.put(this.bundle.getFullContainerName(0), this.bundle);
            this.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any())).thenAnswer(call -> {
                this.sent.addAll(List.of((ItemStackRequestInfo[]) call.getArgument(1)));
                return null;
            });
        }

        private NativeCookingUiState cookingState() {
            return this.cookingState(CookingUi.Family.FURNACE);
        }

        private NativeCookingUiState cookingState(final CookingUi.Family family) {
            final var info = mock(ProtocolInfo.class);
            when(info.getClientState()).thenReturn(State.PLAY);
            when(this.user.getProtocolInfo()).thenReturn(info);
            final var channels = new ChannelStorage();
            channels.addChannels(List.of(NativeCookingMessage.CHANNEL, NativeCookingProgress.CHANNEL,
                    NativeCookingActionResult.CHANNEL, NativeCookingBundleResult.CHANNEL, NativeCookingQueryResult.CHANNEL));
            this.storage.put(ChannelStorage.class, channels);
            this.storage.put(ResourcePackStorage.class, UiTestPrograms.confirmed(new ResourcePackStorage(List.of())));
            this.storage.put(InventoryOptionsStorage.class, new InventoryOptionsStorage());
            this.storage.put(CraftingDataTracker.class, new CraftingDataTracker(this.user));
            this.inventory.setCurrentContainerClosed(false);
            final var station = switch (family) {
                case FURNACE -> new FurnaceContainer(this.user, (byte) 5, null, null);
                case SMOKER -> new SmokerContainer(this.user, (byte) 5, null, null);
                case BLAST_FURNACE -> new BlastFurnaceContainer(this.user, (byte) 5, null, null);
            };
            this.inventory.setCurrentContainer(station);
            station.markServerUpdate();
            final var state = new NativeCookingUiState(this.user);
            this.storage.put(NativeCookingUiState.class, state);
            return state;
        }

        private NativePlayerRecipeState state(final NativePlayerInventoryMessage published) throws Exception {
            final var state = spy(new NativePlayerRecipeState(this.user));
            doNothing().when(state).tick();
            doReturn(true).when(state).actionsEnabled();
            doReturn(published).when(state).publication();
            when(this.user.get(PlayerInventoryScreenTracker.class).acknowledgedContainer(published.opening())).thenReturn(this.player);
            for (final var field : Map.of("context", mock(PlayerRecipeContext.class), "opening", published.opening(),
                    "bundleInputs", NativeBundleInputSession.capture(this.user, published)).entrySet()) {
                final var target = NativePlayerRecipeState.class.getDeclaredField(field.getKey());
                target.setAccessible(true);
                target.set(state, field.getValue());
            }
            return state;
        }

        private NativeBundleActionSession session() {
            final var session = NativeBundleActionSession.create(this.user, this.player, 9);
            assertNotNull(session);
            return session;
        }

        private NativePlayerInventoryMessage publication() {
            final var message = mock(NativePlayerInventoryMessage.class);
            when(message.menuId()).thenReturn(Byte.toUnsignedInt(this.inventory.getCurrentContainer().javaContainerId()));
            when(message.opening()).thenReturn(7L);
            when(message.generation()).thenReturn(this.inventory.currentContainerGeneration());
            when(message.revision()).thenReturn(11L);
            return message;
        }

        private ItemStackResponseContainerInfo info(final Container owner, final ItemStackResponseSlotInfo... slots) {
            return new ItemStackResponseContainerInfo(owner.getFullContainerName(Byte.toUnsignedInt(slots[0].slot())), List.of(slots));
        }

        private ItemStackResponseInfo response(final int index, final ItemStackResponseContainerInfo... containers) {
            return new ItemStackResponseInfo(ItemStackNetResult.Success, this.sent.get(index).requestId(), List.of(containers));
        }

        @Override
        public void close() {
            this.packets.close();
            this.viaBedrock.close();
        }
    }

}
