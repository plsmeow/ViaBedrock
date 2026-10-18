/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.fastutil.ints.IntObjectPair;
import com.viaversion.viaversion.libs.mcstructs.converter.impl.v1_21_5.NbtConverter_v1_21_5;
import com.viaversion.viaversion.libs.mcstructs.dialog.body.PlainMessageBody;
import com.viaversion.viaversion.libs.mcstructs.dialog.impl.MultiActionDialog;
import com.viaversion.viaversion.libs.mcstructs.dialog.serializer.DialogSerializer;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.lenni0451.mcstructs_bedrock.forms.serializer.FormSerializer;
import net.raphimc.viabedrock.api.model.NativeFormMessage;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.ui.ServerFormUi;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ContainerType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ModalFormCancelReason;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.InventoryTracker;
import net.raphimc.viabedrock.protocol.storage.NpcDialogueStorage;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModalFormTransitionTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void actionFormsSendOnlyTheFormToConfirmedProgramAndOtherwiseUseOrdinaryControls(final boolean confirmed) throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(NativeFormMessage.CHANNEL));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var packs = spy(new ResourcePackStorage(List.of()));
        doReturn(true).when(packs).isLoadedOnJavaClient();
        doReturn(confirmed ? 5 : 0).when(packs).getUiContextGeneration();
        final var forms = mock(ServerFormUi.class);
        doReturn(forms).when(packs).getServerFormUi();
        when(forms.resolve(any())).thenReturn(JsonParser.parseString("""
                {"format":1,"root":{"type":"button","action":0,"children":[{"type":"label","text":"First"}]},
                 "fallback":{"title":"Choices","content":"Body","buttons":[{"text":"First"}]}}
                """).getAsJsonObject());
        when(user.get(ResourcePackStorage.class)).thenReturn(packs);
        final var input = Unpooled.buffer();
        try (var packets = mockStatic(PacketFactory.class)) {
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, 17);
            BedrockTypes.STRING.write(input, """
                    {"type":"form","title":"Choices","content":"Body","buttons":[{"text":"First"}]}
                    """);
            final var request = new PacketWrapperImpl(100, input, user);
            InventoryPackets.handleModalFormRequest(request);
            assertEquals(17, inventory.getCurrentForm().leftInt());
            if (confirmed) {
                assertEquals(NativeFormMessage.CHANNEL, request.get(Types.STRING, 0));
                final var message = request.get(NativeFormMessage.TYPE, 0);
                assertEquals(5, message.context());
                assertEquals(17, message.formId());
                // Only the original form crosses the network; no resolved scene or exported program.
                final var form = JsonParser.parseString(message.form()).getAsJsonObject();
                assertEquals("form", form.get("type").getAsString());
                assertFalse(form.has("root"));
                assertFalse(form.has("program"));
            } else {
                final var dialog = DialogSerializer.V1_21_6.getDirectCodec().deserialize(
                        NbtConverter_v1_21_5.INSTANCE, request.get(Types.TRUSTED_COMPOUND_TAG_HOLDER, 0).value()).get();
                assertEquals("First", ((MultiActionDialog) dialog).getActions().get(0).getLabel().asUnformattedString());
            }
        } finally {
            input.release();
        }
    }

    @Test
    void rawtextStoryFormUsesAcceptedTranslationsWithoutChangingItsResponseShape() throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(NativeFormMessage.CHANNEL));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"11111111-1111-1111-1111-111111111111",
                "version":[1,0,0],"name":"Story language probe"}}
                """);
        content.putString("texts/en_US.lang", "story.title=Opening story\nstory.body=Find the exit.\n");
        final var packs = spy(new ResourcePackStorage(List.of(new ResourcePack(content))));
        doReturn(true).when(packs).isLoadedOnJavaClient();
        doReturn(5).when(packs).getUiContextGeneration();
        final var forms = mock(ServerFormUi.class);
        doReturn(forms).when(packs).getServerFormUi();
        when(forms.resolve(any())).thenReturn(new JsonObject());
        when(user.get(ResourcePackStorage.class)).thenReturn(packs);
        final var input = Unpooled.buffer();
        try (var packets = mockStatic(PacketFactory.class)) {
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, 42);
            BedrockTypes.STRING.write(input, """
                    {"type":"custom_form","title":{"rawtext":[{"translate":"story.title"}]},
                    "content":[{"type":"label","text":{"rawtext":[{"translate":"story.body"}]}}]}
                    """);
            final var request = new PacketWrapperImpl(100, input, user);
            InventoryPackets.handleModalFormRequest(request);
            assertFalse(request.isCancelled());
            assertEquals(42, inventory.getCurrentForm().leftInt());
            assertEquals(NativeFormMessage.CHANNEL, request.get(Types.STRING, 0));
            // The frontend receives the translated form itself.
            assertTrue(request.get(NativeFormMessage.TYPE, 0).form().contains("Opening story"));
            final var decoded = JsonParser.parseString(
                    FormSerializer.serialize(inventory.getCurrentForm().right())).getAsJsonObject();
            assertEquals("Opening story", decoded.get("title").getAsString());
            assertEquals("Find the exit.", decoded.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());
            assertEquals("[null]", ServerFormUi.responseValues(decoded, null).toString());
        } finally {
            input.release();
        }
    }

    @Test
    void actionDialogTranslatesButtonsWithTheSamePackAsItsTitleAndBody() throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        when(user.get(ChannelStorage.class)).thenReturn(new ChannelStorage());
        final var content = new InMemoryContent();
        content.putString("manifest.json", """
                {"format_version":2,"header":{"uuid":"11111111-1111-1111-1111-111111111111",
                "version":[1,0,0],"name":"Dialog language probe"}}
                """);
        content.putString("texts/en_US.lang", "probe.title=Panel title\nprobe.body=Panel body\nprobe.choice=Translated choice\n");
        final var packs = new ResourcePackStorage(List.of(new ResourcePack(content)));
        when(user.get(ResourcePackStorage.class)).thenReturn(packs);

        final var input = Unpooled.buffer();
        try (var packets = mockStatic(PacketFactory.class)) {
            BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, 17);
            BedrockTypes.STRING.write(input, """
                    {"type":"form","title":"%probe.title","content":"%probe.body",
                    "buttons":[{"text":"%probe.choice"},{"text":"Literal choice"}]}
                    """);
            final var request = new PacketWrapperImpl(100, input, user);
            InventoryPackets.handleModalFormRequest(request);
            final var dialog = DialogSerializer.V1_21_6.getDirectCodec().deserialize(
                    NbtConverter_v1_21_5.INSTANCE, request.get(Types.TRUSTED_COMPOUND_TAG_HOLDER, 0).value()).get();
            assertEquals("Panel title", dialog.getTitle().asUnformattedString());
            assertEquals(List.of("Panel body"), dialog.getBody().stream()
                    .map(body -> ((PlainMessageBody) body).getContents().asUnformattedString()).toList());
            assertEquals(List.of("Translated choice", "Literal choice"), ((MultiActionDialog) dialog).getActions().stream()
                    .map(button -> button.getLabel().asUnformattedString()).toList());
        } finally {
            input.release();
        }
    }

    @Test
    void serverFormReplacesContainerAndRetainsFormThroughCloseAcknowledgement() throws Exception {
        final var user = mock(UserConnection.class);
        final var storage = new HashMap<Class<?>, Object>();
        when(user.get(any())).thenAnswer(call -> storage.get(call.getArgument(0)));
        final var inventory = new InventoryTracker(user);
        storage.put(InventoryTracker.class, inventory);
        final var chest = new ChestContainer(user, (byte) 6, null, null, 27);
        inventory.setCurrentContainer(chest);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(NativeFormMessage.CHANNEL));
        storage.put(ChannelStorage.class, channels);
        final var packs = spy(new ResourcePackStorage(List.of()));
        final var forms = mock(ServerFormUi.class);
        doReturn(true).when(packs).isLoadedOnJavaClient();
        doReturn(5).when(packs).getUiContextGeneration();
        doReturn(forms).when(packs).getServerFormUi();
        when(forms.resolve(any())).thenReturn(new JsonObject());
        storage.put(ResourcePackStorage.class, packs);

        try (var packets = mockStatic(PacketFactory.class)) {
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, 17);
                BedrockTypes.STRING.write(input, "{\"type\":\"form\",\"title\":\"\",\"content\":\"\",\"buttons\":[]}");
                final var request = new PacketWrapperImpl(100, input, user);
                InventoryPackets.handleModalFormRequest(request);
                assertFalse(request.isCancelled());
                assertNull(inventory.getCurrentContainer());
                assertSame(chest, inventory.getPendingCloseContainer());
                assertEquals(17, inventory.getCurrentForm().leftInt());
                assertEquals(17, request.get(NativeFormMessage.TYPE, 0).formId());
                packets.verify(() -> PacketFactory.sendJavaContainerClose(user, 6));
                packets.verify(() -> PacketFactory.sendBedrockContainerClose(user, (byte) 6, ContainerType.NONE));
                final var form = inventory.getCurrentForm();
                final var acknowledgement = new PacketWrapperImpl(47, Unpooled.buffer(), user);
                acknowledgement.write(Types.BYTE, (byte) ContainerType.NONE.getValue());
                acknowledgement.write(Types.BOOLEAN, false);
                acknowledgement.resetReader();
                InventoryPackets.handleContainerClose(acknowledgement);
                assertTrue(acknowledgement.isCancelled());
                assertFalse(inventory.isContainerOpen());
                assertSame(form, inventory.getCurrentForm());
            } finally {
                input.release();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void activeFormOrNpcDialogueReturnsUserBusyWithoutClosingInventory(final boolean npcDialogue) throws Exception {
        final var user = mock(UserConnection.class);
        final var inventory = new InventoryTracker(user);
        when(user.get(InventoryTracker.class)).thenReturn(inventory);
        if (npcDialogue) {
            final var npc = new NpcDialogueStorage();
            npc.open(1, 2, "", "[]");
            when(user.get(NpcDialogueStorage.class)).thenReturn(npc);
        } else {
            inventory.setCurrentForm(IntObjectPair.of(4,
                    FormSerializer.deserialize("{\"type\":\"form\",\"title\":\"\",\"content\":\"\",\"buttons\":[]}")));
        }
        final var response = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class);
             var packets = mockStatic(PacketFactory.class)) {
            wrappers.when(() -> PacketWrapper.create(ServerboundBedrockPackets.MODAL_FORM_RESPONSE, user)).thenReturn(response);
            final var input = Unpooled.buffer();
            try {
                BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(input, 17);
                BedrockTypes.STRING.write(input, "{}");
                final var request = new PacketWrapperImpl(100, input, user);
                InventoryPackets.handleModalFormRequest(request);
                assertTrue(request.isCancelled());
                verify(response).write(Types.BYTE, (byte) ModalFormCancelReason.UserBusy.getValue());
                verify(response).sendToServer(BedrockProtocol.class);
                packets.verifyNoInteractions();
            } finally {
                input.release();
            }
        }
    }

}
