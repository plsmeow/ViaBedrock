/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistData;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry.ActorKey;
import net.raphimc.viabedrock.protocol.model.CameraAimAssistRegistry.Settings;
import net.raphimc.viabedrock.protocol.model.CameraPreset;
import net.raphimc.viabedrock.protocol.model.CameraPresetRegistry;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Accepted connection state. Camera context preserves declared fields without assuming activation defaults. */
public record CameraAimAssistView(CameraAimAssistData.Definitions definitions, Settings active, Integer controlScheme,
                                  Map<ActorKey, Integer> actorPriorities, Context camera) {

    public static final Type<CameraAimAssistView> TYPE = new Type<>(CameraAimAssistView.class) {
        @Override
        public CameraAimAssistView read(final ByteBuf b) {
            final var definitions = CameraAimAssistData.Definitions.TYPE.read(b);
            final var command = b.readBoolean() ? CameraAimAssistData.Command.TYPE.read(b) : null;
            if (command != null && command.action() != 0) {
                throw new IllegalArgumentException("Invalid aim-assist snapshot command");
            }
            final var active = command == null ? null : new Settings(command.preset(), command.angleX(), command.angleY(), command.distance(), command.mode() != 0, command.debug());
            final Integer scheme = b.readBoolean() ? (int) b.readUnsignedByte() : null;
            final int count = Types.VAR_INT.readPrimitive(b);
            if (count < 0 || count > CameraAimAssistData.MAX_TOTAL_ENTRIES || count > b.readableBytes() / 16) {
                throw new IllegalArgumentException("Invalid aim-assist priority count");
            }
            final Map<ActorKey, Integer> priorities = new HashMap<>();
            for (int i = 0; i < count; i++) {
                final var key = new ActorKey(b.readInt(), b.readInt(), b.readInt());
                if (priorities.put(key, b.readInt()) != null) {
                    throw new IllegalArgumentException("Duplicate aim-assist priority");
                }
            }
            Context camera = null;
            if (b.readBoolean()) {
                final long epoch = b.readLong();
                final long positionSequence = b.readLong();
                final long index = b.readLong();
                final int base = b.readUnsignedByte();
                if (base >= CameraPresetRegistry.Base.values().length) {
                    throw new IllegalArgumentException("Unknown aim-assist camera base");
                }
                camera = new Context(epoch, positionSequence, index, CameraPresetRegistry.Base.values()[base], CameraPreset.TYPE.read(b));
            }
            return new CameraAimAssistView(definitions, active, scheme, priorities, camera);
        }

        @Override
        public void write(final ByteBuf b, final CameraAimAssistView value) {
            CameraAimAssistData.Definitions.TYPE.write(b, value.definitions);
            b.writeBoolean(value.active != null);
            if (value.active != null) {
                final var s = value.active;
                CameraAimAssistData.Command.TYPE.write(b, new CameraAimAssistData.Command(s.preset(), s.angleX(), s.angleY(), s.distance(), s.distanceMode() ? 1 : 0, 0, s.debug()));
            }
            b.writeBoolean(value.controlScheme != null);
            if (value.controlScheme != null) {
                b.writeByte(value.controlScheme);
            }
            Types.VAR_INT.writePrimitive(b, value.actorPriorities.size());
            value.actorPriorities.forEach((key, priority) -> b.writeInt(key.preset()).writeInt(key.category()).writeInt(key.actor()).writeInt(priority));
            b.writeBoolean(value.camera != null);
            if (value.camera != null) {
                final var c = value.camera;
                b.writeLong(c.epoch).writeLong(c.positionSequence).writeLong(c.presetIndex).writeByte(c.base.ordinal());
                CameraPreset.TYPE.write(b, c.preset);
            }
        }
    };

    public CameraAimAssistView {
        Objects.requireNonNull(definitions);
        actorPriorities = Map.copyOf(actorPriorities);
        if (definitions.operation() != 0 || actorPriorities.size() > CameraAimAssistData.MAX_TOTAL_ENTRIES
                || controlScheme != null && (controlScheme < 0 || controlScheme > 255)) {
            throw new IllegalArgumentException("Invalid aim-assist view");
        }
    }

    public record Context(long epoch, long positionSequence, long presetIndex, CameraPresetRegistry.Base base, CameraPreset preset) {
        public Context {
            Objects.requireNonNull(base);
            Objects.requireNonNull(preset);
            if (epoch < 0 || positionSequence < 0 || presetIndex < 0) {
                throw new IllegalArgumentException("Invalid aim-assist camera context");
            }
        }
    }

}
