/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.container.block.FurnaceContainer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContainerDataPacketTest {

    @Test
    void registeredHandlerRetainsFullSignedValuesBeforeJavaProjection() throws Exception {
        final BedrockProtocol protocol = mock(BedrockProtocol.class);
        InventoryPackets.register(protocol);
        final var handler = ArgumentCaptor.forClass(PacketHandler.class);
        verify(protocol).registerClientbound(eq(ClientboundBedrockPackets.CONTAINER_SET_DATA),
                eq(ClientboundPackets26_3.CONTAINER_SET_DATA), handler.capture());
        final var fixture = new Fixture();
        final int[] values = {Integer.MIN_VALUE, Integer.MAX_VALUE, Short.MAX_VALUE + 1, 0};
        final short[] javaProperties = {2, 0, 1, 3};
        for (int property = 0; property < values.length; property++) {
            final var packet = fixture.receive(fixture.furnace.containerId(), property, values[property], handler.getValue());
            assertFalse(packet.isCancelled());
            assertEquals(5, packet.get(Types.VAR_INT, 0));
            assertEquals(javaProperties[property], packet.get(Types.SHORT, 0));
            assertEquals((short) values[property], packet.get(Types.SHORT, 1));
            assertEquals(Integer.valueOf(values[property]), fixture.furnace.getData(property));
        }
        assertEquals(4, fixture.furnace.serverDataRevision());
        assertEquals(0, fixture.furnace.serverRevision());
        fixture.receive(fixture.furnace.containerId(), 3, 0, handler.getValue());
        assertEquals(4, fixture.furnace.serverDataRevision());
    }

    @Test
    void unknownPropertiesStayNativeAndDistinguishMissingFromZero() throws Exception {
        final var fixture = new Fixture();
        assertNull(fixture.furnace.getData(Integer.MIN_VALUE));
        assertTrue(fixture.receive((byte) 5, Integer.MIN_VALUE, 0).isCancelled());
        final Map<Integer, Integer> snapshot = fixture.furnace.getData();
        assertEquals(Map.of(Integer.MIN_VALUE, 0), snapshot);
        assertThrows(UnsupportedOperationException.class, () -> snapshot.put(9, 1));
        assertTrue(fixture.receive((byte) 5, Integer.MIN_VALUE, Integer.MAX_VALUE).isCancelled());
        assertEquals(Map.of(Integer.MIN_VALUE, 0), snapshot);
        assertEquals(Integer.valueOf(Integer.MAX_VALUE), fixture.furnace.getData(Integer.MIN_VALUE));
        assertEquals(2, fixture.furnace.serverDataRevision());
    }

    @Test
    void unknownClosedAndReusedContainerIdsCannotShareRetainedProperties() throws Exception {
        final var fixture = new Fixture();
        assertTrue(fixture.receive((byte) 6, 0, 9).isCancelled());
        assertTrue(fixture.furnace.getData().isEmpty());
        fixture.receive((byte) 5, 0, 7);
        fixture.inventory.markPendingClose(fixture.furnace);
        assertTrue(fixture.receive((byte) 5, 0, 8).isCancelled());
        fixture.inventory.setCurrentContainerClosed(false);
        assertTrue(fixture.receive((byte) 5, 0, 9).isCancelled());
        final var reopened = new FurnaceContainer(fixture.user, (byte) 5, null, null);
        fixture.inventory.setCurrentContainer(reopened);
        assertTrue(reopened.getData().isEmpty());
        assertEquals(0, reopened.serverDataRevision());
        fixture.receive((byte) 5, 0, 10);
        assertEquals(Integer.valueOf(7), fixture.furnace.getData(0));
        assertEquals(Integer.valueOf(10), reopened.getData(0));
    }

    private static final class Fixture {
        private final UserConnection user = mock(UserConnection.class);
        private final InventoryTracker inventory = new InventoryTracker(this.user);
        private final FurnaceContainer furnace = new FurnaceContainer(this.user, (byte) 5, null, null);

        private Fixture() {
            when(this.user.get(InventoryTracker.class)).thenReturn(this.inventory);
            this.inventory.setCurrentContainer(this.furnace);
        }

        private PacketWrapper receive(final byte containerId, final int property, final int value) throws Exception {
            return this.receive(containerId, property, value, InventoryPackets::handleContainerData);
        }

        private PacketWrapper receive(final byte containerId, final int property, final int value,
                                      final PacketHandler handler) throws Exception {
            final ByteBuf bytes = Unpooled.buffer();
            try {
                bytes.writeByte(containerId);
                BedrockTypes.VAR_INT.writePrimitive(bytes, property);
                BedrockTypes.VAR_INT.writePrimitive(bytes, value);
                final var packet = new PacketWrapperImpl(ClientboundPackets26_3.CONTAINER_SET_DATA, bytes, this.user);
                handler.handle(packet);
                assertFalse(bytes.isReadable());
                return packet;
            } finally {
                bytes.release();
            }
        }
    }

}
