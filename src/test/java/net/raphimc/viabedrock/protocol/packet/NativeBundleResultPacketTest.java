/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.NativeBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleAction;
import net.raphimc.viabedrock.api.model.NativeCookingBundleResult;
import net.raphimc.viabedrock.api.model.NativeCookingControl;
import net.raphimc.viabedrock.protocol.storage.NativeCookingUiState;
import net.raphimc.viabedrock.api.model.NativeBundleResult;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryMessage;
import net.raphimc.viabedrock.api.model.NativePlayerInventoryResult;
import net.raphimc.viabedrock.api.model.container.NativeBundleActionSession;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.NativePlayerRecipeState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NativeBundleResultPacketTest {

    @Test
    void cookingRepliesDistinguishUnchangedAuthorityFromCommandsThatRequireNewFrames() throws Exception {
        for (final boolean current : new boolean[]{false, true}) {
            final var user = mock(UserConnection.class);
            final var state = mock(NativeCookingUiState.class);
            when(user.get(NativeCookingUiState.class)).thenReturn(state);
            final var source = new NativeCookingControl(5, 7, 11, 12, 13, 14, NativeCookingControl.Mode.ACTIVATE);
            final var command = new NativeCookingBundleAction(source, "inventory_items", 0, NativeBundleAction.Kind.SECONDARY, 2, 3, 1);
            when(state.handleBundleAction(command)).thenReturn(new NativeBundleActionSession.Outcome(true, current ? 0 : 1));
            when(state.current(source)).thenReturn(current);
            final var request = new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user);
            request.write(Types.STRING, NativeCookingBundleAction.CHANNEL);
            request.write(NativeCookingBundleAction.TYPE, command);
            request.resetReader();
            final var reply = spy(new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user));
            doNothing().when(reply).send(BedrockProtocol.class);
            try (var factory = mockStatic(PacketWrapper.class);
                 var cooking = mockStatic(NativeCookingUiState.class)) {
                cooking.when(() -> NativeCookingUiState.bundlesEnabled(user)).thenReturn(true);
                factory.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(reply);
                MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(request);
                assertTrue(request.isCancelled());
                verify(state).handleBundleAction(command);
                assertEquals(NativeCookingBundleResult.CHANNEL, reply.get(Types.STRING, 0));
                assertEquals(NativeCookingBundleResult.reply(command, true, current), reply.get(NativeCookingBundleResult.TYPE, 0));
                verify(reply).send(BedrockProtocol.class);
            }
        }
    }

    @Test
    void bundleRepliesUseTheOptionalEnvelopeOnlyForClientsThatAdvertiseIt() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            final boolean extended = mode % 2 != 0;
            final boolean selection = mode >= 2;
            for (final Boolean success : new Boolean[]{null, false, true}) {
                final var user = mock(UserConnection.class);
                final var state = mock(NativePlayerRecipeState.class);
                final var channels = mock(ChannelStorage.class);
                final var published = mock(NativePlayerInventoryMessage.class);
                when(user.get(NativePlayerRecipeState.class)).thenReturn(state);
                when(user.get(ChannelStorage.class)).thenReturn(channels);
                when(channels.hasChannel(NativeBundleResult.CHANNEL)).thenReturn(extended);
                when(state.actionsEnabled()).thenReturn(true);
                when(state.publication()).thenReturn(published);
                when(published.revision()).thenReturn(12L);
                final var command = new NativeBundleAction(0, 7, 3, 11, 2, "inventory_items", 0,
                        selection ? NativeBundleAction.Kind.SECONDARY : NativeBundleAction.Kind.PRIMARY, 2, selection ? 3 : -1);
                when(state.handleBundleAction(command)).thenReturn(success == null ? null : new NativeBundleActionSession.Outcome(success, 0));
                final var request = new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user);
                request.write(Types.STRING, command.channel());
                request.write(selection ? NativeBundleAction.SELECTION_TYPE : NativeBundleAction.TYPE, command);
                request.resetReader();
                final var reply = spy(new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user));
                doNothing().when(reply).send(BedrockProtocol.class);
                try (var factory = mockStatic(PacketWrapper.class)) {
                    factory.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(reply);
                    MultiStatePackets.CUSTOM_PAYLOAD_HANDLER.handle(request);
                    assertTrue(request.isCancelled());
                    verify(reply).send(BedrockProtocol.class);
                    if (extended) {
                        assertEquals(NativeBundleResult.CHANNEL, reply.get(Types.STRING, 0));
                        final var result = reply.get(NativeBundleResult.TYPE, 0);
                        assertEquals(success == null ? "" : selection ? success ? "bundle.remove_one" : ""
                                : success ? "bundle.insert" : "bundle.insert_fail", result.sound().event());
                        assertEquals(new NativePlayerInventoryResult(7, 3, 2, 12, Boolean.TRUE.equals(success)), result.result());
                    } else {
                        assertEquals(NativePlayerInventoryResult.CHANNEL, reply.get(Types.STRING, 0));
                        assertEquals(new NativePlayerInventoryResult(7, 3, 2, 12, Boolean.TRUE.equals(success)), reply.get(NativePlayerInventoryResult.TYPE, 0));
                    }
                }
            }
        }
    }

}
