/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.packet.PacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.ServerSettingsFormMessage;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ModalFormCancelReason;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.storage.ServerSettingsFormStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

final class ServerSettingsFormTest {

    private static final String FORM = "{\"type\":\"custom_form\",\"title\":\"Server\",\"content\":[{\"type\":\"toggle\",\"text\":\"PvP\",\"default\":false}]}";

    @Test
    void settingsScreenRequestsOneFormAndAnswersItOnceWithItsId() {
        final var user = mock(UserConnection.class);
        final var settings = new ServerSettingsFormStorage();
        final var channels = mock(ChannelStorage.class);
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(user.get(ServerSettingsFormStorage.class)).thenReturn(settings);
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        when(user.get(ResourcePackStorage.class)).thenReturn(resources);
        when(channels.hasChannel(ServerSettingsFormMessage.CHANNEL)).thenReturn(true);
        when(resources.getTexts().translate(any(String.class))).thenAnswer(call -> call.getArgument(0));
        when(resources.getUiContextGeneration()).thenReturn(3);
        final List<PacketWrapper> sent = new ArrayList<>();
        try (var packets = mockStatic(PacketWrapper.class)) {
            packets.when(() -> PacketWrapper.create(any(PacketType.class), any(UserConnection.class))).thenAnswer(call ->
                    new PacketWrapperImpl(call.<PacketType>getArgument(0), null, user) {
                        @Override
                        public void sendToServer(final Class<? extends Protocol> protocol, final boolean skipCurrentPipeline) {
                            sent.add(this);
                        }
                    });

            assertNull(this.response(user, 7, FORM), "a response without an open settings screen is dropped");
            assertTrue(this.click(user, ServerSettingsFormMessage.REQUEST_IDENTIFIER, null));
            assertEquals(ServerboundBedrockPackets.SERVER_SETTINGS_REQUEST, sent.removeFirst().getPacketType());

            final var message = this.response(user, 7, FORM);
            assertEquals(new ServerSettingsFormMessage(3, 7, message.form()), message);
            assertNull(this.response(user, 8, FORM), "one settings screen shows one form");

            final var values = new CompoundTag();
            values.putBoolean("0", true);
            values.putBoolean("exit", true);
            this.click(user, ServerSettingsFormMessage.RESPONSE_PREFIX + 7, values);
            final PacketWrapper submitted = sent.removeFirst();
            assertEquals(ServerboundBedrockPackets.MODAL_FORM_RESPONSE, submitted.getPacketType());
            assertEquals(7, submitted.get(BedrockTypes.UNSIGNED_VAR_INT, 0));
            assertEquals("[true]\n", submitted.get(BedrockTypes.STRING, 0));
            this.click(user, ServerSettingsFormMessage.RESPONSE_PREFIX + 7, values);
            assertTrue(sent.isEmpty(), "an answered form is not answered again");

            this.click(user, ServerSettingsFormMessage.REQUEST_IDENTIFIER, null);
            sent.clear();
            this.response(user, 9, FORM);
            final var closed = new CompoundTag();
            closed.putBoolean("closed", true);
            this.click(user, ServerSettingsFormMessage.RESPONSE_PREFIX + 9, closed);
            final PacketWrapper cancelled = sent.removeFirst();
            assertEquals(9, cancelled.get(BedrockTypes.UNSIGNED_VAR_INT, 0));
            assertTrue(cancelled.get(Types.BOOLEAN, 1));
            assertEquals((byte) ModalFormCancelReason.UserClosed.getValue(), cancelled.get(Types.BYTE, 0));
        }
    }

    private boolean click(final UserConnection user, final String id, final CompoundTag payload) {
        return InventoryPackets.handleServerSettingsClick(new PacketWrapperImpl(0, Unpooled.buffer(), user), id, payload);
    }

    private ServerSettingsFormMessage response(final UserConnection user, final int id, final String form) {
        final var data = Unpooled.buffer();
        BedrockTypes.UNSIGNED_VAR_INT.write(data, id);
        BedrockTypes.STRING.write(data, form);
        final var wrapper = new PacketWrapperImpl(0, data, user);
        InventoryPackets.handleServerSettingsResponse(wrapper);
        if (wrapper.isCancelled()) {
            return null;
        }
        assertEquals(ServerSettingsFormMessage.CHANNEL, wrapper.get(Types.STRING, 0));
        return wrapper.get(ServerSettingsFormMessage.TYPE, 0);
    }

}
