/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.block.StonecutterContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.recipe.ItemDescriptor;
import net.raphimc.viabedrock.protocol.model.recipe.ShapelessRecipe;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.*;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class Protocol2225InventoryTest {

    @Test
    void splitDragBracketsTheTransferRequestAndPreservesDistribution() {
        try (var fixture = new Fixture()) {
            final var container = fixture.inventory.getInventoryContainer();
            assertTrue(container.handleClick(1, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT));
            assertTrue(container.handleClick(1, (short) 9, (byte) 1, ContainerInput.QUICK_CRAFT));
            assertTrue(container.handleClick(1, (short) 10, (byte) 1, ContainerInput.QUICK_CRAFT));
            assertTrue(container.handleClick(1, (short) -999, (byte) 2, ContainerInput.QUICK_CRAFT));
            assertEquals(List.of("drag:0", "request", "drag:1"), fixture.events);
            assertEquals(2, container.getItem(9).amount());
            assertEquals(2, container.getItem(10).amount());
            assertEquals(1, fixture.inventory.getHudContainer().getItem(0).amount());
        }
    }

    @Test
    void screenRetirementAndInvalidDragPhasesStopExactlyOnce() {
        try (var fixture = new Fixture()) {
            final var container = fixture.inventory.getInventoryContainer();
            container.handleClick(1, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
            fixture.requests.clearQueuedScreenInteractions();
            fixture.requests.clearQueuedScreenInteractions();
            assertFalse(container.handleClick(1, (short) -999, (byte) 2, ContainerInput.QUICK_CRAFT));
            assertEquals(List.of("drag:0", "drag:1"), fixture.events);
            container.handleClick(1, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
            assertFalse(container.handleClick(1, (short) -1, (byte) 8, ContainerInput.QUICK_CRAFT));
            assertEquals(List.of("drag:0", "drag:1", "drag:0", "drag:1"), fixture.events);
        }
    }

    @Test
    void failedTransferStillEndsTheDrag() {
        try (var fixture = new Fixture()) {
            final var container = fixture.inventory.getInventoryContainer();
            container.handleClick(1, (short) -999, (byte) 0, ContainerInput.QUICK_CRAFT);
            container.handleClick(1, (short) 9, (byte) 1, ContainerInput.QUICK_CRAFT);
            container.handleClick(1, (short) 10, (byte) 1, ContainerInput.QUICK_CRAFT);
            fixture.failRequest = true;
            assertThrows(IllegalStateException.class,
                    () -> container.handleClick(1, (short) -999, (byte) 2, ContainerInput.QUICK_CRAFT));
            assertEquals(List.of("drag:0", "request", "drag:1"), fixture.events);
        }
    }

    @Test
    void stonecutterButtonsSendUnsignedContainerIdsAndServerSelectionsDoNotEcho() throws Exception {
        try (var fixture = new Fixture()) {
            final var stonecutter = fixture.stonecutter();
            assertTrue(stonecutter.handleButtonClick(1));
            assertEquals(12, stonecutter.getItem(50).identifier());
            final var sent = Unpooled.wrappedBuffer(fixture.sent.getFirst());
            try {
                assertEquals(354, BedrockTypes.UNSIGNED_VAR_INT.read(sent));
                assertEquals(201, sent.readUnsignedByte());
                assertEquals(1, BedrockTypes.VAR_INT.read(sent));
                assertFalse(sent.isReadable());
            } finally {
                sent.release();
            }
            fixture.select(17, 201, 0);
            assertEquals(11, stonecutter.getItem(50).identifier());
            fixture.select(17, 201, -1);
            assertTrue(stonecutter.getItem(50).isEmpty());
            assertEquals(1, fixture.sent.size());
        }
    }

    @Test
    void stonecutterIgnoresForeignPlayersContainersAndInvalidIndexes() throws Exception {
        try (var fixture = new Fixture()) {
            final var stonecutter = fixture.stonecutter();
            assertTrue(stonecutter.handleButtonClick(0));
            fixture.select(18, 201, 1);
            fixture.select(17, 202, 1);
            fixture.select(17, 201, Integer.MAX_VALUE);
            fixture.select(17, 201, -2);
            assertEquals(11, stonecutter.getItem(50).identifier());
            fixture.inventory.markPendingClose(stonecutter);
            fixture.select(17, 201, 1);
            assertEquals(11, stonecutter.getItem(50).identifier());
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final InventoryRequestTracker requests = new InventoryRequestTracker(this.user);
        private final List<String> events = new ArrayList<>();
        private final List<byte[]> sent = new ArrayList<>();
        private final MockedStatic<PacketWrapper> wrappers = mockStatic(PacketWrapper.class);
        private final MockedStatic<PacketFactory> packets = mockStatic(PacketFactory.class);
        private boolean failRequest;

        private Fixture() {
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            when(this.user.get(InventoryRequestTracker.class)).thenReturn(this.requests);
            final var rewriter = mock(ItemRewriter.class);
            when(this.user.get(ItemRewriter.class)).thenReturn(rewriter);
            when(rewriter.maxStackSize(any())).thenReturn(64);
            this.inventory.getHudContainer().setItem(0, item(1, 5));
            this.wrappers.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(invocation -> {
                final var wrapper = spy(new PacketWrapperImpl(invocation.getArgument(0, PacketType.class), null, this.user));
                doAnswer(send -> {
                    final var buffer = Unpooled.buffer();
                    try {
                        wrapper.writeToBuffer(buffer);
                        final byte[] bytes = new byte[buffer.readableBytes()];
                        buffer.getBytes(0, bytes);
                        this.sent.add(bytes);
                        if (wrapper.getPacketType() == ServerboundBedrockPackets.CURSOR_ITEM_DRAG) {
                            assertEquals(358, BedrockTypes.UNSIGNED_VAR_INT.read(buffer));
                            this.events.add("drag:" + buffer.readUnsignedByte());
                            assertFalse(buffer.isReadable());
                        }
                    } finally {
                        buffer.release();
                    }
                    return null;
                }).when(wrapper).sendToServer(BedrockProtocol.class);
                return wrapper;
            });
            this.packets.when(() -> PacketFactory.sendBedrockCursorItemDrag(eq(this.user), anyBoolean())).thenCallRealMethod();
            this.packets.when(() -> PacketFactory.sendBedrockStonecutterSelection(eq(this.user), anyByte(), anyInt())).thenCallRealMethod();
            this.packets.when(() -> PacketFactory.sendBedrockInventoryRequest(eq(this.user), any(ItemStackRequestInfo[].class)))
                    .thenAnswer(invocation -> {
                        this.events.add("request");
                        if (this.failRequest) {
                            throw new IllegalStateException();
                        }
                        return null;
                    });
        }

        private StonecutterContainer stonecutter() {
            final var entities = mock(EntityTracker.class);
            final var player = mock(ClientPlayerEntity.class);
            when(this.user.get(EntityTracker.class)).thenReturn(entities);
            when(entities.getClientPlayer()).thenReturn(player);
            when(player.uniqueId()).thenReturn(17L);
            final var recipes = mock(CraftingDataTracker.class);
            when(this.user.get(CraftingDataTracker.class)).thenReturn(recipes);
            final var ingredient = mock(ItemDescriptor.class);
            when(ingredient.matchesItem(eq(this.user), any())).thenReturn(true);
            final List<CraftingDataStorage> available = new ArrayList<>();
            for (final int id : new int[]{11, 12}) {
                final var data = mock(CraftingDataStorage.class);
                when(data.recipe()).thenReturn(new ShapelessRecipe("recipe" + id, UUID.randomUUID(), "stonecutter", 0,
                        List.of(ingredient), List.of(item(id, 1))));
                available.add(data);
            }
            when(recipes.getCraftingDataList()).thenReturn(available);
            final var container = new StonecutterContainer(this.user, (byte) 201, null, null);
            container.setItem(3, item(1, 4));
            this.inventory.setCurrentContainer(container);
            return container;
        }

        private void select(final long player, final int container, final int recipe) throws Exception {
            final var buffer = Unpooled.buffer();
            try {
                BedrockTypes.VAR_LONG.write(buffer, player);
                buffer.writeByte(container);
                BedrockTypes.VAR_INT.write(buffer, recipe);
                final var wrapper = new PacketWrapperImpl(ClientboundBedrockPackets.STONECUTTER_SET_RECIPE, buffer, this.user);
                InventoryPackets.handleStonecutterSelection(wrapper);
                assertTrue(wrapper.isCancelled());
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }

        private static BedrockItem item(final int id, final int amount) {
            final var item = new BedrockItem(id);
            item.setAmount(amount);
            item.setNetId(19);
            return item;
        }

        @Override
        public void close() {
            this.packets.close();
            this.wrappers.close();
        }
    }

}
