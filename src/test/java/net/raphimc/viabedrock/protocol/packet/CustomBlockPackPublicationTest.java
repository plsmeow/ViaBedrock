/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import io.netty.channel.Channel;
import io.netty.channel.EventLoop;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.http.ConvertedResourcePackCache;
import net.raphimc.viabedrock.api.resourcepack.http.ResourcePackHttpServer;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.storage.CustomBlockPackStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomBlockPackPublicationTest {

    @Test
    void staleSupplementCannotBePublishedAboveTheReplacementBase() {
        assertIgnoredCompletion(false);
    }

    @Test
    void staleSupplementFailureCannotKickTheReplacementJoin() {
        assertIgnoredCompletion(true);
    }

    private static void assertIgnoredCompletion(final boolean failed) {
        final UserConnection user = mock(UserConnection.class);
        final Channel channel = mock(Channel.class);
        final EventLoop eventLoop = mock(EventLoop.class);
        when(user.getChannel()).thenReturn(channel);
        when(channel.eventLoop()).thenReturn(eventLoop);
        when(channel.isActive()).thenReturn(true);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(eventLoop).execute(any(Runnable.class));
        final ResourcePackStorage original = mock(ResourcePackStorage.class);
        final ResourcePackStorage replacement = mock(ResourcePackStorage.class);
        final var current = new AtomicReference<>(original);
        final var gate = new AtomicReference<CustomBlockPackStorage>();
        when(user.get(ResourcePackStorage.class)).thenAnswer(ignored -> current.get());
        when(user.get(CustomBlockPackStorage.class)).thenAnswer(ignored -> gate.get());
        doAnswer(call -> {
            if (call.getArgument(0) instanceof CustomBlockPackStorage blocks) {
                gate.set(blocks);
            }
            return null;
        }).when(user).put(any());
        final ResourcePackHttpServer server = mock(ResourcePackHttpServer.class);
        final var future = new CompletableFuture<ConvertedResourcePackCache.Pack>();
        when(server.prepare(original)).thenReturn(future);
        final List<Boolean> joined = new ArrayList<>();
        try (var via = mockStatic(ViaBedrock.class);
             var protocol = mockStatic(BedrockProtocol.class);
             var packets = mockStatic(PacketWrapper.class)) {
            via.when(ViaBedrock::getResourcePackServer).thenReturn(server);
            ResourcePackPackets.loadCustomBlocks(user, null, joined::add);
            assertNotNull(gate.get());
            // Keep the old gate installed to prove accepted-storage ownership is checked independently.
            current.set(replacement);
            if (failed) {
                future.completeExceptionally(new IllegalStateException("Old conversion failed"));
            } else {
                future.complete(new ConvertedResourcePackCache.Pack(null, new byte[0], 0, "old-zip", UUID.randomUUID(), Map.of()));
            }
            verify(server, never()).addConnection(any(), any(), any());
            verify(original, never()).setCustomBlockPackId(any());
            protocol.verifyNoInteractions();
            packets.verifyNoInteractions();
            assertTrue(joined.isEmpty());
            assertSame(replacement, current.get());
        }
    }

}
