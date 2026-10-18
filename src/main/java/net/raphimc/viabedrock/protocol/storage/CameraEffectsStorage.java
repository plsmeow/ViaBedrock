/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.StoredObject;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;

import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.CameraAimAssistActivation;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.api.model.CameraAimAssistMessage;
import net.raphimc.viabedrock.api.model.CameraAimAssistView;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistBridge;
import net.raphimc.viabedrock.api.model.CameraEase;
import net.raphimc.viabedrock.api.model.CameraFollowState;
import net.raphimc.viabedrock.api.model.CameraFadeState;
import net.raphimc.viabedrock.api.model.CameraFadeTimeline;
import net.raphimc.viabedrock.api.model.CameraFovState;
import net.raphimc.viabedrock.api.model.CameraFovTimeline;
import net.raphimc.viabedrock.api.model.CameraShakeState;
import net.raphimc.viabedrock.api.model.CameraPositionState;
import net.raphimc.viabedrock.api.model.CameraTrackingState;
import net.raphimc.viabedrock.api.model.CameraSplineProgram;
import net.raphimc.viabedrock.api.model.CameraSplinePlayback;
import net.raphimc.viabedrock.api.model.CameraSplineState;
import net.raphimc.viabedrock.protocol.model.CameraPositionController;
import net.raphimc.viabedrock.api.model.CameraShakeTimeline;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.CameraInstruction;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry;
import net.raphimc.viabedrock.protocol.model.CameraPresetRegistry;
import net.raphimc.viabedrock.protocol.model.CameraSplineRegistry;

import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

public final class CameraEffectsStorage extends StoredObject {

    private final CameraAimAssistActivation aimActivation = new CameraAimAssistActivation();
    private final CameraAimAssistBridge aimAssistBridge = new CameraAimAssistBridge();
    private Integer controlScheme;
    private final CameraAimAssistRegistry aimAssist = new CameraAimAssistRegistry();
    private final LongSupplier nanoTime;
    private final CameraFadeTimeline fade = new CameraFadeTimeline();
    private long updatedAt;
    private final CameraFovTimeline fov = new CameraFovTimeline();
    private long fovUpdatedAt;
    private long fovSequence;
    private final CameraShakeTimeline shake = new CameraShakeTimeline();
    private long shakeUpdatedAt;
    private long shakeSequence;
    private boolean joined;
    private CameraInstruction lastInstruction;
    private final CameraPositionController position = new CameraPositionController();
    private long positionUpdatedAt;
    private CameraPresetRegistry presets = CameraPresetRegistry.EMPTY;
    private CameraSplineProgram spline;
    private long splineSequence;
    private long splineUpdatedAt;
    private CameraSplineRegistry splines = CameraSplineRegistry.EMPTY;

    public CameraEffectsStorage(final UserConnection user) {
        this(user, System::nanoTime);
    }

    CameraEffectsStorage(final UserConnection user, final LongSupplier nanoTime) {
        super(user);
        this.nanoTime = Objects.requireNonNull(nanoTime);
    }

    public CameraAimAssistRegistry aimAssist() {
        return this.aimAssist;
    }

    public void activateAimAssist(final CameraAimAssistActivation.Control control) {
        final var camera = this.position.aimAssistContext();
        if (!this.canSend(CameraAimAssistMessage.CHANNEL) || !this.aimAssistBridge.accepts(control.viewSequence(), camera)) {
            return;
        }
        final var request = this.aimActivation.update(this.position.epoch(), camera, this.aimAssist.definitions(), control.allowed());
        if (request != null) {
            final var packet = PacketWrapper.create(ServerboundBedrockPackets.CLIENT_CAMERA_AIM_ASSIST, this.user());
            packet.write(CameraAimAssistActivation.Request.TYPE, request);
            packet.sendToServer(BedrockProtocol.class);
        }
    }

    public Integer controlScheme() {
        return this.controlScheme;
    }

    public void setControlScheme(final int scheme) {
        if (scheme < 0 || scheme > 255) {
            throw new IllegalArgumentException("Invalid control scheme byte");
        }
        this.controlScheme = scheme;
    }

    /** Called once per connection tick, separately from camera effects advanced by packet handlers. */
    public void tickAimAssist() {
        this.aimAssist.tick();
        this.sendAimAssist(false);
    }

    private void sendAimAssist(final boolean force) {
        if (!this.canSend(CameraAimAssistMessage.CHANNEL)) {
            return;
        }
        final var entities = this.user().get(EntityTracker.class);
        if (entities == null || entities.getClientPlayer() == null) {
            return;
        }
        final var view = new CameraAimAssistView(this.aimAssist.definitions(), this.aimAssist.active(), this.controlScheme,
                this.aimAssist.actorPriorities(), this.position.aimAssistContext());
        this.aimAssistBridge.publish(view, entities.getEntities(), entities.getClientPlayer(), force, message -> {
            final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
            packet.write(Types.STRING, CameraAimAssistMessage.CHANNEL);
            packet.write(CameraAimAssistMessage.TYPE, message);
            packet.send(BedrockProtocol.class);
        }, warning -> ViaBedrock.getPlatform().getLogger().warning(warning));
    }

    public CameraInstruction lastInstruction() {
        return this.lastInstruction;
    }

    public CameraPresetRegistry presets() {
        return this.presets;
    }

    public void setSplines(final CameraSplineRegistry splines) {
        this.splines = splines;
    }

    public void setPresets(final CameraPresetRegistry presets) {
        this.presets = presets;
        this.position.resetPresets(presets);
        this.spline = null;
        this.splineSequence++;
        this.sendTracking();
        this.sendFollow();
        this.sendSpline(false, this.spline);
    }

    public CameraPositionState position() {
        return this.position.state();
    }

    public void apply(final CameraInstruction instruction) {
        this.lastInstruction = instruction;
        final CameraInstruction.Action action = instruction.action();
        final CameraFovState.Command fovCommand;
        if (action == CameraInstruction.Action.FIELD_OF_VIEW) {
            fovCommand =
                    new CameraFovState.Command(
                            instruction.fieldOfView().value(),
                            instruction.fieldOfView().easeTime(),
                            CameraEase.fromName(instruction.fieldOfView().easeType()),
                            instruction.fieldOfView().clear());
        } else if (action == CameraInstruction.Action.CLEAR) {
            fovCommand = new CameraFovState.Command(0, 0, CameraEase.LINEAR, true);
        } else {
            fovCommand = null;
        }
        if (instruction.fade() != null) {
            final long now = this.nanoTime.getAsLong();
            this.fade.apply(instruction.fade(), this.elapsed(now));
            this.updatedAt = now;
            this.sendFade();
        }
        if (fovCommand != null) {
            final long now = this.nanoTime.getAsLong();
            this.fov.advance(elapsed(this.fovUpdatedAt, now));
            final var rendered =
                    this.fov.state().active()
                            ? this.fov.state().current()
                            : CameraFovState.Value.LOCAL;
            this.fov.apply(fovCommand, rendered, CameraFovState.Value.LOCAL);
            this.fovUpdatedAt = now;
            this.fovSequence++;
            this.sendFov(fovCommand);
        }
        this.applyPosition(instruction);
    }

    private void applyPosition(final CameraInstruction instruction) {
        try {
            final long previousTracking = this.position.tracking().sequence();
            if (this.position.apply(instruction, this.presets)) {
                this.positionUpdatedAt = this.nanoTime.getAsLong();
                this.sendPosition(true);
            }
            if (this.position.tracking().sequence() != previousTracking) {
                this.sendTracking();
                this.sendFollow();
            }
            if (instruction.action() == CameraInstruction.Action.SPLINE) {
                final CameraSplineProgram command = this.splines.resolve(instruction.spline());
                this.tick();
                final long now = this.nanoTime.getAsLong();
                final CameraSplineProgram program = command.withPreviousChannels(this.spline);
                // Validate the complete request before replacing accepted channels or sending a command.
                new CameraSplinePlayback(program, 0);
                this.spline = program;
                this.splineUpdatedAt = now;
                this.splineSequence++;
                this.sendSpline(true, command);
            } else if (instruction.action() == CameraInstruction.Action.CLEAR) {
                this.spline = null;
                this.splineSequence++;
                this.sendSpline(false, this.spline);
            }
        } catch (final IllegalArgumentException exception) {
            ViaBedrock.getPlatform().getLogger().warning("Ignoring camera position: " + exception.getMessage());
        }
    }

    public void markJoined() {
        this.joined = true;
    }

    public void sendSnapshot() {
        this.tick();
        this.sendPosition(false);
        this.sendTracking();
        this.sendFollow();
        this.sendSpline(false, this.spline);
        this.sendFade();
        this.sendFov(null);
        this.sendShake(null);
        this.sendAimAssist(true);
    }

    public void applyShake(final CameraShakeState.Command command) {
        this.tick();
        this.shake.apply(command, ThreadLocalRandom.current().nextLong());
        this.shakeUpdatedAt = this.nanoTime.getAsLong();
        this.shakeSequence++;
        this.sendShake(command);
    }

    public void tick() {
        final long now = this.nanoTime.getAsLong();
        this.shake.advance(
                this.shakeUpdatedAt == 0
                        ? 0
                        : Math.max(0, (now - this.shakeUpdatedAt) / 1_000_000_000D));
        this.shakeUpdatedAt = now;
        if (this.spline != null && elapsed(this.splineUpdatedAt, now) > this.spline.duration()) {
            this.spline = null;
            this.splineUpdatedAt = 0;
        }
    }

    private void sendShake(final CameraShakeState.Command command) {
        if (!this.canSend(CameraShakeState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet =
                PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraShakeState.CHANNEL);
        packet.write(
                CameraShakeState.TYPE,
                new CameraShakeState(
                        this.shakeSequence,
                        elapsed(this.shakeUpdatedAt, this.nanoTime.getAsLong()),
                        this.shake.snapshot(),
                        command));
        packet.send(BedrockProtocol.class);
    }

    private void sendFade() {
        if (this.canSend(CameraFadeState.CHANNEL)) {
            final PacketWrapper packet =
                    PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
            packet.write(Types.STRING, CameraFadeState.CHANNEL);
            packet.write(CameraFadeState.TYPE, this.fade.snapshot(this.elapsed(this.nanoTime.getAsLong())));
            packet.send(BedrockProtocol.class);
        }
    }

    private void sendFov(final CameraFovState.Command command) {
        if (!this.canSend(CameraFovState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet =
                PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraFovState.CHANNEL);
        packet.write(
                CameraFovState.TYPE,
                new CameraFovState(
                        this.fovSequence,
                        elapsed(this.fovUpdatedAt, this.nanoTime.getAsLong()),
                        this.fov.state(),
                        command));
        packet.send(BedrockProtocol.class);
    }

    private void sendTracking() {
        if (!this.canSend(CameraTrackingState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraTrackingState.CHANNEL);
        packet.write(CameraTrackingState.TYPE, this.position.tracking());
        packet.send(BedrockProtocol.class);
    }

    private void sendFollow() {
        if (!this.canSend(CameraFollowState.CHANNEL)) {
            return;
        }
        final var entities = this.user().get(EntityTracker.class);
        if (entities == null || entities.getClientPlayer() == null) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraFollowState.CHANNEL);
        packet.write(CameraFollowState.TYPE, this.position.follow(entities.getClientPlayer().eyeOffset()));
        packet.send(BedrockProtocol.class);
    }

    private void sendSpline(final boolean live, final CameraSplineProgram program) {
        if (!this.canSend(CameraSplineState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraSplineState.CHANNEL);
        packet.write(CameraSplineState.TYPE, new CameraSplineState(this.splineSequence, this.position.tracking().epoch(),
                program == null ? 0 : elapsed(this.splineUpdatedAt, this.nanoTime.getAsLong()), live, program));
        packet.send(BedrockProtocol.class);
    }

    private void sendPosition(final boolean live) {
        if (!this.canSend(CameraPositionState.CHANNEL)) {
            return;
        }
        final CameraPositionState state = this.position.state();
        if (state.mode() == CameraPositionState.Mode.BOOM && !this.canSend(CameraFollowState.CHANNEL)) {
            return;
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, this.user());
        packet.write(Types.STRING, CameraPositionState.CHANNEL);
        packet.write(CameraPositionState.TYPE, new CameraPositionState(state.sequence(), elapsed(this.positionUpdatedAt, this.nanoTime.getAsLong()),
                live, state.mode(), state.position(), state.pitch(), state.yaw(), state.duration(), state.ease(), state.playerEffects(), state.playerAudio()));
        packet.send(BedrockProtocol.class);
    }

    private boolean canSend(final String channel) {
        return this.joined
                && this.user().getProtocolInfo().getServerState() == State.PLAY
                && this.user().get(ChannelStorage.class).hasChannel(channel);
    }

    private float elapsed(final long now) {
        return elapsed(this.updatedAt, now);
    }

    private static float elapsed(final long updatedAt, final long now) {
        return updatedAt == 0 ? 0 : Math.max(0, (now - updatedAt) / 1_000_000_000F);
    }

}
