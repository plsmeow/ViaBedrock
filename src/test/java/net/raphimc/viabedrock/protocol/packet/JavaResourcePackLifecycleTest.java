/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.ServerboundPacketType;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.packet.ServerboundConfigurationPackets1_21_9;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundConfigurationPackets26_3;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.http.ConvertedResourcePackCache;
import net.raphimc.viabedrock.api.resourcepack.http.ResourcePackHttpServer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ResourcePackAction;
import net.raphimc.viabedrock.protocol.storage.JavaResourcePackRequest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JavaResourcePackLifecycleTest {

    @Test
    void replacesBothPacksFromThePreviousServerBeforeAdvertisingTheDestinationBase() throws Exception {
        assertPackRequest(true);
    }

    @Test
    void keepsTheAcceptedBaseLoadedWhenAdvertisingItsBlockSupplement() throws Exception {
        assertPackRequest(false);
    }

    private static void assertPackRequest(final boolean replaceStack) throws Exception {
        final UserConnection user = mock(UserConnection.class);
        final UUID id = UUID.randomUUID();
        final UUID token = UUID.randomUUID();
        final var pack = new ConvertedResourcePackCache.Pack(null, new byte[0], 0, "exact-zip-hash", id, Map.of());
        final var server = mock(ResourcePackHttpServer.class);
        when(server.getUrl()).thenReturn("http://localhost/packs");
        final List<PacketType> sent = new ArrayList<>();
        final Map<PacketType, PacketWrapper> wrappers = new HashMap<>();
        try (var via = mockStatic(ViaBedrock.class);
             var packets = mockStatic(PacketWrapper.class)) {
            via.when(ViaBedrock::getResourcePackServer).thenReturn(server);
            packets.when(() -> PacketWrapper.create(any(PacketType.class), same(user))).thenAnswer(call -> {
                final PacketType type = call.getArgument(0);
                final PacketWrapper wrapper = spy(new PacketWrapperImpl(type, null, user));
                doAnswer(ignored -> {
                    sent.add(type);
                    return null;
                }).when(wrapper).scheduleSend(BedrockProtocol.class);
                wrappers.put(type, wrapper);
                return wrapper;
            });
            final var send = ResourcePackPackets.class.getDeclaredMethod("sendJavaResourcePack", UserConnection.class,
                    ConvertedResourcePackCache.Pack.class, UUID.class, boolean.class);
            send.setAccessible(true);
            send.invoke(null, user, pack, token, replaceStack);
        }
        assertEquals(replaceStack ? List.of(ClientboundConfigurationPackets26_3.RESOURCE_PACK_POP,
                ClientboundConfigurationPackets26_3.RESOURCE_PACK_PUSH) : List.of(ClientboundConfigurationPackets26_3.RESOURCE_PACK_PUSH), sent);
        if (replaceStack) {
            assertNull(wrappers.get(ClientboundConfigurationPackets26_3.RESOURCE_PACK_POP).get(Types.OPTIONAL_UUID, 0));
        }
        final PacketWrapper request = wrappers.get(ClientboundConfigurationPackets26_3.RESOURCE_PACK_PUSH);
        assertEquals(id, request.get(Types.UUID, 0));
        assertEquals("http://localhost/packs?token=" + token, request.get(Types.STRING, 0));
        assertEquals("exact-zip-hash", request.get(Types.STRING, 1));
        verify(user).put(new JavaResourcePackRequest(id));
    }

    @Test
    void retiredPackRepliesCannotFinishTheDestinationNegotiation() throws Exception {
        final UserConnection user = mock(UserConnection.class);
        final UUID current = UUID.randomUUID();
        when(user.get(JavaResourcePackRequest.class)).thenReturn(new JavaResourcePackRequest(current));
        final var protocol = new ResponseProtocol();
        for (final UUID id : List.of(UUID.randomUUID(), current)) {
            for (final ResourcePackAction action : List.of(ResourcePackAction.DISCARDED, ResourcePackAction.SUCCESSFULLY_LOADED)) {
                final var input = Unpooled.buffer();
                try {
                    Types.UUID.write(input, id);
                    Types.VAR_INT.write(input, action.ordinal());
                    final var wrapper = new PacketWrapperImpl(ServerboundConfigurationPackets1_21_9.RESOURCE_PACK, input, user);
                    protocol.response.handle(wrapper);
                    assertEquals(!id.equals(current) || action == ResourcePackAction.DISCARDED, wrapper.isCancelled());
                    assertFalse(input.isReadable());
                } finally {
                    input.release();
                }
            }
        }
    }

    @Test
    void aRepeatedLoadReportFinishesTheStackOnlyOnce() throws Exception {
        final UserConnection user = mock(UserConnection.class);
        final UUID id = UUID.randomUUID();
        final var stored = new AtomicReference<>(new JavaResourcePackRequest(id));
        when(user.get(JavaResourcePackRequest.class)).thenAnswer(ignored -> stored.get());
        when(user.remove(JavaResourcePackRequest.class)).thenAnswer(ignored -> stored.getAndSet(null));
        final var protocol = new ResponseProtocol();
        final List<Boolean> cancelled = new ArrayList<>();
        for (final ResourcePackAction action : List.of(ResourcePackAction.ACCEPTED, ResourcePackAction.DOWNLOADED,
                ResourcePackAction.SUCCESSFULLY_LOADED, ResourcePackAction.SUCCESSFULLY_LOADED)) {
            final var input = Unpooled.buffer();
            try {
                Types.UUID.write(input, id);
                Types.VAR_INT.write(input, action.ordinal());
                final var wrapper = new PacketWrapperImpl(ServerboundConfigurationPackets1_21_9.RESOURCE_PACK, input, user);
                protocol.response.handle(wrapper);
                cancelled.add(wrapper.isCancelled());
            } finally {
                input.release();
            }
        }
        // Minehut disconnected with "Illegal duplicate resource pack response" when both reports reached it.
        assertEquals(List.of(true, true, false, true), cancelled);
    }

    private static final class ResponseProtocol extends BedrockProtocol {
        private PacketHandler response;

        private ResponseProtocol() {
            ResourcePackPackets.register(this);
        }

        @Override
        public void registerServerboundTransition(final ServerboundPacketType source,
                final ServerboundBedrockPackets destination, final PacketHandler handler) {
            if (source == ServerboundConfigurationPackets1_21_9.RESOURCE_PACK) {
                this.response = handler;
            }
        }

    }

}
