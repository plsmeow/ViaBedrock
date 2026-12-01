/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.mapping.PacketMapping;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.TextPacketType;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class TipTextPacketTest {

    private static final Map<String, byte[]> NATIVE_HUD = Map.of("ui/hud_screen.json", """
            {"namespace":"hud","root_panel":{"type":"panel","controls":[{"hud_tip_text_factory":{"type":"factory","control_name":"@hud.hud_tip_text"}}]}}
            """.getBytes(StandardCharsets.UTF_8));

    @Test
    void aPackThatIgnoresTheTipFactoryHidesTipsButKeepsSystemMessages() throws Exception {
        // GeyserOptionalPack ignores the tip factory and reads "geyseropt:cooldown:" tips into its crosshair cooldown bar.
        final var geyser = Map.of("ui/hud_screen.json", """
                {"namespace":"hud","root_panel/hud_tip_text_factory":{"ignored":true}}
                """.getBytes(StandardCharsets.UTF_8));
        final var user = user(new JsonUiProgram(NATIVE_HUD, List.of(geyser)));
        assertTrue(translate(user, TextPacketType.tip, "geyseropt:cooldown:crs:3").isCancelled());
        verify(user.get(EntityTracker.class).getClientPlayer()).updateGeyserAttackCooldown(3);

        final var system = translate(user, TextPacketType.systemMessage, "Welcome");
        assertFalse(system.isCancelled());
        assertEquals(ClientboundPackets26_3.SYSTEM_CHAT, system.getPacketType());
    }

    @Test
    void tipsStayOnTheActionBarWhenNoPackHidesThem() throws Exception {
        final var packet = translate(user(new JsonUiProgram(NATIVE_HUD, List.of())), TextPacketType.tip, "Sneak to dismount");
        assertFalse(packet.isCancelled());
        assertEquals(ClientboundPackets26_3.SYSTEM_CHAT, packet.getPacketType());
    }

    private static UserConnection user(final JsonUiProgram program) {
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(resources.getJsonUiProgram()).thenReturn(program);
        final var user = mock(UserConnection.class);
        doReturn(resources).when(user).get(ResourcePackStorage.class);
        final var tracker = mock(EntityTracker.class);
        doReturn(mock(ClientPlayerEntity.class)).when(tracker).getClientPlayer();
        doReturn(tracker).when(user).get(EntityTracker.class);
        return user;
    }

    private static PacketWrapper translate(final UserConnection user, final TextPacketType type, final String message) throws Exception {
        final var input = Unpooled.buffer();
        try {
            input.writeBoolean(false); // localize
            input.writeByte(0); // message type
            input.writeByte(type.getValue());
            BedrockTypes.STRING.write(input, message);
            BedrockTypes.STRING.write(input, ""); // xuid
            BedrockTypes.STRING.write(input, ""); // platform online id
            BedrockTypes.OPTIONAL_STRING.write(input, null); // filtered message
            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.TEXT, input, user);
            final PacketMapping mapping = new TestProtocol().mapping(packet);
            mapping.applyType(packet);
            mapping.handler().handle(packet);
            assertFalse(input.isReadable());
            return packet;
        } finally {
            input.release();
        }
    }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            ChatPackets.register(this);
        }

        private PacketMapping mapping(final PacketWrapper packet) {
            return this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
        }

    }

}
