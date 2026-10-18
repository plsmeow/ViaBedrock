/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.ProtocolInfo;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.model.CameraAimAssistActivation;
import net.raphimc.viabedrock.api.model.CameraAimAssistMessage;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData;
import java.util.Map;
import java.util.UUID;
import net.raphimc.viabedrock.api.model.CameraFovState;
import net.raphimc.viabedrock.api.model.CameraFollowState;
import net.raphimc.viabedrock.api.model.CameraPositionState;
import net.raphimc.viabedrock.api.model.CameraSplineState;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.protocol.model.CameraInstruction;
import net.raphimc.viabedrock.protocol.model.CameraPreset;
import net.raphimc.viabedrock.protocol.model.CameraPresetRegistry;
import net.raphimc.viabedrock.protocol.model.CameraSplineDefinition;
import net.raphimc.viabedrock.protocol.model.CameraSplineRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CameraEffectsStorageTest {

    @Test
    void activationRequiresCurrentPublishedViewAndDoesNotLoopOnServerSettings() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(CameraAimAssistMessage.CHANNEL));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var entities = mock(EntityTracker.class);
        final var local = mock(ClientPlayerEntity.class);
        when(local.javaUuid()).thenReturn(UUID.randomUUID());
        when(local.nativeLifetime()).thenReturn(UUID.randomUUID());
        when(local.entityData()).thenReturn(Map.of());
        when(entities.getClientPlayer()).thenReturn(local);
        when(entities.getEntities()).thenReturn(List.of(local));
        when(user.get(EntityTracker.class)).thenReturn(entities);
        final var storage = new CameraEffectsStorage(user);
        final var output = mock(PacketWrapper.class);
        final var nativeOutput = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(output);
            wrappers.when(() -> PacketWrapper.create(ServerboundBedrockPackets.CLIENT_CAMERA_AIM_ASSIST, user)).thenReturn(nativeOutput);
            storage.markJoined();
            storage.tickAimAssist();
            storage.activateAimAssist(new CameraAimAssistActivation.Control(0, true));
            verifyNoInteractions(nativeOutput);
            storage.activateAimAssist(new CameraAimAssistActivation.Control(1, true));
            storage.activateAimAssist(new CameraAimAssistActivation.Control(1, true));
            verify(nativeOutput).sendToServer(any());
            storage.aimAssist().apply(new CameraAimAssistData.Definitions(List.of(), List.of(new CameraAimAssistData.Preset("minecraft:aim_assist_default",
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null)), 0));
            final var preset = new CameraPreset("minecraft:free", "", null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null,
                    new CameraPreset.AimAssist(null, null, null, null), null, false, null);
            storage.setPresets(new CameraPresetRegistry(List.of(preset)));
            storage.apply(new CameraInstruction(new CameraInstruction.SetCamera(0, null, null, null, null, null, null, null, false),
                    null, null, null, null, null, null, null, null));
            storage.activateAimAssist(new CameraAimAssistActivation.Control(1, true));
            verify(nativeOutput).sendToServer(any());
            storage.tickAimAssist();
            storage.activateAimAssist(new CameraAimAssistActivation.Control(3, true));
            storage.aimAssist().submit(new CameraAimAssistData.Command("minecraft:aim_assist_default", 30, 50, 12, 0, 0, false));
            storage.tickAimAssist();
            storage.activateAimAssist(new CameraAimAssistActivation.Control(4, true));
            storage.activateAimAssist(new CameraAimAssistActivation.Control(3, false));
            verify(nativeOutput, times(2)).sendToServer(any());
            storage.activateAimAssist(new CameraAimAssistActivation.Control(4, false));
            final var requests = ArgumentCaptor.forClass(CameraAimAssistActivation.Request.class);
            verify(nativeOutput, times(3)).write(eq(CameraAimAssistActivation.Request.TYPE), requests.capture());
            assertEquals(List.of(new CameraAimAssistActivation.Request("", 1, true), new CameraAimAssistActivation.Request("minecraft:free", 0, true),
                    new CameraAimAssistActivation.Request("", 1, false)), requests.getAllValues());
        }
    }

    @Test
    void definitionReplacementAndRetirementKeepSnapshotsAndCommandsDistinct() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(CameraSplineState.CHANNEL));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var now = new AtomicLong(1);
        final var storage = new CameraEffectsStorage(user, now::get);
        storage.markJoined();
        final var first = new CameraSplineDefinition("example:path", 4, "linear",
                List.of(new CameraInstruction.Vec3(0, 70, 0), new CameraInstruction.Vec3(1, 70, 0), new CameraInstruction.Vec3(10, 70, 0)),
                List.of(new CameraInstruction.Progress(0, 0, null), new CameraInstruction.Progress(1, 4, "in_quad")),
                List.of(new CameraInstruction.Rotation(new CameraInstruction.Vec3(0, 0, 0), 0, null)));
        final var replacement = new CameraSplineDefinition(first.name(), 8, first.type(), first.curve(), first.progress(), first.rotations());
        final var instruction = new CameraInstruction(null, null, null, null, null, null,
                new CameraInstruction.Spline(77, 255, List.of(), List.of(), List.of(), first.name(), true), null, null);
        final var packet = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(packet);
            storage.setSplines(new CameraSplineRegistry(List.of(first, replacement)));
            storage.apply(instruction);
            storage.setSplines(new CameraSplineRegistry(List.of(replacement)));
            storage.sendSnapshot();
            storage.apply(instruction);
            storage.setSplines(CameraSplineRegistry.EMPTY);
            storage.sendSnapshot();
            now.addAndGet(8_000_000_000L);
            storage.tick();
            storage.sendSnapshot();
            now.addAndGet(1_000L);
            storage.tick();
            storage.sendSnapshot();
            storage.setSplines(new CameraSplineRegistry(List.of(replacement)));
            storage.apply(instruction);
            storage.sendSnapshot();
            final var states = ArgumentCaptor.forClass(CameraSplineState.class);
            verify(packet, times(8)).write(eq(CameraSplineState.TYPE), states.capture());
            final var sent = states.getAllValues();
            final var initial = sent.subList(0, 4);
            assertEquals(List.of(4F, 4F, 8F, 8F), initial.stream().map(s -> s.program().duration()).toList());
            assertEquals(List.of(1L, 1L, 2L, 2L), initial.stream().map(CameraSplineState::sequence).toList());
            assertEquals(List.of(true, false, true, false), initial.stream().map(CameraSplineState::live).toList());
            assertEquals(List.of(2, 2, 2, 4), initial.stream().map(s -> s.program().progress().size()).toList());
            assertNotNull(sent.get(4).program());
            assertEquals(8, sent.get(4).elapsed());
            assertNull(sent.get(5).program());
            assertEquals(2, sent.get(5).sequence());
            assertEquals(3, sent.get(7).sequence());
            assertEquals(2, sent.get(7).program().progress().size());
        }
    }

    @Test
    void inlineSplinesUseTheirOwnNegotiatedChannelAndPreserveActionPriority() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var storage = new CameraEffectsStorage(user);
        storage.markJoined();
        final var packet = mock(PacketWrapper.class);
        final var spline = new CameraInstruction.Spline(4, 1,
                List.of(new CameraInstruction.Vec3(0, 70, 0), new CameraInstruction.Vec3(1, 70, 0), new CameraInstruction.Vec3(10, 70, 0)),
                List.of(new CameraInstruction.Progress(0, 0, "in_quad"), new CameraInstruction.Progress(1, 4, "linear")),
                List.of(new CameraInstruction.Rotation(new CameraInstruction.Vec3(30, 90, 10), 0, "linear")), "", false);
        final var instruction = new CameraInstruction(null, true, null, null, false, null, spline, null, false);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(packet);
            storage.apply(instruction);
            verifyNoInteractions(packet);
            channels.addChannels(List.of(CameraSplineState.CHANNEL));
            storage.sendSnapshot();
            storage.apply(new CameraInstruction(null, true, null, new CameraInstruction.Target(null, 8), false, null, spline, null, false));
            storage.apply(instruction);
            storage.apply(new CameraInstruction(null, true, null, null, false, null, null, null, false));
            final var states = ArgumentCaptor.forClass(CameraSplineState.class);
            verify(packet, times(3)).write(eq(CameraSplineState.TYPE), states.capture());
            final var sent = states.getAllValues();
            assertEquals(spline.compile(), sent.get(0).program());
            assertEquals(List.of(1L, 2L, 3L), sent.stream().map(CameraSplineState::sequence).toList());
            assertTrue(sent.get(0).elapsed() >= 0);
            assertNull(sent.get(2).program());
            assertEquals(CameraPositionState.Mode.LOCAL, storage.position().mode());
        }
    }

    @Test
    void followModesRequireTheirNegotiatedChannelAndSnapshotTheNativeOriginOffset() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(CameraPositionState.CHANNEL, "viabedrock:camera_follow"));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var entities = mock(EntityTracker.class);
        final var player = mock(ClientPlayerEntity.class);
        when(user.get(EntityTracker.class)).thenReturn(entities);
        when(entities.getClientPlayer()).thenReturn(player);
        when(player.eyeOffset()).thenReturn(1.62F);
        final var storage = new CameraEffectsStorage(user);
        storage.setPresets(new CameraPresetRegistry(List.of(new CameraPreset("minecraft:follow_orbit", "", null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, false, null))));
        storage.markJoined();
        final var packet = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(packet);
            storage.apply(new CameraInstruction(new CameraInstruction.SetCamera(0, null, null, null, null, null, null, null, false),
                    null, null, null, null, null, null, null, null));
            verifyNoInteractions(packet);
            channels.addChannels(List.of(CameraFollowState.CHANNEL));
            storage.sendSnapshot();
            final var positions = ArgumentCaptor.forClass(CameraPositionState.class);
            verify(packet).write(eq(CameraPositionState.TYPE), positions.capture());
            assertEquals(CameraPositionState.Mode.BOOM, positions.getValue().mode());
            final var follow = ArgumentCaptor.forClass(CameraFollowState.class);
            verify(packet).write(eq(CameraFollowState.TYPE), follow.capture());
            assertEquals(positions.getValue().sequence(), follow.getValue().positionSequence());
            assertEquals(1.62F, follow.getValue().playerOriginOffset());
            assertEquals(0, follow.getValue().activePreset());
        }
    }

    @Test
    void onlyTheSelectedActionCanChangeOrClearFov() throws Exception {
        final var user = mock(UserConnection.class);
        final var info = mock(ProtocolInfo.class);
        when(user.getProtocolInfo()).thenReturn(info);
        when(info.getServerState()).thenReturn(State.PLAY);
        final var channels = new ChannelStorage();
        channels.addChannels(List.of(CameraFovState.CHANNEL));
        when(user.get(ChannelStorage.class)).thenReturn(channels);
        final var storage = new CameraEffectsStorage(user);
        storage.markJoined();
        final var packet = mock(PacketWrapper.class);
        try (var wrappers = mockStatic(PacketWrapper.class)) {
            wrappers.when(() -> PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user)).thenReturn(packet);
            final var fov = new CameraInstruction.FieldOfView(30, 0, "linear", false);
            storage.apply(new CameraInstruction(null, null, null, null, null, fov, null, null, null));
            storage.apply(new CameraInstruction(null, true, null, new CameraInstruction.Target(null, 9), false, fov, null, null, false));
            storage.apply(new CameraInstruction(null, true, null, null, false, fov, null, null, true));
            storage.apply(new CameraInstruction(null, true, null, null, false, fov, null, null, false));
            storage.apply(new CameraInstruction(null, false, null, null, false, null, null, null, false));
            storage.apply(new CameraInstruction(null, true, null, null, null, null, null, null, null));
            final var states = ArgumentCaptor.forClass(CameraFovState.class);
            verify(packet, times(3)).write(eq(CameraFovState.TYPE), states.capture());
            final var sent = states.getAllValues();
            assertEquals(List.of(1L, 2L, 3L), sent.stream().map(CameraFovState::sequence).toList());
            assertFalse(sent.get(0).command().clear());
            assertFalse(sent.get(1).command().clear());
            assertEquals(30, sent.get(1).command().value());
            assertTrue(sent.get(2).command().clear());
        }
    }

}
