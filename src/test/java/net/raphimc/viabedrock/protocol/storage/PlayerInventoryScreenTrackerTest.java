/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenClose;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenRequest;
import net.raphimc.viabedrock.api.model.PlayerInventoryScreenReady;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerInventoryScreenTrackerTest {

    @Test
    void aNewOpeningCannotDiscardTheDragRetainedByThePreviousClose() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.acknowledge();
            final var owner = f.inventory.getCurrentContainer();
            doReturn(true).when(owner).hasIncrementalDrag();
            final var visited = new ArrayList<Integer>();
            assertTrue(f.requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {
                @Override
                public Container container() {
                    return owner;
                }

                @Override
                public boolean apply() {
                    visited.add(1);
                    return true;
                }
            }));
            f.request(1, false);
            assertTrue(f.requests.isWaitingForDragClose());
            f.request(2, true);
            assertEquals(List.of(2L), f.closedScreens());
            assertEquals(1, f.opens());
            assertTrue(visited.isEmpty());
            f.requests.drainQueuedInteractions();
            assertEquals(List.of(1), visited);
            assertFalse(f.requests.isWaitingForDragClose());
            assertSame(owner, f.inventory.getPendingCloseContainer());
            f.inventory.setCurrentContainerClosed(false);
            assertEquals(1, f.opens());
            f.request(3, true);
            assertEquals(2, f.opens());
        }
    }

    @Test
    void deferredScreenBecomesReadyOnlyAfterItsNativeAcknowledgement() throws Exception {
        try (var f = new Fixture()) {
            f.user.get(ChannelStorage.class).addChannels(List.of(PlayerInventoryScreenReady.CHANNEL));
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            assertTrue(f.readyScreens().isEmpty());
            assertEquals(1, f.opens());
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            assertEquals(1, f.opens());
            f.now += TimeUnit.MILLISECONDS.toNanos(200);
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            assertEquals(2, f.opens());
            assertTrue(f.readyScreens().isEmpty());
            f.acknowledge();
            assertEquals(List.of(1L), f.readyScreens());
            f.screens.tick(System.nanoTime());
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            assertEquals(List.of(1L), f.readyScreens());
        }
    }

    @Test
    void deferredScreenWaitsForTheFirstNativePresentationBeforeItBecomesReady() throws Exception {
        try (var f = new Fixture()) {
            f.user.get(ChannelStorage.class).addChannels(List.of(PlayerInventoryScreenReady.CHANNEL));
            final var presentation = mock(NativePlayerRecipeState.class);
            when(presentation.awaitsPublication(1)).thenReturn(true);
            f.storage.put(NativePlayerRecipeState.class, presentation);
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            f.acknowledge();
            f.screens.tick(System.nanoTime());
            // The Java inventory would otherwise show until the native collections settle.
            assertTrue(f.readyScreens().isEmpty());
            f.screens.presentationSettled(2);
            assertTrue(f.readyScreens().isEmpty());
            when(presentation.awaitsPublication(1)).thenReturn(false);
            f.screens.presentationSettled(1);
            assertEquals(List.of(1L), f.readyScreens());
        }
    }

    @Test
    void cancelledDeferredScreenNeverBecomesReadyOnLateAcknowledgement() throws Exception {
        try (var f = new Fixture()) {
            f.user.get(ChannelStorage.class).addChannels(List.of(PlayerInventoryScreenReady.CHANNEL));
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            f.screens.request(new PlayerInventoryScreenRequest(1, false), true);
            f.acknowledge();
            assertTrue(f.readyScreens().isEmpty());
            assertNotNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void oldClientsNeverReceiveReadyMessagesAndCannotRequestDeferredAdmission() throws Exception {
        try (var f = new Fixture()) {
            f.screens.request(new PlayerInventoryScreenRequest(1, true), true);
            assertEquals(0, f.opens());
            f.request(1, true);
            f.acknowledge();
            assertEquals(1, f.opens());
            assertTrue(f.readyScreens().isEmpty());
        }
    }

    @Test
    void anEarlyCloseLetsTheNextOpeningClaimTheFirstAnswer() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.request(1, false);
            f.request(2, true);
            assertEquals(2, f.opens());
            f.acknowledge();
            f.request(1, false);
            assertTrue(f.screens.acceptsClicks());
            assertNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void requiresFreshPlayerOpenAfterThePreviousCloseAcknowledgement() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.acknowledge();
            final long oldGeneration = f.inventory.currentContainerGeneration();
            f.request(1, true);
            assertEquals(1, f.opens());
            f.request(1, false);
            f.request(2, true);
            assertEquals(List.of(2L), f.closedScreens());
            assertEquals(1, f.opens());
            f.inventory.setCurrentContainerClosed(false);
            assertEquals(1, f.opens());
            f.request(3, true);
            assertEquals(2, f.opens());
            f.acknowledge();
            assertTrue(f.inventory.currentContainerGeneration() > oldGeneration);
        }
    }

    @Test
    void workbenchCloseWaitRejectsPlayerOpenWithoutQueuingItForTheAcknowledgement() throws Exception {
        try (var f = new Fixture()) {
            final var workbench = mock(Container.class);
            when(workbench.type()).thenReturn(ContainerType.WORKBENCH);
            f.inventory.setCurrentContainer(workbench);
            f.inventory.markPendingClose(workbench);
            f.request(1, true);
            assertEquals(List.of(1L), f.closedScreens());
            assertEquals(0, f.opens());
            assertFalse(f.screens.acceptsClicks());
            f.inventory.setCurrentContainerClosed(false);
            assertEquals(0, f.opens());
            f.request(2, true);
            assertEquals(1, f.opens());
            f.acknowledge();
            assertTrue(f.screens.acceptsClicks());
        }
    }

    @Test
    void aNewerOpeningSendsItsOwnOpenWhileAnEarlierOneIsUnanswered() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.screens.tick(System.nanoTime() + TimeUnit.SECONDS.toNanos(6));
            assertEquals(List.of(1L), f.closedScreens());
            f.request(2, true);
            assertEquals(2, f.opens());
            // The first answer cannot be told apart, so it opens the newer screen.
            f.acknowledge();
            assertTrue(f.screens.acceptsClicks());
        }
    }

    @Test
    void inventoryKeyWithinTheNativeIntervalAfterAnOpenSendsNothing() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.screens.tick(System.nanoTime() + TimeUnit.SECONDS.toNanos(6));
            // The next key press comes 199 ms after the open.
            f.now -= TimeUnit.MILLISECONDS.toNanos(51);
            f.request(2, true);
            assertEquals(List.of(1L, 2L), f.closedScreens());
            assertEquals(1, f.opens());
            f.request(3, true);
            assertEquals(2, f.opens());
        }
    }

    @Test
    void anIgnoredOpenStopsBlockingLaterScreensAfterTheRecoveryBound() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.screens.tick(System.nanoTime() + TimeUnit.SECONDS.toNanos(11));
            assertEquals(List.of(1L), f.closedScreens());
            assertFalse(f.requests.isWaitingForInventoryOpen());
            f.request(2, true);
            assertEquals(2, f.opens());
            f.acknowledge();
            assertTrue(f.screens.acceptsClicks());
        }
    }

    @Test
    void lateAnswerAfterTheRecoveryBoundClosesAsTemporaryInventory() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.screens.tick(System.nanoTime() + TimeUnit.SECONDS.toNanos(11));
            f.acknowledge();
            assertFalse(f.screens.acceptsClicks());
            assertNull(f.inventory.getCurrentContainer());
            assertNotNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void adoptsAnExistingTemporaryInventoryWithoutSendingAnotherOpen() throws Exception {
        try (var f = new Fixture()) {
            f.inventory.setCurrentContainer(f.newInventory());
            f.requests.openPlayerInventoryTemporarily();
            f.request(1, true);
            assertEquals(0, f.opens());
            assertTrue(f.screens.acceptsClicks());
            f.requests.handleInventoryOpen(f.inventory.getCurrentContainer());
            assertNotNull(f.inventory.getCurrentContainer());
            f.request(1, false);
            assertNotNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void serverCloseTargetsOnlyTheOwningClientOpening() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.acknowledge();
            f.inventory.setCurrentContainerClosed(true);
            assertEquals(List.of(1L), f.closedScreens());
            assertFalse(f.screens.ownsClose());
            f.request(2, true);
            f.acknowledge();
            f.request(1, false);
            assertTrue(f.screens.acceptsClicks());
        }
    }

    @Test
    void anUnrelatedNativeMenuRejectsThePlayerScreenWithoutClosingTheMenu() throws Exception {
        try (var f = new Fixture()) {
            final var chest = mock(Container.class);
            when(chest.type()).thenReturn(ContainerType.CONTAINER);
            f.inventory.setCurrentContainer(chest);
            f.request(1, true);
            assertEquals(List.of(1L), f.closedScreens());
            assertSame(chest, f.inventory.getCurrentContainer());
            assertEquals(0, f.opens());
        }
    }

    @Test
    void retainsTheNativeWaitAcrossScreenRetirementAndRunsLaterGlobalActions() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.request(1, false);
            assertTrue(f.requests.isWaitingForInventoryOpen());
            assertFalse(f.requests.beginInventoryOpen());
            final var applied = new ArrayList<Integer>();
            assertTrue(f.requests.queueInteraction(new InventoryRequestTracker.QueuedInteraction() {

                @Override
                public Container container() {
                    return f.inventory.getInventoryContainer();
                }

                @Override
                public boolean isScreenInteraction() {
                    return false;
                }

                @Override
                public boolean isValid(final InventoryTracker tracker) {
                    return tracker.getCurrentContainer() instanceof InventoryContainer;
                }

                @Override
                public boolean apply() {
                    applied.add(1);
                    return true;
                }
            }));
            f.acknowledge();
            assertEquals(List.of(1), applied);
            assertEquals(1, f.opens());
            assertNotNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void formReplacementUsesOnlyTheCorrelatedPlayerCloseWhileAnActionIsPending() throws Exception {
        try (var f = new Fixture()) {
            f.request(1, true);
            f.acknowledge();
            doReturn(true).when(f.requests).hasPending();
            f.inventory.closeContainerForForm();
            assertEquals(List.of(1L), f.closedScreens());
            assertNotNull(f.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void reconfigurationRetiresTheScreenWithoutSendingPlayPayloadsDuringConfiguration() throws Exception {
        try (var f = new Fixture()) {
            f.screens.refreshCapability();
            f.request(1, true);
            assertEquals(2, f.sent.size());
            when(f.user.getProtocolInfo().getClientState()).thenReturn(State.CONFIGURATION);
            f.screens.refreshCapability();
            assertEquals(2, f.sent.size());
            assertTrue(f.screens.hasPendingOpen());
            assertFalse(f.screens.acceptsClicks());
            when(f.user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
            f.screens.refreshCapability();
            f.request(2, true);
            assertEquals(2, f.opens());
            f.acknowledge();
            assertTrue(f.screens.acceptsClicks());
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final UserConnection user = mock(UserConnection.class, RETURNS_DEEP_STUBS);
        private final InventoryTracker inventory;
        private final InventoryRequestTracker requests;
        private final PlayerInventoryScreenTracker screens;
        private final List<PacketWrapper> sent = new ArrayList<>();
        private final MockedStatic<PacketWrapper> packets = mockStatic(PacketWrapper.class);
        private long now = System.nanoTime();

        private Fixture() throws Exception {
            when(this.user.get(any())).thenAnswer(call -> this.storage.get(call.getArgument(0)));
            when(this.user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
            final var channels = new ChannelStorage();
            channels.addChannels(List.of(PlayerInventoryScreenClose.CHANNEL));
            this.storage.put(ChannelStorage.class, channels);
            this.inventory = new InventoryTracker(this.user);
            this.requests = spy(new InventoryRequestTracker(this.user));
            this.screens = new PlayerInventoryScreenTracker(this.user, () -> this.now);
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(InventoryRequestTracker.class, this.requests);
            this.storage.put(PlayerInventoryScreenTracker.class, this.screens);
            final var entities = mock(EntityTracker.class);
            final var player = mock(ClientPlayerEntity.class);
            when(player.runtimeId()).thenReturn(101L);
            when(entities.getClientPlayer()).thenReturn(player);
            this.storage.put(EntityTracker.class, entities);
            this.packets.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(call -> {
                final var packet = spy(new PacketWrapperImpl(call.getArgument(0, PacketType.class), null, this.user));
                doAnswer(send -> {
                    this.sent.add(packet);
                    return null;
                }).when(packet).send(BedrockProtocol.class);
                doAnswer(send -> {
                    this.sent.add(packet);
                    return null;
                }).when(packet).sendToServer(BedrockProtocol.class);
                return packet;
            });
        }

        private void request(final long opening, final boolean open) {
            // Each key press comes after the native 200 ms inventory key interval unless a test says otherwise.
            this.now += TimeUnit.MILLISECONDS.toNanos(250);
            this.screens.request(new PlayerInventoryScreenRequest(opening, open));
        }

        private InventoryContainer newInventory() {
            return spy(new InventoryContainer(this.user, (byte) 0, null, this.inventory.getInventoryContainer()));
        }

        private void acknowledge() {
            final var inventory = this.newInventory();
            this.inventory.setCurrentContainer(inventory);
            this.screens.opened();
            this.requests.handleInventoryOpen(inventory);
        }

        private long opens() {
            return this.sent.stream().filter(p -> p.getPacketType() == ServerboundBedrockPackets.INTERACT).count();
        }

        private List<Long> readyScreens() {
            return this.sent.stream().filter(p -> p.getPacketType() != ServerboundBedrockPackets.INTERACT
                            && p.getPacketType() != ServerboundBedrockPackets.CONTAINER_CLOSE
                            && PlayerInventoryScreenReady.CHANNEL.equals(p.get(Types.STRING, 0)))
                    .map(p -> p.get(PlayerInventoryScreenReady.TYPE, 0).opening()).toList();
        }

        private List<Long> closedScreens() {
            return this.sent.stream().filter(p -> p.getPacketType() != ServerboundBedrockPackets.CONTAINER_CLOSE
                            && p.getPacketType() != ServerboundBedrockPackets.INTERACT)
                    .map(p -> p.get(PlayerInventoryScreenClose.TYPE, 0).opening()).toList();
        }

        @Override
        public void close() {
            this.packets.close();
        }
    }

}
