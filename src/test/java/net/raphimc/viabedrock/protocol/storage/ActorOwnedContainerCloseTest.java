/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.ContainerOpenContext;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.packet.EntityPackets;
import net.raphimc.viabedrock.protocol.packet.InventoryPackets;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

/** Native menu replacement removes the old actor before acknowledging its client's container close. */
final class ActorOwnedContainerCloseTest {

    @Test
    void ownerRemovalClosesItsOpeningAndPreservesUnsignedWindowId() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.actor(17, 117, 2);
            fixture.actor(18, 118, 3);
            final var menu = fixture.open(200, 17);
            fixture.remove(18);
            assertSame(menu, fixture.inventory.getCurrentContainer());
            assertTrue(fixture.sent.isEmpty());

            fixture.remove(17);
            assertNull(fixture.entities.getEntityByUid(17));
            assertNull(fixture.inventory.getCurrentContainer());
            assertSame(menu, fixture.inventory.getPendingCloseContainer());
            assertEquals(2, fixture.sent.size());
            final var javaClose = fixture.sent.stream()
                    .filter(packet -> packet.getPacketType() == ClientboundPackets26_3.CONTAINER_CLOSE).findFirst().orElseThrow();
            assertEquals(200, javaClose.get(Types.VAR_INT, 0));
            final var bedrockClose = fixture.sent.stream()
                    .filter(packet -> packet.getPacketType() == ServerboundBedrockPackets.CONTAINER_CLOSE).findFirst().orElseThrow();
            assertEquals(200, Byte.toUnsignedInt(bedrockClose.get(Types.BYTE, 0)));
            assertFalse(bedrockClose.get(Types.BOOLEAN, 0));
            fixture.acknowledge(200);
            assertNull(fixture.inventory.getPendingCloseContainer());
        }
    }

    @Test
    void retiredActorAndLateCloseAcknowledgmentLeaveReplacementOpen() throws Exception {
        try (var fixture = new Fixture()) {
            fixture.actor(17, 117, 2);
            fixture.open(6, 17);
            fixture.remove(17);
            fixture.acknowledge(6);
            final var replacement = fixture.open(6, 18);
            fixture.actor(17, 217, 3);
            fixture.sent.clear();

            fixture.remove(17);
            fixture.acknowledge(6);
            assertSame(replacement, fixture.inventory.getCurrentContainer());
            assertTrue(fixture.sent.isEmpty());
        }
    }

    @Test
    void ownerRemovalLetsAcceptedDragSettleBeforeNativeClose() throws Exception {
        try (var fixture = new Fixture()) {
            final var requests = spy(new InventoryRequestTracker(fixture.user));
            fixture.storage.put(InventoryRequestTracker.class, requests);
            doReturn(true).when(requests).hasPending();
            fixture.actor(17, 117, 2);
            final var menu = spy(new ChestContainer(fixture.user, (byte) 6, ContainerType.CONTAINER, null, null, 27));
            doReturn(true).when(menu).hasIncrementalDrag();
            fixture.inventory.setCurrentContainer(menu,
                    new ContainerOpenContext((byte) 0, new BlockPosition(0, 64, 0), 17));

            fixture.remove(17);
            assertTrue(requests.isWaitingForDragClose());
            assertSame(menu, fixture.inventory.getCurrentContainer());
            assertEquals(1, fixture.sent.size());

            doReturn(false).when(requests).hasPending();
            requests.drainQueuedInteractions();
            assertFalse(requests.isWaitingForDragClose());
            assertNull(fixture.inventory.getCurrentContainer());
            assertSame(menu, fixture.inventory.getPendingCloseContainer());
            assertEquals(2, fixture.sent.size());
            fixture.acknowledge(6);
            requests.drainQueuedInteractions();
            assertNull(fixture.inventory.getPendingCloseContainer());
            assertEquals(2, fixture.sent.size());
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final UserConnection user = mock(UserConnection.class);
        private final Map<Class<?>, Object> storage = new HashMap<>();
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final EntityTracker entities = new EntityTracker(this.user);
        private final List<PacketWrapper> sent = new ArrayList<>();
        private final MockedStatic<PacketWrapper> network = mockStatic(PacketWrapper.class);
        private final ReceivingProtocol entityProtocol = new ReceivingProtocol(true);
        private final ReceivingProtocol inventoryProtocol = new ReceivingProtocol(false);

        private Fixture() {
            when(this.user.get(any())).thenAnswer(call -> this.storage.get(call.getArgument(0)));
            this.storage.put(InventoryTracker.class, this.inventory);
            this.storage.put(EntityTracker.class, this.entities);
            this.storage.put(InventoryRequestTracker.class, new InventoryRequestTracker(this.user));
            this.network.when(() -> PacketWrapper.create(any(PacketType.class), eq(this.user))).thenAnswer(call -> {
                final var packet = spy(new PacketWrapperImpl(call.getArgument(0), null, this.user));
                doNothing().when(packet).send(BedrockProtocol.class);
                doNothing().when(packet).sendToServer(BedrockProtocol.class);
                this.sent.add(packet);
                return packet;
            });
        }

        private void actor(final long uniqueId, final long runtimeId, final int javaId) {
            this.entities.addEntity(new Entity(this.user, uniqueId, runtimeId, "minecraft:armor_stand", javaId,
                    UUID.randomUUID(), EntityTypes26_3.ARMOR_STAND), false);
        }

        private ChestContainer open(final int id, final long actor) {
            final var menu = new ChestContainer(this.user, (byte) id, ContainerType.CONTAINER, null, null, 27);
            this.inventory.setCurrentContainer(menu, new ContainerOpenContext((byte) 0, new BlockPosition(0, 64, 0), actor));
            return menu;
        }

        private void remove(final long actor) throws Exception {
            final var buffer = Unpooled.buffer();
            try {
                BedrockTypes.VAR_LONG.write(buffer, actor);
                this.entityProtocol.receive(new PacketWrapperImpl(ClientboundBedrockPackets.REMOVE_ENTITY, buffer, this.user));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }

        private void acknowledge(final int id) throws Exception {
            final var buffer = Unpooled.buffer();
            try {
                buffer.writeByte(id).writeByte(ContainerType.NONE.getValue()).writeBoolean(false);
                final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.CONTAINER_CLOSE, buffer, this.user);
                this.inventoryProtocol.receive(packet);
                assertTrue(packet.isCancelled());
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }

        @Override
        public void close() {
            this.network.close();
        }
    }

    private static final class ReceivingProtocol extends BedrockProtocol {
        private ReceivingProtocol(final boolean entities) {
            if (entities) {
                EntityPackets.register(this);
            } else {
                InventoryPackets.register(this);
            }
        }

        private void receive(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
