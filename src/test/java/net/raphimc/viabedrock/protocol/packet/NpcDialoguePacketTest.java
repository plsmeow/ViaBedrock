/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.ProtocolPipeline;
import com.viaversion.viaversion.api.protocol.packet.Direction;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;

import net.raphimc.viabedrock.api.model.NativeNpcDialogueMessage;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.NpcRequestPacketPayload_RequestType;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.NpcDialogueStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.api.resourcepack.ui.NpcEditorState;
import net.raphimc.viabedrock.api.resourcepack.ui.NpcDialogueUi;
import net.raphimc.viabedrock.api.resourcepack.ui.NativeUiContext;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class NpcDialoguePacketTest {

    @ParameterizedTest
    @CsvSource({
        "false, false, Creative, 2, false",
        "true, true, Creative, 1, false",
        "true, true, Survival, 2, false",
        "true, true, Creative, 2, true",
        "true, true, Default, 2, true",
        "true, true, Undefined, 2, true",
        "true, false, Creative, 2, false"
    })
    void selectsTheAuthorizedViewAndTranslatesMatchingServerClose(
            final boolean nativeClient,
            final boolean editorCapability,
            final GameType gameType,
            final byte permission,
            final boolean editor)
            throws Exception {
        final Map<Class<?>, Object> storages = new HashMap<>();
        final List<NpcDialogueStorage.Request> sent = new ArrayList<>();
        final EmbeddedChannel channel = new EmbeddedChannel();
        final ProtocolPipeline pipeline =
                (ProtocolPipeline)
                        Proxy.newProxyInstance(
                                ProtocolPipeline.class.getClassLoader(),
                                new Class<?>[] {ProtocolPipeline.class},
                                (proxy, method, args) -> {
                                    assertEquals("pipes", method.getName());
                                    assertSame(BedrockProtocol.class, args[0]);
                                    assertEquals(true, args[1]);
                                    assertSame(Direction.SERVERBOUND, args[2]);
                                    return List.of();
                                });
        final ProtocolInfo info =
                (ProtocolInfo)
                        Proxy.newProxyInstance(
                                ProtocolInfo.class.getClassLoader(),
                                new Class<?>[] {ProtocolInfo.class},
                                (proxy, method, args) -> {
                                    return switch (method.getName()) {
                                        case "getPipeline" -> pipeline;
                                        case "getServerState" -> State.PLAY;
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        method.getName());
                                    };
                                });
        final UserConnection user =
                (UserConnection)
                        Proxy.newProxyInstance(
                                UserConnection.class.getClassLoader(),
                                new Class<?>[] {UserConnection.class},
                                (proxy, method, args) -> {
                                    return switch (method.getName()) {
                                        case "get" -> storages.get(args[0]);
                                        case "getChannel" -> channel;
                                        case "getProtocolInfo" -> info;
                                        case "sendRawPacketToServer" -> {
                                            final ByteBuf wire = (ByteBuf) args[0];
                                            try {
                                                assertEquals(
                                                        ServerboundBedrockPackets.NPC_REQUEST
                                                                .getId(),
                                                        Types.VAR_INT.read(wire));
                                                final long runtimeId =
                                                        BedrockTypes.UNSIGNED_VAR_LONG.read(wire);
                                                final var type =
                                                        NpcRequestPacketPayload_RequestType
                                                                .getByValue(
                                                                        Types.UNSIGNED_BYTE.read(
                                                                                wire));
                                                final String data = BedrockTypes.STRING.read(wire);
                                                final int index = Types.UNSIGNED_BYTE.read(wire);
                                                sent.add(
                                                        new NpcDialogueStorage.Request(
                                                                runtimeId,
                                                                type,
                                                                index,
                                                                BedrockTypes.STRING.read(wire),
                                                                data));
                                                assertFalse(wire.isReadable());
                                            } finally {
                                                wire.release();
                                            }
                                            yield null;
                                        }
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        method.getName());
                                    };
                                });
        final EntityTracker entities = new EntityTracker(user);
        final var player = mock(ClientPlayerEntity.class);
        when(player.gameType()).thenReturn(gameType);
        when(player.abilities()).thenReturn(new PlayerAbilities(0, permission, (byte) 1));
        entities.addEntity(player, false);
        final NpcDialogueStorage storage = new NpcDialogueStorage();
        storages.put(EntityTracker.class, entities);
        final var gameSession = mock(GameSessionStorage.class);
        when(gameSession.getLevelGameType()).thenReturn(GameType.Creative);
        storages.put(GameSessionStorage.class, gameSession);
        storages.put(NpcDialogueStorage.class, storage);
        storages.put(InventoryTracker.class, new InventoryTracker(user));
        final var resources = new ResourcePackStorage(List.of());
        resources.setLoadedOnJavaClient();
        resources.setUiContextToken("c".repeat(64));
        if (nativeClient) {
            resources.confirmUiContext(new NativeUiContext.Confirmation(6, "c".repeat(64)));
        }
        storages.put(ResourcePackStorage.class, resources);
        final var channels = new ChannelStorage();
        if (nativeClient) {
            channels.addChannels(List.of(NativeNpcDialogueMessage.CHANNEL));
        }
        if (editorCapability) {
            channels.addChannels(List.of(NativeNpcDialogueMessage.EDITOR_CHANNEL));
        }
        storages.put(ChannelStorage.class, channels);
        final Entity npc =
                entities.addEntity(
                        new Entity(
                                user,
                                -21474836474L,
                                61,
                                "minecraft:npc",
                                300,
                                UUID.randomUUID(),
                                EntityTypes26_3.MANNEQUIN),
                        false);
        npc.entityData()
                .put(
                        ActorDataIds.NAME_RAW_TEXT,
                        new EntityData(112, EntityDataTypesBedrock.STRING, "Actor editor"));
        npc.entityData()
                .put(
                        ActorDataIds.INTERACT_TEXT,
                        new EntityData(100, EntityDataTypesBedrock.STRING, "Actor text"));
        npc.entityData()
                .put(ActorDataIds.ACTIONS, new EntityData(41, EntityDataTypesBedrock.STRING, "[]"));
        npc.entityData()
                .put(
                        ActorDataIds.NPC_DATA,
                        new EntityData(
                                40,
                                EntityDataTypesBedrock.STRING,
                                "{\"skin_list\":[{\"variant\":0}]}"));
        final TestProtocol protocol = new TestProtocol();
        final ByteBuf input =
                dialogue(npc.uniqueId(), 0, "[{\"button_name\":\"Next\",\"mode\":0,\"type\":1}]");
        try {
            final PacketWrapper packet =
                    new PacketWrapperImpl(ClientboundBedrockPackets.NPC_DIALOGUE, input, user);
            protocol.translate(packet);
            if (nativeClient) {
                assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD, packet.getPacketType());
                assertEquals(
                        editor
                                ? NativeNpcDialogueMessage.EDITOR_CHANNEL
                                : NativeNpcDialogueMessage.CHANNEL,
                        packet.get(Types.STRING, 0));
                final var message = packet.get(NativeNpcDialogueMessage.TYPE, 0);
                assertEquals(storage.current().responseIdentifier(), message.responseIdentifier());
                assertEquals(6, message.context());
                assertNotNull(message.inputs());
                // The frontend resolves the dialogue or editor inputs with its own program.
                final var inputs = JsonParser.parseString(message.inputs()).getAsJsonObject();
                final var resolver = new NpcDialogueUi(new ResourcePackStorage(List.of()).getJsonUiProgram());
                final var document = editor ? resolver.resolve(new NpcEditorState(inputs)) : resolver.resolveDialogue(inputs);
                assertEquals(editor ? 2 : 1, document.get("format").getAsInt());
                assertEquals(
                        editor ? "Actor editor" : "Core NPC probe",
                        document.getAsJsonObject("conversation").get("title").getAsString());
            } else {
                assertEquals(ClientboundPackets26_3.SHOW_DIALOG, packet.getPacketType());
                assertNotNull(packet.get(Types.TRUSTED_COMPOUND_TAG_HOLDER, 0));
            }
            assertEquals(npc.uniqueId(), storage.current().uniqueId());
            assertEquals(npc.runtimeId(), storage.current().runtimeId());
            assertEquals(
                    editor
                            ? List.of()
                            : List.of(
                                    new NpcDialogueStorage.Request(
                                            npc.runtimeId(),
                                            NpcRequestPacketPayload_RequestType
                                                    .ExecuteOpeningCommands,
                                            0,
                                            storage.current().scene())),
                    sent);
            assertEquals(editor, storage.current().editor());
            final var payload = new CompoundTag();
            payload.putInt(
                    "edit_type", NpcRequestPacketPayload_RequestType.SetInteractText.getValue());
            payload.putString("data", "edited\ntext");
            payload.putInt("action_index", 0);
            assertTrue(
                    NpcDialoguePackets.handleResponse(
                            new PacketWrapperImpl(null, null, user),
                            storage.current().responseIdentifier(),
                            payload));
            if (editor) {
                assertEquals(
                        List.of(
                                new NpcDialogueStorage.Request(
                                        npc.runtimeId(),
                                        NpcRequestPacketPayload_RequestType.SetInteractText,
                                        0,
                                        "",
                                        "edited\ntext")),
                        sent);
            } else {
                assertEquals(1, sent.size());
            }
            assertEquals(0, input.readableBytes());
            assertTrue(user.get(InventoryTracker.class).isAnyScreenOpen());
        } finally {
            input.release();
        }
        final ByteBuf unrelated = dialogue(99, 1, "[]");
        final ByteBuf closing = dialogue(npc.uniqueId(), 1, "[]");
        final String identifier = storage.current().responseIdentifier();
        try {
            final PacketWrapper old =
                    new PacketWrapperImpl(ClientboundBedrockPackets.NPC_DIALOGUE, unrelated, user);
            protocol.translate(old);
            assertTrue(old.isCancelled());
            assertNotNull(storage.current());
            final PacketWrapper packet =
                    new PacketWrapperImpl(ClientboundBedrockPackets.NPC_DIALOGUE, closing, user);
            protocol.translate(packet);
            if (nativeClient) {
                assertEquals(ClientboundPackets26_3.CUSTOM_PAYLOAD, packet.getPacketType());
                assertEquals(
                        new NativeNpcDialogueMessage(6, identifier, null),
                        packet.get(NativeNpcDialogueMessage.TYPE, 0));
            } else {
                assertEquals(ClientboundPackets26_3.CLEAR_DIALOG, packet.getPacketType());
            }
            assertNull(storage.current());
            assertFalse(user.get(InventoryTracker.class).isAnyScreenOpen());
            assertEquals(0, closing.readableBytes());
        } finally {
            unrelated.release();
            closing.release();
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void sendsRuntimeIdActionIndexAndSceneWithoutClientSuppliedCommands() throws Exception {
        final var request =
                new NpcDialogueStorage.Request(
                        0x10000003DL,
                        NpcRequestPacketPayload_RequestType.ExecuteAction,
                        200,
                        "probe_scene");
        final PacketWrapper packet =
                new PacketWrapperImpl(ServerboundBedrockPackets.NPC_REQUEST, null, null);
        NpcDialoguePackets.writeRequest(packet, request);
        final ByteBuf wire = Unpooled.buffer();
        try {
            packet.writeToBuffer(wire);
            assertEquals(ServerboundBedrockPackets.NPC_REQUEST.getId(), Types.VAR_INT.read(wire));
            assertEquals(request.runtimeId(), BedrockTypes.UNSIGNED_VAR_LONG.read(wire));
            assertEquals(request.type().getValue(), Types.UNSIGNED_BYTE.read(wire).intValue());
            assertEquals("", BedrockTypes.STRING.read(wire));
            assertEquals(request.actionIndex(), Types.UNSIGNED_BYTE.read(wire).intValue());
            assertEquals(request.scene(), BedrockTypes.STRING.read(wire));
            assertEquals(0, wire.readableBytes());
        } finally {
            wire.release();
        }
    }

    @Test
    void sendsEditorTextInTheNpcRequestDataField() throws Exception {
        final var request =
                new NpcDialogueStorage.Request(
                        1067,
                        NpcRequestPacketPayload_RequestType.SetInteractText,
                        0,
                        "",
                        "first\nsecond");
        final PacketWrapper packet =
                new PacketWrapperImpl(ServerboundBedrockPackets.NPC_REQUEST, null, null);
        NpcDialoguePackets.writeRequest(packet, request);
        final ByteBuf wire = Unpooled.buffer();
        try {
            packet.writeToBuffer(wire);
            Types.VAR_INT.read(wire);
            assertEquals(request.runtimeId(), BedrockTypes.UNSIGNED_VAR_LONG.read(wire));
            assertEquals(request.type().getValue(), Types.UNSIGNED_BYTE.read(wire).intValue());
            assertEquals(request.data(), BedrockTypes.STRING.read(wire));
            assertEquals(0, Types.UNSIGNED_BYTE.read(wire).intValue());
            assertEquals("", BedrockTypes.STRING.read(wire));
            assertEquals(0, wire.readableBytes());
        } finally {
            wire.release();
        }
    }

    private static ByteBuf dialogue(final long uniqueId, final int action, final String buttons)
            throws Exception {
        final ByteBuf input = Unpooled.buffer();
        BedrockTypes.LONG_LE.write(input, uniqueId);
        BedrockTypes.VAR_INT.write(input, action);
        BedrockTypes.STRING.write(input, "First line\nSecond line");
        BedrockTypes.STRING.write(input, "probe_scene");
        BedrockTypes.STRING.write(input, "Core NPC probe");
        BedrockTypes.STRING.write(input, buttons);
        return input;
    }

    private static final class TestProtocol extends BedrockProtocol {

        private TestProtocol() {
            NpcDialoguePackets.register(this);
        }

        private void translate(final PacketWrapper packet) throws Exception {
            final var mapping = this.clientboundMappings.mappedPacket(State.PLAY, packet.getId());
            mapping.applyType(packet);
            mapping.handler().handle(packet);
        }
    }

}
