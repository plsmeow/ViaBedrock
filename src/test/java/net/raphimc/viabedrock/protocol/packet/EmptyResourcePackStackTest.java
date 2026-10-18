/*
 * This file is part of ViaBedrock - https://github.com/ViaVersionAddons/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandler;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.http.ResourcePackHttpServer;
import net.raphimc.viabedrock.platform.ViaBedrockConfig;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.model.Experiment;
import net.raphimc.viabedrock.protocol.storage.ResourcePackLoadStateTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmptyResourcePackStackTest {

    @Test
    void completesAnEmptySelectionWhileAnAdvertisedPackIsStillPending() throws Exception {
        this.receiveStack(false);
    }

    @Test
    void keepsWaitingWhenTheServerSelectsThePendingPack() throws Exception {
        this.receiveStack(true);
    }

    @Test
    void preparesTheStackWhileDownloadPreparationIsBlocked() throws Exception {
        final var tracker = new ResourcePackLoadStateTracker(mock(UserConnection.class), new ResourcePackLoadStateTracker.Info[0]);
        final var downloadStarted = new CountDownLatch(1);
        final var releaseDownload = new CompletableFuture<ResourcePack>();
        try {
            final var download = tracker.prepareDownload(() -> {
                downloadStarted.countDown();
                return releaseDownload.join();
            });
            assertTrue(downloadStarted.await(5, TimeUnit.SECONDS));

            assertEquals("ready", tracker.prepareStack(() -> "ready").get(5, TimeUnit.SECONDS));
            assertFalse(download.isDone());
        } finally {
            releaseDownload.complete(null);
            tracker.onRemove();
        }
    }

    private void receiveStack(final boolean selected) throws Exception {
        final UUID packId = UUID.randomUUID();
        final UserConnection user = mock(UserConnection.class);
        final ProtocolInfo info = mock(ProtocolInfo.class);
        final ViaBedrockConfig config = mock(ViaBedrockConfig.class);
        final ResourcePackHttpServer server = mock(ResourcePackHttpServer.class);
        final BedrockProtocol protocol = mock(BedrockProtocol.class);
        final EmbeddedChannel channel = new EmbeddedChannel();
        final var pack = new ResourcePackLoadStateTracker.Info(new ResourcePack.Key(packId, "1.0.0"), new byte[0], "", null);
        final var tracker = new ResourcePackLoadStateTracker(user, new ResourcePackLoadStateTracker.Info[]{pack});
        when(user.getChannel()).thenReturn(channel);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.protocolVersion()).thenReturn(ProtocolConstants.JAVA_VERSION);
        when(config.shouldTranslateResourcePacks()).thenReturn(true);
        when(user.get(ResourcePackLoadStateTracker.class)).thenReturn(tracker);
        when(server.prepareStorage(any())).thenReturn(new CompletableFuture<>());
        final var input = Unpooled.buffer();
        try (var via = mockStatic(ViaBedrock.class)) {
            via.when(ViaBedrock::getConfig).thenReturn(config);
            via.when(ViaBedrock::getResourcePackServer).thenReturn(server);
            ResourcePackPackets.register(protocol);
            final var handler = ArgumentCaptor.forClass(PacketHandler.class);
            verify(protocol).registerClientbound(eq(ClientboundBedrockPackets.RESOURCE_PACK_STACK), isNull(), handler.capture());

            input.writeBoolean(false);
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, selected ? 1 : 0);
            if (selected) {
                BedrockTypes.STRING.write(input, packId.toString());
                BedrockTypes.STRING.write(input, "1.0.0");
                BedrockTypes.STRING.write(input, "");
            }
            BedrockTypes.STRING.write(input, "1.26.60");
            BedrockTypes.EXPERIMENT_ARRAY.write(input, new Experiment[0]);
            input.writeBoolean(false);
            input.writeBoolean(false);

            handler.getValue().handle(new PacketWrapperImpl(ClientboundBedrockPackets.RESOURCE_PACK_STACK, input, user));
            assertFalse(input.isReadable());
            assertTrue(tracker.hasReceivedStack());
            assertEquals(!selected, tracker.loadedFuture().isDone());
            if (selected) {
                verify(server, never()).prepareStorage(any());
            } else {
                verify(server).prepareStorage(any());
            }
        } finally {
            input.release();
            tracker.onRemove();
            channel.finishAndReleaseAll();
        }
    }

}
