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
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.NativeHudMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.NativeUiContext;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.model.scoreboard.ScoreboardObjective;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.api.resourcepack.ui.ScoreboardUi;
import net.raphimc.viabedrock.protocol.storage.ScoreboardTracker;
import net.raphimc.viabedrock.platform.ViaBedrockPlatform;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.SetTitlePacket_TitleType;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.NativeHudActionbarState;
import net.raphimc.viabedrock.protocol.storage.NativeHudBossBars;
import net.raphimc.viabedrock.protocol.storage.NativeHudTitleState;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

final class NativeHudPacketTest {

    @Test
    void oversizedSidebarSnapshotsClearTheNativePresentationWithoutRejectingOrdinaryScores() {
        final var user = mock(UserConnection.class, RETURNS_DEEP_STUBS);
        when(user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        doReturn(channels).when(user).get(ChannelStorage.class);
        doReturn(null).when(user).get(ResourcePackStorage.class);
        final var tracker = new ScoreboardTracker();
        doReturn(tracker).when(user).get(ScoreboardTracker.class);
        final var objective = mock(ScoreboardObjective.class);
        when(objective.sidebarRows()).thenReturn(Collections.nCopies(1025, new ScoreboardUi.Row("Row", 0)));
        tracker.addObjective("active", objective);
        tracker.setSidebar("active", "Title");
        final var packet = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(packet);
            HudPackets.sendNativeScoreboard(user);
            wrappers.verifyNoInteractions();
            channels.addChannels(List.of(NativeHudInputs.CHANNEL));
            HudPackets.sendNativeScoreboard(user);
            // A registered channel without a confirmed frontend program keeps the vanilla sidebar.
            wrappers.verifyNoInteractions();
            final var resources = mock(ResourcePackStorage.class);
            when(resources.getUiContextGeneration()).thenReturn(3);
            doReturn(resources).when(user).get(ResourcePackStorage.class);
            HudPackets.sendNativeScoreboard(user);
            verify(packet).write(Types.STRING, NativeHudInputs.CHANNEL);
            verify(packet).write(NativeHudInputs.TYPE, NativeHudInputs.clear(3, NativeHudInputs.Kind.SCOREBOARD));
            assertSame(objective, tracker.getObjective("active"));
        }
    }

    @Test
    void sendsActionbarInputsOnlyForConfirmedProgramAndFlattensTextObjectsBeforeNativeDispatch() throws Exception {
        Assumptions.assumeTrue(NativeHudPacketTest.class.getResource("/assets/viabedrock/builtin_ui.zip") != null);
        final var resources = new ResourcePackStorage(List.of());
        resources.setLoadedOnJavaClient();
        final String token = "a".repeat(64);
        resources.setUiContextToken(token);
        final var channels = new ChannelStorage();
        final Map<Class<?>, Object> storage = new HashMap<>();
        storage.put(ResourcePackStorage.class, resources);
        storage.put(ChannelStorage.class, channels);
        storage.put(NativeHudTitleState.class, new NativeHudTitleState());
        storage.put(NativeHudActionbarState.class, new NativeHudActionbarState());
        final var user = mock(UserConnection.class);
        when(user.get(any())).thenAnswer(call -> storage.get(call.getArgument(0)));
        final var sent = new ArrayList<byte[]>();
        final var protocol = new TestProtocol();
        final String caption = UUID.randomUUID().toString();
        final var leaf = new JsonObject();
        leaf.addProperty("text", caption);
        final var rawtext = new JsonArray();
        rawtext.add(leaf);
        final var object = new JsonObject();
        object.add("rawtext", rawtext);
        final var platform = mock(ViaBedrockPlatform.class);
        when(platform.getLogger()).thenReturn(Logger.getAnonymousLogger());
        try (var via = mockStatic(ViaBedrock.class);
             var wrappers = mockStatic(PacketWrapper.class)) {
            via.when(ViaBedrock::getPlatform).thenReturn(platform);
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenAnswer(call -> {
                final var payload = spy(new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user));
                doAnswer(send -> {
                    final var buffer = Unpooled.buffer();
                    try {
                        payload.writeToBuffer(buffer);
                        final byte[] bytes = new byte[buffer.readableBytes()];
                        buffer.readBytes(bytes);
                        sent.add(bytes);
                    } finally {
                        buffer.release();
                    }
                    return null;
                }).when(payload).send(BedrockProtocol.class);
                return payload;
            });
            // Old scene channels, an unconfirmed program and a program for other sources keep the vanilla action bar.
            for (final var step : List.<Runnable>of(() -> { }, () -> channels.addChannels(List.of("viabedrock:native_hud_actionbar_v2")),
                    () -> channels.addChannels(List.of(NativeHudInputs.CHANNEL)),
                    () -> resources.confirmUiContext(new NativeUiContext.Confirmation(4, "b".repeat(64))))) {
                step.run();
                final var packet = translate(protocol, user, SetTitlePacket_TitleType.ActionbarTextObject, object.toString());
                assertFalse(packet.isCancelled());
                assertEquals(ClientboundPackets26_3.SET_ACTION_BAR_TEXT, packet.getPacketType());
                assertTrue(sent.isEmpty());
            }
            assertTrue(resources.confirmUiContext(new NativeUiContext.Confirmation(4, token)));
            assertTrue(translate(protocol, user, SetTitlePacket_TitleType.ActionbarTextObject, object.toString()).isCancelled());
            assertEquals(1, sent.size());
            final var buffer = Unpooled.wrappedBuffer(sent.getFirst());
            try {
                assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD.getId(), Types.VAR_INT.readPrimitive(buffer));
                assertEquals(NativeHudInputs.CHANNEL, Types.STRING.read(buffer));
                final var inputs = NativeHudInputs.TYPE.read(buffer);
                assertEquals(4, inputs.context());
                assertEquals(NativeHudInputs.Kind.ACTIONBAR, inputs.kind());
                assertEquals(NativeHudMessage.ANIMATION_LIFETIME, inputs.ticks());
                assertTrue(inputs.restart());
                // The frontend resolves the flattened text with its own program built from the same sources.
                final var message = inputs.resolve(new ResourcePackStorage(List.of()).getJsonUiProgram());
                final var nodes = new ArrayList<JsonObject>();
                collect(JsonParser.parseString(message.scene()).getAsJsonObject().getAsJsonObject("root"), nodes);
                assertEquals(List.of(caption), nodes.stream().filter(n -> n.has("text")).map(n -> n.get("text").getAsString()).toList());
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
            translate(protocol, user, SetTitlePacket_TitleType.Clear, "");
            assertEquals(1, sent.size());
            assertTrue(translate(protocol, user, SetTitlePacket_TitleType.Actionbar, "").isCancelled());
            assertEquals(1, sent.size());
        }
    }

    @Test
    void prefixedTitlesReachAnAuthoredRootPanelInsteadOfTheJavaTitle() throws Exception {
        final var program = hudProgram();
        // The frontend builds its own program from the same sources and resolves only the sent inputs.
        final var frontend = hudProgram();
        final var resources = mock(ResourcePackStorage.class, RETURNS_DEEP_STUBS);
        when(resources.isLoadedOnJavaClient()).thenReturn(true);
        when(resources.getJsonUiProgram()).thenReturn(program);
        when(resources.getUiContextGeneration()).thenReturn(2);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(NativeHudInputs.CHANNEL));
        final Map<Class<?>, Object> storage = new HashMap<>();
        storage.put(ResourcePackStorage.class, resources);
        storage.put(ChannelStorage.class, channels);
        storage.put(NativeHudTitleState.class, new NativeHudTitleState());
        storage.put(NativeHudBossBars.class, new NativeHudBossBars());
        final var user = mock(UserConnection.class, RETURNS_DEEP_STUBS);
        when(user.getProtocolInfo().getClientState()).thenReturn(State.PLAY);
        when(user.get(any())).thenAnswer(call -> storage.get(call.getArgument(0)));
        final var sent = new ArrayList<Map.Entry<NativeHudInputs.Kind, NativeHudMessage>>();
        final var protocol = new TestProtocol();
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenAnswer(call -> {
                final var payload = spy(new PacketWrapperImpl(ClientboundPackets26_3.CUSTOM_PAYLOAD, null, user));
                doAnswer(send -> {
                    final var buffer = Unpooled.buffer();
                    try {
                        payload.writeToBuffer(buffer);
                        Types.VAR_INT.readPrimitive(buffer);
                        assertEquals(NativeHudInputs.CHANNEL, Types.STRING.read(buffer));
                        final var inputs = NativeHudInputs.TYPE.read(buffer);
                        sent.add(Map.entry(inputs.kind(), inputs.resolve(frontend)));
                    } finally {
                        buffer.release();
                    }
                    return null;
                }).when(payload).send(BedrockProtocol.class);
                return payload;
            });
            assertTrue(translate(protocol, user, SetTitlePacket_TitleType.Title, "%obj%Chop 5 logs").isCancelled(),
                    "The routed title must not reach the Java title renderer");
            assertEquals(List.of("Chop 5 logs"), rootText(sent));
            assertEquals(List.of(), titleText(sent));
            final int delivered = sent.size();
            translate(protocol, user, SetTitlePacket_TitleType.Title, "%obj%Chop 5 logs");
            assertEquals(1, sent.subList(delivered, sent.size()).size(), "A repeated title resends only the title scene");
            translate(protocol, user, SetTitlePacket_TitleType.Title, "Arena opens");
            assertEquals(List.of("Chop 5 logs"), rootText(sent));
            assertEquals(List.of("Arena opens"), titleText(sent));
        }
    }

    private static JsonUiProgram hudProgram() {
        return new JsonUiProgram(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","hud_screen":{"type":"screen","$screen_content":"hud.root_panel"},
                 "root_panel":{"type":"panel","controls":[
                   {"titles":{"type":"panel","factory":{"name":"hud_title_text_factory","control_ids":{"hud_title_text":"hud.title"}}}}]},
                 "title":{"type":"label","text":"#text","bindings":[{"binding_name":"#hud_title_text_string","binding_name_override":"#text"}]}}
                """.getBytes(StandardCharsets.UTF_8)), List.of(Map.of("ui/hud_screen.json", """
                {"namespace":"hud","hud_screen":{"$screen_bg_content":"objective.root"},
                 "title":{"bindings":[{"binding_name":"#hud_title_text_string","binding_name_override":"#text"},
                   {"binding_type":"view","target_property_name":"#visible",
                   "source_property_name":"(not (#text = '') and ((#text < '%') or (#text > '&')))"}]}}
                """.getBytes(StandardCharsets.UTF_8), "ui/objective.json", """
                {"namespace":"objective","root":{"type":"panel","controls":[
                  {"data":{"type":"panel","bindings":[
                    {"binding_name":"#hud_title_text_string"},
                    {"binding_name":"#hud_title_text_string","binding_name_override":"#kept","binding_condition":"visibility_changed"},
                    {"binding_type":"view","target_property_name":"#visible","source_property_name":
                      "(not (#hud_title_text_string = #kept) and not ((#hud_title_text_string - '%obj%') = #hud_title_text_string))"}]}},
                  {"text":{"type":"label","font_scale_factor":0.5,"text":"#shown","bindings":[
                    {"binding_type":"view","source_control_name":"data","resolve_sibling_scope":true,
                      "source_property_name":"#kept","target_property_name":"#kept"},
                    {"binding_type":"view","source_property_name":"(#kept - '%obj%')","target_property_name":"#shown"},
                    {"binding_type":"view","source_property_name":"(not (#kept = ''))","target_property_name":"#visible"}]}}]}}
                """.getBytes(StandardCharsets.UTF_8))));
    }

    private static List<String> rootText(final List<Map.Entry<NativeHudInputs.Kind, NativeHudMessage>> sent) {
        return latestText(sent, NativeHudInputs.Kind.ROOT);
    }

    private static List<String> titleText(final List<Map.Entry<NativeHudInputs.Kind, NativeHudMessage>> sent) {
        return latestText(sent, NativeHudInputs.Kind.TITLE);
    }

    private static List<String> latestText(final List<Map.Entry<NativeHudInputs.Kind, NativeHudMessage>> sent, final NativeHudInputs.Kind channel) {
        final var latest = sent.reversed().stream().filter(entry -> entry.getKey().equals(channel)).findFirst().orElseThrow();
        final var nodes = new ArrayList<JsonObject>();
        collect(JsonParser.parseString(latest.getValue().scene()).getAsJsonObject().getAsJsonObject("root"), nodes);
        return nodes.stream().filter(node -> node.get("type").getAsString().equals("label")
                && node.get("visible").getAsBoolean()).map(node -> node.get("text").getAsString()).toList();
    }

    private static PacketWrapper translate(final TestProtocol protocol, final UserConnection user,
                                           final SetTitlePacket_TitleType type, final String text) throws Exception {
        final var input = Unpooled.buffer();
        try {
            BedrockTypes.VAR_INT.write(input, type.getValue());
            BedrockTypes.STRING.write(input, text);
            for (int i = 0; i < 3; i++) {
                BedrockTypes.VAR_INT.write(input, 0);
            }
            for (int i = 0; i < 3; i++) {
                BedrockTypes.STRING.write(input, "");
            }
            final var packet = new PacketWrapperImpl(ClientboundBedrockPackets.SET_TITLE, input, user);
            final var mapping = protocol.mapping(packet);
            mapping.applyType(packet);
            mapping.handler().handle(packet);
            assertFalse(input.isReadable());
            return packet;
        } finally {
            input.release();
        }
    }

    private static void collect(final JsonObject node, final List<JsonObject> nodes) {
        nodes.add(node);
        for (final var child : node.getAsJsonArray("children")) {
            collect(child.getAsJsonObject(), nodes);
        }
    }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            HudPackets.register(this);
        }

        private PacketMapping mapping(final PacketWrapper packet) {
            return this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
        }

    }

}
